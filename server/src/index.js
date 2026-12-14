import { createServer as createHttpServer } from 'node:http';
import { Readable } from 'node:stream';
import { fileURLToPath } from 'node:url';
import { WebSocketServer } from 'ws';
import { FailureLimiter, clientIp, safeEqual } from './auth.js';
import { loadConfig } from './config.js';
import { createHub } from './hub.js';
import { ExtensionManager } from './extensions/manager.js';
import { createLibrary } from './library.js';

/** Room for a shared movie with dozens of subtitles, each with a long signed link. */
const MAX_MESSAGE_BYTES = 256 * 1024;

function sendJson(res, status, body) {
  res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' });
  res.end(JSON.stringify(body));
}

async function readJson(req, limit = 64 * 1024) {
  let size = 0;
  const chunks = [];
  for await (const chunk of req) {
    size += chunk.length;
    if (size > limit) throw new Error('Request body too large');
    chunks.push(chunk);
  }
  try {
    return JSON.parse(Buffer.concat(chunks).toString('utf8') || '{}');
  } catch {
    throw new Error('Invalid JSON body');
  }
}

/** Errors caused by the request (bad input) rather than by an upstream service. */
class BadRequest extends Error {}

export function createServer({ config, library, extensions = null, now = Date.now }) {
  const limiter = new FailureLimiter({ now });
  const hub = createHub({ config, library, now, limiter });

  /** Library browsing is for room creators only, so it needs the server access code. */
  function authorized(req, url) {
    const ip = clientIp(req, config.trustProxy);
    if (limiter.isBlocked(ip)) return false;
    const code = req.headers['x-access-code'] ?? url.searchParams.get('key') ?? '';
    if (safeEqual(code, config.accessCode)) return true;
    limiter.fail(ip);
    return false;
  }

  const server = createHttpServer(async (req, res) => {
    const url = new URL(req.url ?? '/', 'http://localhost');
    try {
      if (req.method === 'GET' && url.pathname === '/api/health') {
        return sendJson(res, 200, { ok: true, sources: library.enabled, serverTime: now() });
      }
      if (req.method === 'GET' && url.pathname === '/api/library') {
        if (!authorized(req, url)) return sendJson(res, 401, { error: 'Kode akses salah' });
        return sendJson(res, 200, await library.list());
      }
      const poster = url.pathname.match(/^\/api\/poster\/(jf)\/([^/]+)$/);
      if (req.method === 'GET' && poster) {
        if (!authorized(req, url)) return sendJson(res, 401, { error: 'Kode akses salah' });
        const upstream = await library.poster(`${poster[1]}:${decodeURIComponent(poster[2])}`);
        res.writeHead(200, {
          'Content-Type': upstream.headers.get('content-type') ?? 'image/jpeg',
          'Cache-Control': 'private, max-age=86400',
        });
        return Readable.fromWeb(upstream.body).pipe(res);
      }
      if (url.pathname.startsWith('/api/') && extensions) {
        const handled = await handleExtensionRoute(req, res, url);
        if (handled !== false) return;
      }
      sendJson(res, 404, { error: 'Not found' });
    } catch (err) {
      console.error(`${req.method} ${url.pathname} failed:`, err.message);
      if (!res.headersSent) sendJson(res, err instanceof BadRequest ? 400 : 502, { error: err.message });
      else res.destroy();
    }
  });

  /**
   * Extension management and browsing; all of it needs the access code (only the
   * owner installs extensions and only room creators pick movies).
   * Returns false when the path is not an extension route.
   */
  async function handleExtensionRoute(req, res, url) {
    const route = `${req.method} ${url.pathname}`;
    const routes = {
      'GET /api/extensions': async () => ({ installed: extensions.installed(), repos: extensions.repoUrls() }),
      'GET /api/extensions/available': () => extensions.available(),
      'POST /api/extensions/repos': async () => {
        const { url: repoUrl } = await readJson(req);
        try {
          return await extensions.addRepo(repoUrl);
        } catch (err) {
          throw new BadRequest(err.message);
        }
      },
      'DELETE /api/extensions/repos': async () => {
        await extensions.removeRepo(url.searchParams.get('url') ?? '');
        return { ok: true };
      },
      'POST /api/extensions/install': async () => {
        const { repoUrl, internalName } = await readJson(req);
        try {
          return await extensions.install(String(repoUrl ?? ''), String(internalName ?? ''));
        } catch (err) {
          throw new BadRequest(err.message);
        }
      },
      'DELETE /api/extensions/installed': async () => {
        try {
          await extensions.uninstall(url.searchParams.get('name') ?? '');
        } catch (err) {
          throw new BadRequest(err.message);
        }
        return { ok: true };
      },
      'GET /api/browse': () => extensions.browse(),
      'GET /api/search': async () => {
        const q = (url.searchParams.get('q') ?? '').trim();
        if (!q) throw new BadRequest('Kata kunci kosong');
        return extensions.search(q.slice(0, 200));
      },
      'GET /api/item': async () => {
        const id = url.searchParams.get('id') ?? '';
        if (!id.startsWith('ext:')) throw new BadRequest('Hanya item extension yang punya halaman detail');
        return extensions.details(id.slice('ext:'.length));
      },
    };
    const handler = routes[route];
    if (!handler) return false;
    if (!authorized(req, url)) return sendJson(res, 401, { error: 'Kode akses salah' });
    return sendJson(res, 200, await handler());
  }

  const wss = new WebSocketServer({ noServer: true, maxPayload: MAX_MESSAGE_BYTES });
  server.on('upgrade', (req, socket, head) => {
    if (new URL(req.url ?? '/', 'http://localhost').pathname !== '/ws') {
      socket.destroy();
      return;
    }
    wss.handleUpgrade(req, socket, head, (ws) => {
      ws.isAlive = true;
      ws.on('pong', () => (ws.isAlive = true));
      // ws closes the socket itself; without a listener the error would end the whole process.
      ws.on('error', (err) => console.error('websocket error:', err.message));
      hub.handleConnection(ws, req);
    });
  });

  // Drop phones that vanished without closing the socket (screen off, network switch).
  const heartbeat = setInterval(() => {
    for (const ws of wss.clients) {
      if (!ws.isAlive) {
        ws.terminate();
        continue;
      }
      ws.isAlive = false;
      ws.ping();
    }
  }, 30_000);
  heartbeat.unref();

  server.on('close', () => {
    clearInterval(heartbeat);
    hub.close();
    for (const ws of wss.clients) ws.terminate();
  });

  return { server, hub };
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const config = loadConfig();
  const extensions = await new ExtensionManager(config.extensions).init();
  const library = createLibrary(config, { extensions });
  const { server } = createServer({ config, library, extensions });
  server.listen(config.port, config.host, () => {
    console.log(`MR-Stream server listening on ${config.host ?? ''}:${config.port} (sources: ${library.enabled.join(', ') || 'none'})`);
  });
  for (const signal of ['SIGINT', 'SIGTERM']) {
    process.on(signal, () => {
      server.close();
      process.exit(0);
    });
  }
}
