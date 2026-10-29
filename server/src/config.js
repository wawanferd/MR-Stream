import path from 'node:path';
import { fileURLToPath } from 'node:url';

const env = process.env;
const serverRoot = fileURLToPath(new URL('..', import.meta.url));

function list(value, fallback) {
  return (value ?? fallback)
    .split(',')
    .map((s) => s.trim().toLowerCase())
    .filter(Boolean);
}

function trimSlash(url) {
  return url.replace(/\/+$/, '');
}

export function loadConfig() {
  const config = {
    port: Number(env.PORT ?? 8080),
    // Interface to listen on. 127.0.0.1 = reachable only through Cloudflare Tunnel on this PC.
    host: env.HOST || undefined,
    // TRUST_PROXY=cloudflare: read the phone's address from CF-Connecting-IP (Cloudflare Tunnel).
    trustProxy: (env.TRUST_PROXY ?? '').toLowerCase() === 'cloudflare',
    // Shared secret needed to browse the library and create rooms.
    // Room members only need the room password.
    accessCode: env.ACCESS_CODE ?? '',
    maxRooms: Number(env.MAX_ROOMS ?? 20),
    extensions: {
      // Installed extensions and their state (survives updates of the code).
      dataDir: path.resolve(env.EXTENSIONS_DIR ?? path.join(serverRoot, 'data', 'extensions')),
      // Repository bundled with MR-Stream (the repo's extensions/ folder).
      builtinRepoDir: path.resolve(env.BUILTIN_EXTENSIONS_DIR ?? path.join(serverRoot, '..', 'extensions')),
    },
    jellyfin: null,
    r2: null,
  };

  if (config.accessCode.length < 8) {
    throw new Error('ACCESS_CODE must be set and at least 8 characters long');
  }

  if (env.JELLYFIN_URL) {
    if (!env.JELLYFIN_USERNAME) throw new Error('JELLYFIN_USERNAME is required when JELLYFIN_URL is set');
    config.jellyfin = {
      // Address the server uses to talk to Jellyfin (e.g. http://jellyfin:8096 inside Docker).
      url: trimSlash(env.JELLYFIN_URL),
      // Address the phones use to stream from Jellyfin (e.g. http://minipc:8096 over Tailscale).
      publicUrl: trimSlash(env.JELLYFIN_PUBLIC_URL ?? env.JELLYFIN_URL),
      username: env.JELLYFIN_USERNAME,
      password: env.JELLYFIN_PASSWORD ?? '',
      maxBitrate: Number(env.JELLYFIN_MAX_BITRATE ?? 120_000_000),
      // Codecs both target phones (POCO X6 Pro / X5 Pro) decode in hardware.
      // Anything else gets remuxed/transcoded by Jellyfin.
      videoCodecs: list(env.JELLYFIN_VIDEO_CODECS, 'h264,hevc,vp9'),
      audioCodecs: list(env.JELLYFIN_AUDIO_CODECS, 'aac,mp3,opus,flac,vorbis'),
    };
  }

  if (env.R2_BUCKET) {
    for (const key of ['R2_ACCESS_KEY_ID', 'R2_SECRET_ACCESS_KEY']) {
      if (!env[key]) throw new Error(`${key} is required when R2_BUCKET is set`);
    }
    if (!env.R2_ACCOUNT_ID && !env.R2_ENDPOINT) {
      throw new Error('R2_ACCOUNT_ID or R2_ENDPOINT is required when R2_BUCKET is set');
    }
    config.r2 = {
      bucket: env.R2_BUCKET,
      endpoint: env.R2_ENDPOINT ?? `https://${env.R2_ACCOUNT_ID}.r2.cloudflarestorage.com`,
      accessKeyId: env.R2_ACCESS_KEY_ID,
      secretAccessKey: env.R2_SECRET_ACCESS_KEY,
      prefix: env.R2_PREFIX ?? '',
      urlTtlSeconds: Number(env.R2_URL_TTL_SECONDS ?? 12 * 3600),
    };
  }

  return config;
}
