import { mkdir, readFile, rm, writeFile } from 'node:fs/promises';
import { fileURLToPath, pathToFileURL } from 'node:url';
import path from 'node:path';
import { API_VERSION, loadExtension, pickLink } from './runtime.js';

const MAX_FILE_BYTES = 2 * 1024 * 1024;
const LINK_CACHE_MS = 2 * 60_000;
const INTERNAL_NAME = /^[A-Za-z0-9_-]{1,64}$/;

/**
 * Repositories and installed extensions, following CloudStream's layout:
 *
 *   repo.json     { name, description, manifestVersion: 1, pluginLists: ["plugins.json"] }
 *   plugins.json  [{ name, internalName, url: "my-ext.js", version, apiVersion, status, ... }]
 *
 * Relative URLs resolve against the file that mentions them. The repository bundled
 * in this project's `extensions/` folder is always available ("built-in").
 */
export class ExtensionManager {
  constructor({ dataDir, builtinRepoDir, fetchImpl = fetch, logger = console }) {
    this.dataDir = dataDir;
    this.builtinRepoUrl = builtinRepoDir ? pathToFileURL(path.join(builtinRepoDir, 'repo.json')).href : null;
    this.fetch = fetchImpl;
    this.logger = logger;
    this.state = { repos: [], installed: {} };
    /** @type {Map<string, ReturnType<typeof loadExtension>>} */
    this.providers = new Map();
    this.loadErrors = new Map();
    this.linkCache = new Map();
    this.titles = new Map();
  }

  get #statePath() {
    return path.join(this.dataDir, 'state.json');
  }

  #pluginPath(internalName) {
    return path.join(this.dataDir, 'plugins', `${internalName}.js`);
  }

  async init() {
    await mkdir(path.join(this.dataDir, 'plugins'), { recursive: true });
    try {
      this.state = { repos: [], installed: {}, ...JSON.parse(await readFile(this.#statePath, 'utf8')) };
    } catch (err) {
      if (err.code !== 'ENOENT') this.logger.error('Cannot read extension state:', err.message);
    }
    for (const internalName of Object.keys(this.state.installed)) {
      try {
        this.#activate(internalName, await readFile(this.#pluginPath(internalName), 'utf8'));
      } catch (err) {
        this.loadErrors.set(internalName, err.message);
        this.logger.error(`Extension ${internalName} failed to load:`, err.message);
      }
    }
    if (this.providers.size) this.logger.log(`Extensions loaded: ${[...this.providers.keys()].join(', ')}`);
    return this;
  }

  async #save() {
    await writeFile(this.#statePath, JSON.stringify(this.state, null, 2));
  }

  #activate(internalName, code) {
    const provider = loadExtension(code, { internalName, fetchImpl: this.fetch, logger: this.logger });
    this.providers.set(internalName, provider);
    this.loadErrors.delete(internalName);
    this.linkCache.clear();
    return provider;
  }

  /** Reads a repository file over http(s), or from disk for the built-in repository only. */
  async #readText(url) {
    const target = new URL(url);
    let text;
    if (target.protocol === 'file:') {
      if (!this.builtinRepoUrl || !target.href.startsWith(new URL('.', this.builtinRepoUrl).href)) {
        throw new Error('Local files are only allowed for the built-in repository');
      }
      text = await readFile(fileURLToPath(target), 'utf8');
    } else if (target.protocol === 'http:' || target.protocol === 'https:') {
      const res = await this.fetch(target, { signal: AbortSignal.timeout(20_000), headers: { 'Cache-Control': 'no-cache' } });
      if (!res.ok) throw new Error(`HTTP ${res.status} for ${url}`);
      text = await res.text();
    } else {
      throw new Error(`Unsupported URL: ${url}`);
    }
    if (text.length > MAX_FILE_BYTES) throw new Error(`File too large: ${url}`);
    return text;
  }

  async #readJson(url) {
    try {
      return JSON.parse(await this.#readText(url));
    } catch (err) {
      throw new Error(err instanceof SyntaxError ? `Invalid JSON in ${url}` : err.message);
    }
  }

  repoUrls() {
    return [...(this.builtinRepoUrl ? [this.builtinRepoUrl] : []), ...this.state.repos];
  }

  async addRepo(url) {
    const target = new URL(String(url).trim());
    if (target.protocol !== 'https:' && target.protocol !== 'http:') throw new Error('Repository URL must start with http(s)://');
    const repo = await this.#readJson(target.href);
    if (!repo?.name || !Array.isArray(repo.pluginLists)) throw new Error('Not a repository (needs "name" and "pluginLists")');
    if (!this.state.repos.includes(target.href)) {
      this.state.repos.push(target.href);
      await this.#save();
    }
    return { url: target.href, name: repo.name };
  }

  async removeRepo(url) {
    this.state.repos = this.state.repos.filter((r) => r !== url);
    await this.#save();
  }

  /** Every plugin offered by every repository, with install status. */
  async available() {
    const errors = [];
    const repos = await Promise.all(
      this.repoUrls().map(async (repoUrl) => {
        try {
          const repo = await this.#readJson(repoUrl);
          const lists = await Promise.all(
            (repo.pluginLists ?? []).map(async (listUrl) => {
              const absolute = new URL(listUrl, repoUrl).href;
              const plugins = await this.#readJson(absolute);
              return (Array.isArray(plugins) ? plugins : []).map((p) => this.#describePlugin(p, absolute, repoUrl));
            }),
          );
          return {
            url: repoUrl,
            builtin: repoUrl === this.builtinRepoUrl,
            name: String(repo.name ?? repoUrl),
            description: repo.description ?? null,
            iconUrl: repo.iconUrl ?? null,
            plugins: lists.flat().filter(Boolean),
          };
        } catch (err) {
          errors.push({ repo: repoUrl, message: err.message });
          return null;
        }
      }),
    );
    return { repos: repos.filter(Boolean), errors };
  }

  #describePlugin(p, listUrl, repoUrl) {
    if (!p || !INTERNAL_NAME.test(String(p.internalName ?? '')) || !p.url) return null;
    const installed = this.state.installed[p.internalName];
    return {
      internalName: p.internalName,
      name: String(p.name ?? p.internalName),
      description: p.description ?? null,
      version: Number(p.version ?? 0),
      apiVersion: Number(p.apiVersion ?? API_VERSION),
      status: Number(p.status ?? 1),
      authors: Array.isArray(p.authors) ? p.authors.map(String) : [],
      language: p.language ?? null,
      tvTypes: Array.isArray(p.tvTypes) ? p.tvTypes.map(String) : [],
      iconUrl: p.iconUrl ?? null,
      fileSize: p.fileSize ?? null,
      url: new URL(p.url, listUrl).href,
      repoUrl,
      installedVersion: installed?.version ?? null,
      updateAvailable: Boolean(installed && installed.repoUrl === repoUrl && Number(p.version ?? 0) > installed.version),
      compatible: Number(p.apiVersion ?? API_VERSION) <= API_VERSION,
    };
  }

  async install(repoUrl, internalName) {
    const { repos } = await this.available();
    const plugin = repos.find((r) => r.url === repoUrl)?.plugins.find((p) => p.internalName === internalName);
    if (!plugin) throw new Error(`Extension ${internalName} not found in that repository`);
    if (!plugin.compatible) throw new Error(`${plugin.name} needs a newer MR-Stream (API ${plugin.apiVersion})`);

    const code = await this.#readText(plugin.url);
    // Validate before writing anything, so a broken update never replaces a working version.
    const provider = this.#activate(internalName, code);
    await writeFile(this.#pluginPath(internalName), code);
    this.state.installed[internalName] = {
      name: plugin.name,
      version: plugin.version,
      repoUrl,
      url: plugin.url,
      language: plugin.language,
      iconUrl: plugin.iconUrl,
      description: plugin.description,
      installedAt: new Date().toISOString(),
    };
    await this.#save();
    this.logger.log(`Installed extension ${internalName} v${plugin.version} (${provider.name})`);
    return this.installed().find((i) => i.internalName === internalName);
  }

  async uninstall(internalName) {
    if (!this.state.installed[internalName]) throw new Error('Not installed');
    delete this.state.installed[internalName];
    this.providers.delete(internalName);
    this.loadErrors.delete(internalName);
    await rm(this.#pluginPath(internalName), { force: true });
    await this.#save();
  }

  installed() {
    return Object.entries(this.state.installed).map(([internalName, meta]) => {
      const provider = this.providers.get(internalName);
      return {
        internalName,
        name: provider?.name ?? meta.name,
        version: meta.version,
        repoUrl: meta.repoUrl,
        language: provider?.language ?? meta.language ?? null,
        iconUrl: meta.iconUrl ?? null,
        description: meta.description ?? null,
        mainPage: provider?.mainPage.map((m) => m.name) ?? [],
        error: this.loadErrors.get(internalName) ?? null,
      };
    });
  }

  #provider(internalName) {
    const provider = this.providers.get(internalName);
    if (!provider) throw new Error(`Extension ${internalName} is not installed`);
    return provider;
  }

  // ---- Library ids: "ext:<internalName>:<base64url(provider id)>" ----

  static mediaId(internalName, id) {
    return `ext:${internalName}:${Buffer.from(id, 'utf8').toString('base64url')}`;
  }

  static parseId(sourceId) {
    const sep = sourceId.indexOf(':');
    if (sep <= 0) throw new Error(`Bad extension media id: ${sourceId}`);
    return [sourceId.slice(0, sep), Buffer.from(sourceId.slice(sep + 1), 'base64url').toString('utf8')];
  }

  #toLibraryItem(internalName, providerName, item) {
    return {
      id: ExtensionManager.mediaId(internalName, item.id),
      title: item.title,
      year: item.year,
      durationMs: null,
      source: 'ext',
      provider: providerName,
      type: item.type,
      posterUrl: item.posterUrl,
    };
  }

  /** First page of every main-page section of every extension, as rows for the library screen. */
  async browse() {
    const errors = [];
    const sections = [];
    await Promise.all(
      [...this.providers.values()].map(async (provider) => {
        const rows = await Promise.all(
          provider.mainPage.map(async (request) => {
            try {
              const { items } = await provider.getMainPage(request, 1);
              return { provider: provider.internalName, providerName: provider.name, name: request.name, items: items.map((i) => this.#toLibraryItem(provider.internalName, provider.name, i)) };
            } catch (err) {
              errors.push({ source: provider.name, message: err.message });
              return null;
            }
          }),
        );
        sections.push(...rows.filter((r) => r && r.items.length));
      }),
    );
    // Keep a stable order: by extension, then as the extension declared its sections.
    const order = [...this.providers.keys()];
    sections.sort((a, b) => order.indexOf(a.provider) - order.indexOf(b.provider));
    return { sections, errors };
  }

  async search(query) {
    const errors = [];
    const results = await Promise.all(
      [...this.providers.values()].map(async (provider) => {
        try {
          const items = await provider.search(query);
          return { provider: provider.internalName, providerName: provider.name, items: items.map((i) => this.#toLibraryItem(provider.internalName, provider.name, i)) };
        } catch (err) {
          errors.push({ source: provider.name, message: err.message });
          return null;
        }
      }),
    );
    return { results: results.filter((r) => r && r.items.length), errors };
  }

  /** Details page: for a series, each episode gets its own playable media id. */
  async details(sourceId) {
    const [internalName, id] = ExtensionManager.parseId(sourceId);
    const provider = this.#provider(internalName);
    const item = await provider.load(id);
    this.titles.set(`${internalName}:${item.id}`, item.title);
    const episodes = item.episodes.map((e) => {
      const label = [e.season !== null ? `S${e.season}` : null, e.episode !== null ? `E${e.episode}` : null].filter(Boolean).join('');
      const title = `${item.title} · ${label ? `${label} ` : ''}${e.title}`;
      this.titles.set(`${internalName}:${e.id}`, title);
      return { ...e, id: ExtensionManager.mediaId(internalName, e.id) };
    });
    return { ...item, id: ExtensionManager.mediaId(internalName, item.id), provider: provider.name, episodes };
  }

  // ---- Media source interface used by the library (see library.js) ----

  async describe(sourceId) {
    const [internalName, id] = ExtensionManager.parseId(sourceId);
    const known = this.titles.get(`${internalName}:${id}`);
    if (known) return { title: known, durationMs: null };
    const item = await this.#provider(internalName).load(id);
    return { title: item.title, durationMs: item.durationMs };
  }

  async resolve(sourceId, { quality = 'original' } = {}) {
    const [internalName, id] = ExtensionManager.parseId(sourceId);
    const key = `${internalName}:${id}`;
    let cached = this.linkCache.get(key);
    // Everyone in a room resolves the same movie at once; ask the website only once.
    if (!cached || Date.now() - cached.at > LINK_CACHE_MS) {
      cached = { at: Date.now(), result: this.#provider(internalName).loadLinks(id) };
      this.linkCache.set(key, cached);
      cached.result.catch(() => this.linkCache.delete(key));
    }
    const { links, subtitles } = await cached.result;
    const picked = pickLink(links, quality);
    if (!picked) throw new Error('The extension found no playable link');
    return {
      url: picked.link.url,
      kind: picked.link.kind,
      headers: picked.link.headers,
      subtitles,
      durationMs: null,
      quality: picked.quality,
      qualities: picked.qualities,
      release: async () => {},
    };
  }
}
