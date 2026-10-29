import { JellyfinSource } from './sources/jellyfin.js';
import { R2Source } from './sources/r2.js';

/**
 * Combines all configured media sources behind one id scheme:
 * `jf:<jellyfin item id>` and `r2:<base64url object key>`.
 */
export function createLibrary(config, { extensions } = {}) {
  const sources = {};
  if (config.jellyfin) sources.jf = new JellyfinSource(config.jellyfin);
  if (config.r2) sources.r2 = new R2Source(config.r2);
  // Extensions have no fixed catalogue; they are browsed and searched via /api/browse and /api/search.
  if (extensions) sources.ext = extensions;
  return libraryFromSources(sources);
}

export function libraryFromSources(sources) {
  function pick(mediaId) {
    const sep = String(mediaId).indexOf(':');
    const source = sep > 0 ? sources[mediaId.slice(0, sep)] : undefined;
    if (!source) throw new Error(`Unknown media id: ${mediaId}`);
    return [source, mediaId.slice(sep + 1)];
  }

  return {
    enabled: Object.keys(sources),

    async list() {
      const listable = Object.entries(sources).filter(([, s]) => typeof s.list === 'function');
      const results = await Promise.allSettled(listable.map(([, s]) => s.list()));
      const items = [];
      const errors = [];
      results.forEach((r, i) => {
        if (r.status === 'fulfilled') items.push(...r.value);
        else errors.push({ source: listable[i][0], message: r.reason?.message ?? String(r.reason) });
      });
      return { items, errors };
    },

    describe(mediaId) {
      const [source, id] = pick(mediaId);
      return source.describe(id);
    },

    /** @param {{quality?: string}} [options] */
    resolve(mediaId, options = {}) {
      const [source, id] = pick(mediaId);
      return source.resolve(id, options);
    },

    poster(mediaId) {
      const [source, id] = pick(mediaId);
      if (!source.poster) throw new Error('Source has no poster proxy');
      return source.poster(id);
    },
  };
}
