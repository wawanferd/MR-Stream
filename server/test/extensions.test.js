import assert from 'node:assert/strict';
import { mkdtemp, readFile, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { test } from 'node:test';
import { ExtensionManager } from '../src/extensions/manager.js';
import { loadExtension, pickLink } from '../src/extensions/runtime.js';
import { createServer } from '../src/index.js';
import { libraryFromSources } from '../src/library.js';

const DEMO_EXTENSION = `
mrstream.registerProvider({
  name: 'Demo',
  mainPage: [{ name: 'Baru', data: 'new' }],
  async getMainPage(request) {
    return { items: [{ id: 'film-1', title: 'Film Satu (' + request.data + ')', year: '2001' }, { title: 'tanpa id' }] };
  },
  async search(query) {
    return [{ id: 'film-1', title: 'Hasil ' + query }];
  },
  async load(id) {
    if (id === 'serial') {
      return { id, title: 'Serial', episodes: [{ id: 'serial/e1', title: 'Pilot', season: 1, episode: 1 }] };
    }
    return { id, title: 'Film Satu', year: 2001 };
  },
  async loadLinks(id) {
    return {
      links: [
        { url: 'https://cdn.example/' + id + '/480.mp4', quality: '480p' },
        { url: 'https://cdn.example/' + id + '/master.m3u8', quality: 1080, headers: { Referer: 'https://example/' } },
        { url: 'file:///etc/passwd', quality: 2160 },
      ],
      subtitles: [{ url: 'https://cdn.example/' + id + '.vtt', language: 'id' }],
    };
  },
});
`;

async function makeRepo(extensionCode = DEMO_EXTENSION, version = 1) {
  const dir = await mkdtemp(path.join(tmpdir(), 'mrs-repo-'));
  await writeFile(path.join(dir, 'repo.json'), JSON.stringify({ name: 'Tes', manifestVersion: 1, pluginLists: ['plugins.json'] }));
  await writeFile(
    path.join(dir, 'plugins.json'),
    JSON.stringify([{ name: 'Demo', internalName: 'demo', url: 'demo.js', version, apiVersion: 1, status: 1 }]),
  );
  await writeFile(path.join(dir, 'demo.js'), extensionCode);
  return dir;
}

async function makeManager(repoDir) {
  const dataDir = await mkdtemp(path.join(tmpdir(), 'mrs-data-'));
  const quiet = { log() {}, error() {} };
  return new ExtensionManager({ dataDir, builtinRepoDir: repoDir, logger: quiet }).init();
}

test('extension runtime validates and normalizes provider output', async () => {
  const provider = loadExtension(DEMO_EXTENSION, { internalName: 'demo', logger: { log() {} } });
  assert.equal(provider.name, 'Demo');
  assert.deepEqual(provider.mainPage, [{ name: 'Baru', data: 'new' }]);

  const page = await provider.getMainPage(provider.mainPage[0]);
  assert.deepEqual(page.items, [{ id: 'film-1', title: 'Film Satu (new)', year: 2001, posterUrl: null, type: 'movie' }]);

  const serial = await provider.load('serial');
  assert.equal(serial.type, 'series');
  assert.equal(serial.episodes[0].title, 'Pilot');

  const { links, subtitles } = await provider.loadLinks('film-1');
  assert.deepEqual(
    links.map((l) => [l.height, l.kind]),
    [
      [1080, 'hls'],
      [480, 'progressive'],
    ],
    'non-http links are dropped, best first, m3u8 detected',
  );
  assert.equal(links[0].headers.Referer, 'https://example/');
  assert.equal(subtitles[0].mimeType, 'text/vtt');
});

test('extensions cannot reach Node internals or eval, and must register a provider', () => {
  const probe = `mrstream.registerProvider({ name: typeof process + '/' + typeof require, search() {}, load() {}, loadLinks() {} })`;
  assert.equal(loadExtension(probe, { internalName: 'p' }).name, 'undefined/undefined');
  assert.throws(() => loadExtension('eval("1")', { internalName: 'e' }), /Code generation from strings disallowed/);
  assert.throws(() => loadExtension('const x = 1;', { internalName: 'n' }), /did not call mrstream.registerProvider/);
  assert.throws(() => loadExtension('mrstream.registerProvider({ search() {} })', { internalName: 'm' }), /missing load/);
  assert.throws(() => loadExtension('while (true) {}', { internalName: 'loop' }), /timed out/);
});

test('slow extension calls time out instead of hanging a room', async () => {
  const code = `mrstream.registerProvider({ search() { return new Promise(() => {}) }, load() {}, loadLinks() {} })`;
  const provider = loadExtension(code, { internalName: 'slow' });
  const original = globalThis.setTimeout;
  // Speed up the 30 s call timeout for the test.
  globalThis.setTimeout = (fn, ms, ...rest) => original(fn, Math.min(ms, 20), ...rest);
  try {
    await assert.rejects(provider.search('x'), /timed out/);
  } finally {
    globalThis.setTimeout = original;
  }
});

test('pickLink offers one choice per distinct file', () => {
  const links = [1080, 480, 240].map((height) => ({ url: `u${height}`, height }));
  assert.deepEqual(pickLink(links, 'original').qualities, ['original', '480p']);
  assert.equal(pickLink(links, 'original').link.height, 1080);
  assert.equal(pickLink(links, '480p').link.height, 480);
  // 720p is not on the menu for this movie: best file that fits under 720 lines.
  assert.equal(pickLink(links, '720p').link.height, 480);
  assert.equal(pickLink([], 'original'), null);
});

test('manager installs from the built-in repo, persists, browses, resolves and uninstalls', async () => {
  const repoDir = await makeRepo();
  const manager = await makeManager(repoDir);

  const { repos } = await manager.available();
  assert.equal(repos[0].builtin, true);
  assert.equal(repos[0].plugins[0].installedVersion, null);

  await manager.install(repos[0].url, 'demo');
  assert.deepEqual(manager.installed().map((i) => [i.internalName, i.version, i.mainPage]), [['demo', 1, ['Baru']]]);

  // A restart loads what was installed.
  const restarted = await new ExtensionManager({ dataDir: manager.dataDir, builtinRepoDir: repoDir, logger: { log() {}, error() {} } }).init();
  assert.ok(restarted.providers.has('demo'));

  const { sections } = await manager.browse();
  assert.equal(sections[0].name, 'Baru');
  const item = sections[0].items[0];
  assert.match(item.id, /^ext:demo:/);
  assert.equal(item.provider, 'Demo');

  const series = await manager.details(ExtensionManager.mediaId('demo', 'serial').slice(4));
  assert.equal(series.episodes[0].id, ExtensionManager.mediaId('demo', 'serial/e1'));
  assert.deepEqual(await manager.describe(series.episodes[0].id.slice(4)), { title: 'Serial · S1E1 Pilot', durationMs: null });

  const media = await manager.resolve(item.id.slice(4), { quality: '480p' });
  assert.equal(media.url, 'https://cdn.example/film-1/480.mp4');
  assert.equal(media.quality, '480p');
  assert.deepEqual(media.qualities, ['original', '480p']);
  const best = await manager.resolve(item.id.slice(4), { quality: 'original' });
  assert.equal(best.kind, 'hls');
  assert.deepEqual(best.headers, { Referer: 'https://example/' });

  await manager.uninstall('demo');
  assert.equal(manager.installed().length, 0);
  assert.equal(JSON.parse(await readFile(path.join(manager.dataDir, 'state.json'), 'utf8')).installed.demo, undefined);
});

test('a broken update never replaces a working extension', async () => {
  const repoDir = await makeRepo();
  const manager = await makeManager(repoDir);
  const repoUrl = (await manager.available()).repos[0].url;
  await manager.install(repoUrl, 'demo');

  await writeFile(path.join(repoDir, 'demo.js'), 'syntax error here(');
  await writeFile(
    path.join(repoDir, 'plugins.json'),
    JSON.stringify([{ name: 'Demo', internalName: 'demo', url: 'demo.js', version: 2, apiVersion: 1 }]),
  );
  const plugin = (await manager.available()).repos[0].plugins[0];
  assert.equal(plugin.updateAvailable, true);
  await assert.rejects(manager.install(repoUrl, 'demo'));
  assert.equal(manager.installed()[0].version, 1);
  assert.equal(await readFile(path.join(manager.dataDir, 'plugins', 'demo.js'), 'utf8'), DEMO_EXTENSION);
});

test('only http(s) repositories can be added, and local files only from the built-in repo', async () => {
  const manager = await makeManager(await makeRepo());
  await assert.rejects(manager.addRepo('file:///etc/repo.json'), /http/);
  manager.state.repos.push('file:///etc/passwd');
  const { errors } = await manager.available();
  assert.match(errors[0].message, /only allowed for the built-in repository/);
});

test('extension HTTP API needs the access code', async () => {
  const manager = await makeManager(await makeRepo());
  const config = { accessCode: 'kode-akses-123', maxRooms: 5 };
  const { server } = createServer({ config, library: libraryFromSources({ ext: manager }), extensions: manager });
  await new Promise((resolve) => server.listen(0, resolve));
  const base = `http://127.0.0.1:${server.address().port}`;
  const headers = { 'X-Access-Code': config.accessCode, 'Content-Type': 'application/json' };
  try {
    assert.equal((await fetch(`${base}/api/extensions`)).status, 401);

    const available = await (await fetch(`${base}/api/extensions/available`, { headers })).json();
    const repoUrl = available.repos[0].url;
    const install = await fetch(`${base}/api/extensions/install`, {
      method: 'POST',
      headers,
      body: JSON.stringify({ repoUrl, internalName: 'demo' }),
    });
    assert.equal(install.status, 200);

    const search = await (await fetch(`${base}/api/search?q=batman`, { headers })).json();
    assert.equal(search.results[0].items[0].title, 'Hasil batman');

    const item = await (await fetch(`${base}/api/item?id=${encodeURIComponent(search.results[0].items[0].id)}`, { headers })).json();
    assert.equal(item.title, 'Film Satu');

    const bad = await fetch(`${base}/api/extensions/repos`, { method: 'POST', headers, body: JSON.stringify({ url: 'ftp://x' }) });
    assert.equal(bad.status, 400);

    const removed = await fetch(`${base}/api/extensions/installed?name=demo`, { method: 'DELETE', headers });
    assert.equal(removed.status, 200);
  } finally {
    server.close();
  }
});
