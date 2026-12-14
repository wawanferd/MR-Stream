import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import WebSocket from 'ws';
import { createServer } from '../src/index.js';
import { libraryFromSources } from '../src/library.js';

const released = [];
const fakeSource = {
  async list() {
    return [{ id: 'jf:42', title: 'Film Kita', year: 2024, durationMs: 7_200_000, source: 'jellyfin', posterUrl: null }];
  },
  async describe(id) {
    if (id !== '42') throw new Error('not found');
    return { title: 'Film Kita', durationMs: 7_200_000 };
  },
  async resolve(id, { quality }) {
    const session = Math.random().toString(36).slice(2);
    return {
      url: `http://minipc:8096/Videos/${id}/stream?static=true&playSessionId=${session}&q=${quality}`,
      kind: 'progressive',
      subtitles: [],
      durationMs: 7_200_000,
      quality,
      qualities: ['original', '1080p', '720p', '480p'],
      release: async () => released.push(session),
    };
  },
};

const config = { accessCode: 'kode-akses-123', maxRooms: 5 };
let server;
let hub;
let base;

before(async () => {
  ({ server, hub } = createServer({ config, library: libraryFromSources({ jf: fakeSource }) }));
  await new Promise((resolve) => server.listen(0, resolve));
  base = `127.0.0.1:${server.address().port}`;
});

after(() => server.close());

/** Minimal client that queues incoming messages so tests can await them in order. */
async function connect() {
  const ws = new WebSocket(`ws://${base}/ws`);
  const queue = [];
  const waiters = [];
  ws.on('message', (data) => {
    const msg = JSON.parse(data.toString());
    const i = waiters.findIndex((w) => w.type === msg.type);
    if (i >= 0) waiters.splice(i, 1)[0].resolve(msg);
    else queue.push(msg);
  });
  await new Promise((resolve, reject) => {
    ws.once('open', resolve);
    ws.once('error', reject);
  });
  return {
    send: (msg) => ws.send(JSON.stringify(msg)),
    next(type) {
      const i = queue.findIndex((m) => m.type === type);
      if (i >= 0) return Promise.resolve(queue.splice(i, 1)[0]);
      return new Promise((resolve) => waiters.push({ type, resolve }));
    },
    /** Waits for the first `type` message matching `predicate`, skipping older ones. */
    async until(type, predicate) {
      for (;;) {
        const msg = await this.next(type);
        if (predicate(msg)) return msg;
      }
    },
    close: () => ws.close(),
  };
}

test('health and library endpoints', async () => {
  const health = await (await fetch(`http://${base}/api/health`)).json();
  assert.deepEqual(health.sources, ['jf']);

  assert.equal((await fetch(`http://${base}/api/library`)).status, 401);
  const lib = await (await fetch(`http://${base}/api/library`, { headers: { 'X-Access-Code': config.accessCode } })).json();
  assert.equal(lib.items[0].title, 'Film Kita');
});

test('full watch-party flow', async () => {
  const host = await connect();

  host.send({ type: 'create', accessCode: 'salah', password: 'rahasia', name: 'Wawan' });
  assert.equal((await host.next('error')).code, 'bad_access_code');

  host.send({ type: 'create', accessCode: config.accessCode, password: 'rahasia', name: 'Wawan' });
  const joined = await host.next('joined');
  assert.equal(joined.isHost, true);
  assert.match(joined.roomId, /^[A-Z0-9]{6}$/);
  assert.ok(joined.hostToken);

  const guest = await connect();
  guest.send({ type: 'join', roomId: joined.roomId, password: 'bukan', name: 'Pasangan' });
  assert.equal((await guest.next('error')).code, 'bad_credentials');
  guest.send({ type: 'join', roomId: joined.roomId.toLowerCase(), password: 'rahasia', name: 'Pasangan', quality: '720p' });
  const guestJoined = await guest.next('joined');
  assert.equal(guestJoined.isHost, false);
  assert.equal(guestJoined.hostToken, undefined);

  guest.send({ type: 'setMedia', mediaId: 'jf:42' });
  assert.equal((await guest.next('error')).code, 'not_host');

  host.send({ type: 'setMedia', mediaId: 'jf:42' });
  const hostMedia = await host.until('media', (m) => m.media);
  const guestMedia = await guest.until('media', (m) => m.media);
  assert.equal(hostMedia.media.title, 'Film Kita');
  assert.notEqual(hostMedia.media.url, guestMedia.media.url, 'each member gets its own play session');
  assert.equal(hostMedia.media.quality, 'original');
  assert.equal(guestMedia.media.quality, '720p', 'quality from join is used');
  assert.deepEqual(guestMedia.media.qualities, ['original', '1080p', '720p', '480p']);

  // Host presses play while the guest is still loading: room waits.
  host.send({ type: 'status', buffering: false });
  host.send({ type: 'control', action: 'play', position: 0 });
  const waiting = await host.until('state', (m) => !m.state.paused);
  assert.equal(waiting.state.playing, false);
  assert.deepEqual(waiting.state.waitingFor, ['Pasangan']);

  guest.send({ type: 'status', buffering: false });
  const playing = await guest.until('state', (m) => m.state.playing);
  assert.equal(playing.state.position, 0);

  guest.send({ type: 'control', action: 'seek', position: 85_000 });
  const seeked = await host.until('state', (m) => m.state.position === 85_000);
  assert.equal(seeked.state.playing, true);

  // Guest switches to 480p: only the guest gets a new stream, and the room waits for it to reload.
  guest.send({ type: 'setQuality', quality: '480p' });
  const reloaded = await guest.until('media', (m) => m.media?.quality === '480p');
  assert.match(reloaded.media.url, /q=480p/);
  const waitingForReload = await host.until('state', (m) => m.state.waitingFor.includes('Pasangan'));
  assert.equal(waitingForReload.state.playing, false);
  guest.send({ type: 'status', buffering: false });
  await host.until('state', (m) => m.state.playing);

  host.send({ type: 'ping', id: 7, clientTime: 123 });
  const pong = await host.next('pong');
  assert.equal(pong.id, 7);
  assert.equal(pong.clientTime, 123);
  assert.equal(typeof pong.serverTime, 'number');

  // Host reconnects with its token and is host again.
  host.close();
  await guest.until('members', (m) => m.members.length === 1);
  const host2 = await connect();
  host2.send({ type: 'join', roomId: joined.roomId, password: 'rahasia', name: 'Wawan', hostToken: joined.hostToken });
  assert.equal((await host2.next('joined')).isHost, true);
  assert.equal((await host2.until('media', (m) => m.media)).media.title, 'Film Kita');

  assert.ok(released.length >= 1, 'leaving releases the Jellyfin play session');
  guest.close();
  host2.close();
});

test('solo room: only its own viewer can (re)join, and it closes on leave', async () => {
  const viewer = await connect();
  viewer.send({ type: 'create', accessCode: config.accessCode, password: 'acak-1234', name: 'Wawan', solo: true });
  const joined = await viewer.next('joined');
  assert.equal(joined.solo, true);
  assert.equal(joined.isHost, true);

  // Even with the right password nobody else gets in.
  const other = await connect();
  other.send({ type: 'join', roomId: joined.roomId, password: 'acak-1234', name: 'Orang lain' });
  assert.equal((await other.next('error')).code, 'bad_credentials');
  other.close();

  // The viewer itself can reconnect with its host token.
  viewer.close();
  const again = await connect();
  again.send({ type: 'join', roomId: joined.roomId, password: 'acak-1234', name: 'Wawan', hostToken: joined.hostToken });
  assert.equal((await again.next('joined')).solo, true);

  again.send({ type: 'leave' });
  await new Promise((resolve) => setTimeout(resolve, 100));
  assert.equal(hub.rooms.has(joined.roomId), false, 'solo room is removed once its viewer leaves');
});

test('host shares a link from its own extension', async () => {
  const host = await connect();
  host.send({ type: 'create', accessCode: config.accessCode, password: 'rahasia', name: 'Wawan' });
  const joined = await host.next('joined');
  const guest = await connect();
  guest.send({ type: 'join', roomId: joined.roomId, password: 'rahasia', name: 'Pasangan' });
  await guest.next('joined');

  const media = {
    title: 'Film dari extension',
    url: 'https://cdn.example.com/video/master.m3u8',
    kind: 'hls',
    referer: 'https://site.example.com/',
    headers: { 'User-Agent': 'MR-Stream', 'Bad Header': 'x', Injected: 'a\r\nb' },
    subtitles: [
      { url: 'https://subs.example.com/id.srt', label: 'Indonesian', language: 'id', mimeType: 'application/x-subrip' },
      { url: 'file:///sdcard/local.srt', label: 'Local' },
    ],
    source: { apiName: 'SomeProvider', data: '{"id":1}', episode: 3, season: 1 },
  };

  guest.send({ type: 'shareMedia', media });
  assert.equal((await guest.next('error')).code, 'not_host');

  host.send({ type: 'shareMedia', media: { ...media, url: 'javascript:alert(1)' } });
  assert.equal((await host.next('error')).code, 'bad_request');

  host.send({ type: 'shareMedia', media });
  const got = (await guest.until('media', (m) => m.media?.title === media.title)).media;
  assert.equal(got.url, media.url);
  assert.equal(got.kind, 'hls');
  assert.equal(got.referer, media.referer);
  assert.deepEqual(got.headers, { 'User-Agent': 'MR-Stream' }, 'invalid header names and CRLF values are dropped');
  assert.equal(got.subtitles.length, 1, 'non-http subtitles are dropped');
  assert.equal(got.source.apiName, 'SomeProvider');
  assert.match(got.id, /^shared:/);

  // Shared media pauses the room until everyone has loaded it, like a library pick.
  const state = await host.until('state', (m) => m.state.waitingFor.length > 0);
  assert.equal(state.state.playing, false);

  host.close();
  guest.close();
});

test('host shares a movie with a long subtitle list', async () => {
  const host = await connect();
  host.send({ type: 'create', accessCode: config.accessCode, password: 'rahasia', name: 'Wawan' });
  await host.next('joined');

  const subtitles = Array.from({ length: 100 }, (_, i) => ({
    url: `https://subs.example.com/${i}.vtt?token=${'a'.repeat(500)}`, label: `Indonesian ${i}`, mimeType: 'text/vtt',
  }));
  host.send({ type: 'shareMedia', media: { title: 'Banyak subtitle', url: 'https://cdn.example.com/a.mp4', kind: 'progressive', subtitles } });
  const got = (await host.until('media', (m) => m.media?.title === 'Banyak subtitle')).media;
  assert.equal(got.subtitles.length, 30);
  host.close();
});

test('backup links, subtitle headers and the position reach the members', async () => {
  const host = await connect();
  host.send({ type: 'create', accessCode: config.accessCode, password: 'rahasia', name: 'Wawan' });
  const { roomId } = await host.next('joined');
  const guest = await connect();
  guest.send({ type: 'join', roomId, password: 'rahasia', name: 'Teman' });
  await guest.next('joined');

  const url = 'https://a.example.com/film.mp4';
  host.send({
    type: 'shareMedia',
    position: 90_000,
    media: {
      title: 'Banyak sumber', url, kind: 'progressive',
      subtitles: [{ url: 'https://subs.example.com/id.srt', label: 'Indonesian', mimeType: 'application/x-subrip', headers: { Referer: 'https://a.example.com/', 'bad header': 'x' } }],
      alternatives: [
        { url: 'https://b.example.com/film.m3u8', kind: 'hls', name: 'B', headers: { Origin: 'https://b.example.com' }, referer: 'https://b.example.com/' },
        { url: 'file:///etc/passwd', kind: 'hls' },
        { url: 'https://c.example.com/x', kind: 'torrent' },
      ],
    },
  });
  const isShared = (m) => m.media?.title === 'Banyak sumber';
  const first = (await guest.until('media', isShared)).media;
  assert.deepEqual(first.alternatives, [
    { url: 'https://b.example.com/film.m3u8', kind: 'hls', name: 'B', headers: { Origin: 'https://b.example.com' }, referer: 'https://b.example.com/' },
  ]);
  assert.deepEqual(first.subtitles[0].headers, { Referer: 'https://a.example.com/' });

  assert.equal(hub.rooms.get(roomId).state().position, 90_000);

  // Only the current movie can be topped up, and only by the host.
  guest.send({ type: 'setAlternatives', url, alternatives: [] });
  assert.equal((await guest.until('error', () => true)).code, 'not_host');
  host.send({ type: 'setAlternatives', url: 'https://old.example.com/', alternatives: [] });
  host.send({ type: 'setAlternatives', url, alternatives: [{ url: 'https://d.example.com/film.mp4', kind: 'progressive' }] });
  const second = (await guest.until('media', isShared)).media;
  assert.equal(second.id, first.id);
  assert.deepEqual(second.alternatives.map((a) => a.url), ['https://d.example.com/film.mp4']);
  host.close();
  guest.close();
});

test('an oversized message only closes its own connection', async () => {
  const ws = new WebSocket(`ws://${base}/ws`);
  await new Promise((resolve) => ws.once('open', resolve));
  const closed = new Promise((resolve) => ws.once('close', resolve));
  ws.send('x'.repeat(1024 * 1024));
  assert.equal(await closed, 1009);
  assert.equal((await fetch(`http://${base}/api/health`)).status, 200);
});

test('host can make every member use its subtitle', async () => {
  const host = await connect();
  host.send({ type: 'create', accessCode: config.accessCode, password: 'rahasia', name: 'Wawan' });
  const joined = await host.next('joined');
  assert.deepEqual(await host.next('subtitle'), { type: 'subtitle', forced: false, choice: null });
  const guest = await connect();
  guest.send({ type: 'join', roomId: joined.roomId, password: 'rahasia', name: 'Pasangan' });
  await guest.next('joined');

  guest.send({ type: 'setSubtitle', forced: true, choice: { off: true } });
  assert.equal((await guest.next('error')).code, 'not_host');

  host.send({ type: 'setSubtitle', forced: true, choice: { subSourceId: 'magic-repo-man/indonesian/123', label: 'Release', language: 'id' } });
  const got = await guest.until('subtitle', (m) => m.forced);
  assert.equal(got.choice.subSourceId, 'magic-repo-man/indonesian/123');

  host.send({ type: 'setSubtitle', forced: true, choice: { url: 'file:///sdcard/x.srt' } });
  assert.equal((await host.until('error', () => true)).code, 'bad_request');

  // Someone joining later gets the forced subtitle straight away.
  const late = await connect();
  late.send({ type: 'join', roomId: joined.roomId, password: 'rahasia', name: 'Telat' });
  const lateSub = await late.next('subtitle');
  assert.equal(lateSub.forced, true);
  assert.equal(lateSub.choice.label, 'Release');

  // A new movie keeps the force on but forgets the old movie's subtitle.
  host.send({ type: 'shareMedia', media: { title: 'Episode 2', url: 'https://cdn.example.com/2.m3u8', kind: 'hls', searchTitle: 'Magic Repo Man', year: 2025 } });
  const media = (await guest.until('media', (m) => m.media?.title === 'Episode 2')).media;
  assert.equal(media.searchTitle, 'Magic Repo Man');
  assert.equal(media.year, 2025);
  const later = await connect();
  later.send({ type: 'join', roomId: joined.roomId, password: 'rahasia', name: 'Lagi' });
  assert.deepEqual(await later.next('subtitle'), { type: 'subtitle', forced: true, choice: null });

  for (const c of [host, guest, late, later]) c.close();
});

test('messages outside a room are rejected', async () => {
  const c = await connect();
  c.send({ type: 'control', action: 'play' });
  assert.equal((await c.next('error')).code, 'not_in_room');
  c.send({ type: '__proto__' });
  assert.equal((await c.next('error')).code, 'bad_request');
  c.close();
});
