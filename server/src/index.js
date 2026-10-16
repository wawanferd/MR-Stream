import { createServer as createHttpServer } from 'node:http';
import { Readable } from 'node:stream';
import { fileURLToPath } from 'node:url';
import { WebSocketServer } from 'ws';
import { FailureLimiter, safeEqual } from './auth.js';
import { loadConfig } from './config.js';
import { createHub } from './hub.js';
import { createLibrary } from './library.js';

function sendJson(res, status, body) {
  res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' });
  res.end(JSON.stringify(body));
}

export function createServer({ config, library, now = Date.now }) {
  const limiter = new FailureLimiter({ now });
  const hub = createHub({ config, library, now, limiter });

  /** Library browsing is for room creators only, so it needs the server access code. */
  function authorized(req, url) {
    const ip = req.socket.remoteAddress ?? 'unknown';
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
      sendJson(res, 404, { error: 'Not found' });
    } catch (err) {
      console.error(`${req.method} ${url.pathname} failed:`, err.message);
      if (!res.headersSent) sendJson(res, 502, { error: err.message });
      else res.destroy();
    }
  });

  const wss = new WebSocketServer({ noServer: true, maxPayload: 16 * 1024 });
  server.on('upgrade', (req, socket, head) => {
    if (new URL(req.url ?? '/', 'http://localhost').pathname !== '/ws') {
      socket.destroy();
      return;
    }
    wss.handleUpgrade(req, socket, head, (ws) => {
      ws.isAlive = true;
      ws.on('pong', () => (ws.isAlive = true));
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
  const library = createLibrary(config);
  const { server } = createServer({ config, library });
  server.listen(config.port, () => {
    console.log(`MR-Stream server listening on :${config.port} (sources: ${library.enabled.join(', ') || 'none'})`);
  });
  for (const signal of ['SIGINT', 'SIGTERM']) {
    process.on(signal, () => {
      server.close();
      process.exit(0);
    });
  }
}
