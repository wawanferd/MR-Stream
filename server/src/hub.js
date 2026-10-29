import { FailureLimiter, clientIp, hashPassword, randomRoomId, randomToken, safeEqual } from './auth.js';
import { normalizeQuality } from './quality.js';
import { Room } from './room.js';

const EMPTY_ROOM_TTL_MS = 30 * 60_000;
const NAME_MAX = 32;

class ClientError extends Error {
  constructor(code, message) {
    super(message);
    this.code = code;
  }
}

/**
 * Handles the WebSocket protocol: creating/joining password-protected rooms,
 * clock-sync pings, and relaying playback control between members.
 */
export function createHub({ config, library, now = Date.now, limiter = new FailureLimiter({ now }) }) {
  const rooms = new Map();
  let nextMemberId = 1;

  const cleanup = setInterval(() => {
    for (const [id, room] of rooms) {
      if (room.emptySince !== null && now() - room.emptySince > EMPTY_ROOM_TTL_MS) {
        room.dispose();
        rooms.delete(id);
      }
    }
  }, 60_000);
  cleanup.unref();

  function cleanName(name) {
    const value = String(name ?? '').trim().slice(0, NAME_MAX);
    if (!value) throw new ClientError('bad_request', 'Nama tidak boleh kosong');
    return value;
  }

  function guard(ip) {
    if (limiter.isBlocked(ip)) throw new ClientError('rate_limited', 'Terlalu banyak percobaan gagal, coba lagi nanti');
  }

  /** Resolves the room's current movie for one member and sends it, unless the host switched movies meanwhile. */
  async function sendMedia(room, member) {
    const version = room.mediaVersion;
    const media = room.media;
    if (!media) {
      member.send({ type: 'media', media: null });
      return;
    }
    try {
      const resolved = await library.resolve(media.id, { quality: member.quality });
      if (room.mediaVersion !== version || !room.members.has(member.id)) {
        resolved.release?.();
        return;
      }
      await member.session?.release?.();
      member.session = resolved;
      member.send({
        type: 'media',
        media: {
          id: media.id,
          title: media.title,
          url: resolved.url,
          kind: resolved.kind,
          subtitles: resolved.subtitles,
          durationMs: resolved.durationMs ?? media.durationMs,
          quality: resolved.quality ?? 'original',
          qualities: resolved.qualities ?? ['original'],
          // Some extension links need e.g. a Referer header to play.
          headers: resolved.headers ?? {},
        },
      });
    } catch (err) {
      console.error(`[room ${room.id}] cannot resolve ${media.id} for ${member.name}:`, err.message);
      member.send({ type: 'error', code: 'media_error', message: `Film tidak bisa dibuka: ${err.message}` });
      // Do not let the room wait forever for someone who cannot load the movie.
      if (room.setBuffering(member.id, false)) room.broadcastState();
    }
  }

  function enterRoom(ctx, room, name, isHost, quality) {
    const member = { id: String(nextMemberId++), name, isHost, quality, send: ctx.send, session: null };
    room.addMember(member);
    ctx.room = room;
    ctx.member = room.members.get(member.id);
    ctx.send({
      type: 'joined',
      roomId: room.id,
      memberId: member.id,
      isHost,
      hostToken: isHost ? room.hostToken : undefined,
      solo: room.solo,
    });
    room.broadcastMembers();
    room.broadcastState();
    sendMedia(room, ctx.member);
  }

  function leaveRoom(ctx) {
    const { room, member } = ctx;
    if (!room || !member) return;
    ctx.room = null;
    ctx.member = null;
    member.session?.release?.();
    room.removeMember(member.id);
    room.broadcastMembers();
    room.broadcastState();
  }

  const handlers = {
    ping(ctx, msg) {
      ctx.send({ type: 'pong', id: msg.id, clientTime: msg.clientTime, serverTime: now() });
    },

    create(ctx, msg) {
      if (ctx.room) throw new ClientError('bad_request', 'Sudah berada di room');
      guard(ctx.ip);
      const name = cleanName(msg.name);
      if (!safeEqual(msg.accessCode ?? '', config.accessCode)) {
        limiter.fail(ctx.ip);
        throw new ClientError('bad_access_code', 'Kode akses server salah');
      }
      const password = String(msg.password ?? '');
      if (password.length < 4) throw new ClientError('bad_request', 'Password room minimal 4 karakter');
      if (rooms.size >= config.maxRooms) throw new ClientError('room_limit', 'Jumlah room sudah maksimal');
      let id;
      do id = randomRoomId();
      while (rooms.has(id));
      const solo = msg.solo === true;
      const room = new Room({ id, password: hashPassword(password), hostToken: randomToken(), solo, now });
      rooms.set(id, room);
      console.log(`[room ${id}] ${solo ? 'solo room' : 'created'} by ${name}`);
      enterRoom(ctx, room, name, true, normalizeQuality(msg.quality));
    },

    join(ctx, msg) {
      if (ctx.room) throw new ClientError('bad_request', 'Sudah berada di room');
      guard(ctx.ip);
      const name = cleanName(msg.name);
      const room = rooms.get(String(msg.roomId ?? '').trim().toUpperCase());
      // Same error for unknown room and wrong password, so room codes cannot be probed.
      const isHost = Boolean(room) && typeof msg.hostToken === 'string' && safeEqual(msg.hostToken, room.hostToken);
      if (!room || !room.checkPassword(msg.password ?? '') || (room.solo && !isHost)) {
        limiter.fail(ctx.ip);
        throw new ClientError('bad_credentials', 'Kode room atau password salah');
      }
      enterRoom(ctx, room, name, isHost, normalizeQuality(msg.quality));
    },

    async setMedia(ctx, msg) {
      const { room, member } = ctx;
      if (!member.isHost) throw new ClientError('not_host', 'Hanya host yang bisa memilih film');
      const mediaId = String(msg.mediaId ?? '');
      let info;
      try {
        info = await library.describe(mediaId);
      } catch (err) {
        // Extensions cannot always look an episode up on its own; the app sends the title it showed.
        if (typeof msg.title !== 'string' || !msg.title.trim()) {
          throw new ClientError('media_error', `Film tidak ditemukan: ${err.message}`);
        }
        info = { title: msg.title.trim().slice(0, 200), durationMs: null };
      }
      if (ctx.room !== room) return;
      room.setMedia({ id: mediaId, title: info.title, durationMs: info.durationMs ?? null });
      console.log(`[room ${room.id}] now showing "${info.title}"`);
      room.broadcastMembers();
      room.broadcastState();
      for (const m of room.members.values()) sendMedia(room, m);
    },

    control(ctx, msg) {
      const { room } = ctx;
      if (!room.media) throw new ClientError('bad_request', 'Belum ada film yang dipilih');
      if (!['play', 'pause', 'seek'].includes(msg.action)) throw new ClientError('bad_request', 'Aksi tidak dikenal');
      const position = Number(msg.position);
      if (msg.action === 'seek' && !Number.isFinite(position)) throw new ClientError('bad_request', 'Posisi tidak valid');
      room.control(msg.action, Number.isFinite(position) ? position : undefined);
      room.broadcastState();
    },

    /** Each member picks their own quality; only their own stream is rebuilt. */
    async setQuality(ctx, msg) {
      const { room, member } = ctx;
      const quality = normalizeQuality(msg.quality);
      if (quality === member.quality) return;
      member.quality = quality;
      if (!room.media) return;
      // Reloading takes a moment; let the room wait for this member like after a seek.
      if (room.setBuffering(member.id, true)) {
        room.broadcastState();
        room.broadcastMembers();
      }
      await sendMedia(room, member);
    },

    status(ctx, msg) {
      const { room, member } = ctx;
      if (room.setBuffering(member.id, Boolean(msg.buffering))) {
        room.broadcastState();
        room.broadcastMembers();
      }
    },

    leave(ctx) {
      const { room } = ctx;
      leaveRoom(ctx);
      // Nobody else can join a solo room, so free its slot as soon as its viewer leaves.
      if (room?.solo && room.members.size === 0 && rooms.get(room.id) === room) {
        room.dispose();
        rooms.delete(room.id);
      }
      ctx.close();
    },
  };

  const OUTSIDE_ROOM = new Set(['ping', 'create', 'join']);

  return {
    rooms,

    handleConnection(ws, req) {
      const ctx = {
        ip: clientIp(req, config.trustProxy),
        room: null,
        member: null,
        send(message) {
          if (ws.readyState === ws.OPEN) ws.send(JSON.stringify(message));
        },
        close() {
          ws.close(1000, 'bye');
        },
      };

      ws.on('message', async (data) => {
        let msg;
        try {
          msg = JSON.parse(data.toString());
        } catch {
          ctx.send({ type: 'error', code: 'bad_request', message: 'Pesan tidak valid' });
          return;
        }
        const handler = Object.hasOwn(handlers, msg?.type) ? handlers[msg.type] : null;
        try {
          if (!handler) throw new ClientError('bad_request', `Tipe pesan tidak dikenal: ${msg?.type}`);
          if (!OUTSIDE_ROOM.has(msg.type) && !ctx.room) throw new ClientError('not_in_room', 'Belum masuk room');
          await handler(ctx, msg);
        } catch (err) {
          if (!(err instanceof ClientError)) console.error('unexpected error:', err);
          ctx.send({ type: 'error', code: err.code ?? 'internal', message: err.message, request: msg.type });
        }
      });

      ws.on('close', () => leaveRoom(ctx));
    },

    close() {
      clearInterval(cleanup);
      for (const room of rooms.values()) room.dispose();
    },
  };
}
