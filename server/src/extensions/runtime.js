import vm from 'node:vm';
import * as cheerio from 'cheerio';
import { QUALITY_ORDER, QUALITY_PRESETS } from '../quality.js';

/**
 * Extensions are plain JavaScript files modelled on CloudStream's MainAPI:
 *
 *   mrstream.registerProvider({
 *     name: 'Contoh',
 *     mainPage: [{ name: 'Populer', data: 'popular' }],
 *     async getMainPage(request, page) { return { items: [...], hasNext: false } },
 *     async search(query) { return [...] },
 *     async load(id) { return { id, title, type: 'movie' | 'series', episodes: [...] } },
 *     async loadLinks(id) { return { links: [...], subtitles: [...] } },
 *   });
 *
 * They run in their own V8 context that only sees the `mrstream` helper object and
 * a few web globals. That keeps honest extensions tidy but is NOT a security
 * boundary (Node's vm module is not a sandbox), so, as with CloudStream, only
 * install extensions you trust.
 */
export const API_VERSION = 1;

const LOAD_TIMEOUT_MS = 2_000;
const CALL_TIMEOUT_MS = 30_000;
const FETCH_TIMEOUT_MS = 20_000;
const MAX_RESPONSE_BYTES = 10 * 1024 * 1024;
const USER_AGENT = 'Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36 MR-Stream';

const SUBTITLE_MIME = { srt: 'application/x-subrip', vtt: 'text/vtt', ass: 'text/x-ssa', ssa: 'text/x-ssa' };

function withTimeout(promise, ms, what) {
  let timer;
  const timeout = new Promise((_, reject) => {
    timer = setTimeout(() => reject(new Error(`${what} timed out after ${ms / 1000}s`)), ms);
  });
  return Promise.race([promise, timeout]).finally(() => clearTimeout(timer));
}

function makeHelpers(fetchImpl, log) {
  async function request(url, options = {}) {
    const target = new URL(String(url));
    if (target.protocol !== 'http:' && target.protocol !== 'https:') throw new Error(`Only http(s) URLs: ${url}`);
    const res = await fetchImpl(target, {
      method: options.method ?? 'GET',
      headers: { 'User-Agent': USER_AGENT, ...options.headers },
      body: options.body,
      redirect: 'follow',
      signal: AbortSignal.timeout(options.timeoutMs ?? FETCH_TIMEOUT_MS),
    });
    const length = Number(res.headers.get('content-length') ?? 0);
    if (length > MAX_RESPONSE_BYTES) throw new Error(`Response too large (${length} bytes): ${url}`);
    const text = await res.text();
    if (text.length > MAX_RESPONSE_BYTES) throw new Error(`Response too large: ${url}`);
    return { ok: res.ok, status: res.status, url: res.url, headers: Object.fromEntries(res.headers), text };
  }

  return {
    apiVersion: API_VERSION,
    /** Like fetch, but returns `{ ok, status, url, headers, text }` and enforces timeouts and size limits. */
    request,
    async get(url, options) {
      const res = await request(url, options);
      if (!res.ok) throw new Error(`HTTP ${res.status} for ${url}`);
      return res.text;
    },
    async getJson(url, options) {
      return JSON.parse(await this.get(url, options));
    },
    /** Parses HTML with cheerio (the jQuery-like API CloudStream extensions get from Jsoup). */
    parseHtml(html) {
      return cheerio.load(html);
    },
    log,
  };
}

/** Evaluates an extension's source and returns its provider with every call wrapped and validated. */
export function loadExtension(code, { internalName, fetchImpl = fetch, logger = console }) {
  const log = (...args) => logger.log(`[ext ${internalName}]`, ...args);
  let registered = null;
  const helpers = makeHelpers(fetchImpl, log);
  helpers.registerProvider = (provider) => {
    if (registered) throw new Error('registerProvider() may only be called once');
    registered = provider;
  };

  const context = vm.createContext(
    {
      mrstream: helpers,
      console: { log, info: log, warn: log, error: log, debug: () => {} },
      URL,
      URLSearchParams,
      TextEncoder,
      TextDecoder,
      atob,
      btoa,
      setTimeout,
      clearTimeout,
    },
    { name: `extension:${internalName}`, codeGeneration: { strings: false, wasm: false } },
  );
  new vm.Script(String(code), { filename: `${internalName}.js` }).runInContext(context, { timeout: LOAD_TIMEOUT_MS });

  if (!registered || typeof registered !== 'object') {
    throw new Error('Extension did not call mrstream.registerProvider({...})');
  }
  for (const fn of ['search', 'load', 'loadLinks']) {
    if (typeof registered[fn] !== 'function') throw new Error(`Provider is missing ${fn}()`);
  }
  return wrapProvider(registered, internalName);
}

// Arrays coming out of the extension's context belong to another realm; copy them
// into plain server-side arrays before mapping.
const toArray = (v) => (Array.isArray(v) ? Array.from(v) : []);
const str = (v) => (v === undefined || v === null ? null : String(v));
const num = (v) => (Number.isFinite(Number(v)) && v !== null && v !== '' ? Number(v) : null);

function normalizeItem(item) {
  if (!item || item.id === undefined || item.id === null) return null;
  return {
    id: String(item.id),
    title: str(item.title) ?? 'Tanpa judul',
    year: num(item.year),
    posterUrl: str(item.posterUrl),
    type: item.type === 'series' ? 'series' : 'movie',
  };
}

function normalizeItems(list) {
  return toArray(list).map(normalizeItem).filter(Boolean);
}

function heightOf(quality) {
  if (typeof quality === 'number') return quality;
  const match = /(\d{3,4})p?/i.exec(String(quality ?? ''));
  if (match) return Number(match[1]);
  return /4k|uhd/i.test(String(quality ?? '')) ? 2160 : null;
}

function normalizeLinks(result) {
  const links = toArray(result?.links)
    .filter((l) => l && typeof l.url === 'string' && /^https?:\/\//.test(l.url))
    .map((l) => ({
      url: l.url,
      name: str(l.name),
      kind: l.kind === 'hls' || /\.m3u8(\?|$)/i.test(l.url) ? 'hls' : 'progressive',
      height: heightOf(l.quality),
      headers: Object.fromEntries(
        Object.entries(l.headers ?? {}).filter(([k, v]) => typeof k === 'string' && typeof v === 'string'),
      ),
    }))
    // Best first; links without a known height go last.
    .sort((a, b) => (b.height ?? 0) - (a.height ?? 0));
  const subtitles = toArray(result?.subtitles)
    .filter((s) => s && typeof s.url === 'string' && /^https?:\/\//.test(s.url))
    .map((s) => {
      const ext = s.url.split('?')[0].split('.').pop().toLowerCase();
      return {
        url: s.url,
        label: str(s.label) ?? str(s.language) ?? 'Subtitle',
        language: str(s.language),
        mimeType: str(s.mimeType) ?? SUBTITLE_MIME[ext] ?? 'application/x-subrip',
      };
    });
  return { links, subtitles };
}

/**
 * Picks a link for a quality level. Offers one choice per distinct link: "original"
 * for the best one, then each preset whose best fitting link is a different file.
 */
export function pickLink(links, quality) {
  if (links.length === 0) return null;
  const fitting = (height) => links.find((l) => l.height !== null && l.height <= height);
  // Smallest preset a link fits in, e.g. a 480-line file is "480p", not "720p".
  const presetsSmallestFirst = QUALITY_ORDER.slice(1).reverse();
  const labelOf = (link) => presetsSmallestFirst.find((q) => link.height <= QUALITY_PRESETS[q].height);
  const options = [{ quality: 'original', link: links[0] }];
  for (const link of links.slice(1)) {
    const label = link.height === null ? undefined : labelOf(link);
    if (label && !options.some((o) => o.quality === label)) options.push({ quality: label, link });
  }
  // A quality from the menu maps to exactly the link shown for it; anything else
  // (e.g. a preference carried over from another movie) takes the best fitting link.
  const preset = QUALITY_PRESETS[quality];
  const wanted = preset ? (fitting(preset.height) ?? links[links.length - 1]) : links[0];
  const chosen =
    options.find((o) => o.quality === quality) ?? options.find((o) => o.link === wanted) ?? options[options.length - 1];
  return { link: chosen.link, quality: chosen.quality, qualities: options.map((o) => o.quality) };
}

function wrapProvider(p, internalName) {
  const call = (name, ...args) => withTimeout(Promise.resolve(p[name](...args)), CALL_TIMEOUT_MS, `${internalName}.${name}()`);
  const mainPage = toArray(p.mainPage)
    .filter((m) => m && m.name)
    .map((m) => ({ name: String(m.name), data: str(m.data) ?? '' }));

  return {
    internalName,
    name: str(p.name) ?? internalName,
    language: str(p.language),
    mainPage,

    async getMainPage(request, page = 1) {
      if (typeof p.getMainPage !== 'function') return { items: [], hasNext: false };
      const res = await call('getMainPage', { ...request }, page);
      if (Array.isArray(res)) return { items: normalizeItems(res), hasNext: false };
      return { items: normalizeItems(res?.items), hasNext: Boolean(res?.hasNext) };
    },

    async search(query) {
      return normalizeItems(await call('search', String(query)));
    },

    async load(id) {
      const res = await call('load', String(id));
      if (!res) throw new Error('Not found');
      const episodes = toArray(res.episodes)
        .filter((e) => e && e.id !== undefined && e.id !== null)
        .map((e, i) => ({
          id: String(e.id),
          title: str(e.title) ?? `Episode ${e.episode ?? i + 1}`,
          season: num(e.season),
          episode: num(e.episode),
          posterUrl: str(e.posterUrl),
          durationMs: num(e.durationMs),
        }));
      return {
        id: String(res.id ?? id),
        title: str(res.title) ?? 'Tanpa judul',
        type: res.type === 'series' || episodes.length > 0 ? 'series' : 'movie',
        year: num(res.year),
        plot: str(res.plot),
        posterUrl: str(res.posterUrl),
        backdropUrl: str(res.backdropUrl),
        durationMs: num(res.durationMs),
        episodes,
      };
    },

    async loadLinks(id) {
      return normalizeLinks(await call('loadLinks', String(id)));
    },
  };
}
