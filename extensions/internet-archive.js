// MR-Stream extension: Internet Archive (archive.org)
//
// Public-domain feature films and classic TV from archive.org's curated video
// collections. Uses only archive.org's public JSON APIs:
//   - advancedsearch.php  for the home rows and search
//   - /metadata/<id>      for details, episodes, video files and subtitles
//
// Also a readable example of the extension API; see docs/EXTENSIONS.md.

const BASE = 'https://archive.org';
const COLLECTIONS = ['feature_films', 'Film_Noir', 'SciFi_Horror', 'Comedy_Films', 'silent_films', 'classic_tv', 'animationandcartoons'];
const PLAYABLE = /\.(mp4|m4v)$/i;
const SUBTITLE = /\.(srt|vtt)$/i;

function poster(identifier) {
  return `${BASE}/services/img/${encodeURIComponent(identifier)}`;
}

function downloadUrl(identifier, name) {
  return `${BASE}/download/${encodeURIComponent(identifier)}/${name.split('/').map(encodeURIComponent).join('/')}`;
}

function yearOf(doc) {
  const year = parseInt(doc.year ?? String(doc.date ?? '').slice(0, 4), 10);
  return Number.isFinite(year) ? year : null;
}

function first(value) {
  return Array.isArray(value) ? value[0] : value;
}

async function advancedSearch(query, rows = 30, sort = 'downloads desc') {
  // format: keeps only items that actually have an MP4 to play.
  const q = `(${query}) AND mediatype:movies AND format:(MPEG4 OR "h.264")`;
  const params = new URLSearchParams({ q, rows: String(rows), page: '1', output: 'json' });
  for (const field of ['identifier', 'title', 'year', 'date']) params.append('fl[]', field);
  params.append('sort[]', sort);
  const body = await mrstream.getJson(`${BASE}/advancedsearch.php?${params}`);
  return body.response.docs.map((doc) => ({
    id: doc.identifier,
    title: first(doc.title) ?? doc.identifier,
    year: yearOf(doc),
    posterUrl: poster(doc.identifier),
  }));
}

/**
 * Groups an item's playable files by the original they were made from, so one
 * group = one movie or one episode (with possibly several qualities).
 */
function videoGroups(files) {
  const groups = new Map();
  for (const file of files) {
    if (!PLAYABLE.test(file.name)) continue;
    const key = file.source === 'original' ? file.name : (file.original ?? file.name);
    if (!groups.has(key)) groups.set(key, []);
    groups.get(key).push(file);
  }
  return groups;
}

function episodeInfo(name, index) {
  const base = name.replace(/^.*\//, '').replace(/\.[^.]+$/, '');
  const match = /s(\d{1,2})\s*e(\d{1,3})/i.exec(base);
  const title = base
    .replace(/s\d{1,2}\s*e\d{1,3}/i, '')
    .replace(/[_.]+/g, ' ')
    .replace(/([a-z])([A-Z])/g, '$1 $2')
    .trim();
  return {
    season: match ? Number(match[1]) : null,
    episode: match ? Number(match[2]) : index + 1,
    title: title || `Bagian ${index + 1}`,
  };
}

function heightOf(file) {
  if (file.height) return Number(file.height);
  if (/512kb/i.test(file.name) || /512Kb/.test(file.format ?? '')) return 240;
  return null;
}

async function metadata(identifier) {
  const data = await mrstream.getJson(`${BASE}/metadata/${encodeURIComponent(identifier)}`);
  if (!data || !data.metadata) throw new Error(`Item not found: ${identifier}`);
  return data;
}

mrstream.registerProvider({
  name: 'Internet Archive',
  language: 'en',

  mainPage: [
    { name: 'Film Populer', data: 'collection:feature_films' },
    { name: 'Film Noir', data: 'collection:Film_Noir' },
    { name: 'Sci-Fi & Horor Klasik', data: 'collection:SciFi_Horror' },
    { name: 'Komedi', data: 'collection:Comedy_Films' },
    { name: 'Serial TV Klasik', data: 'collection:classic_tv' },
    { name: 'Kartun', data: 'collection:animationandcartoons' },
  ],

  async getMainPage(request) {
    return { items: await advancedSearch(request.data, 24), hasNext: false };
  },

  async search(query) {
    const words = query.replace(/[^\p{L}\p{N}\s]/gu, ' ').trim();
    if (!words) return [];
    const collections = COLLECTIONS.map((c) => `collection:${c}`).join(' OR ');
    return advancedSearch(`title:(${words}) AND (${collections})`, 40);
  },

  async load(id) {
    const { metadata: m, files } = await metadata(id);
    const groups = [...videoGroups(files).keys()].sort();
    const plot = String(first(m.description) ?? '')
      .replace(/<[^>]+>/g, ' ')
      .replace(/\s+/g, ' ')
      .trim();
    const item = {
      id,
      title: first(m.title) ?? id,
      year: yearOf(m),
      plot: plot || null,
      posterUrl: poster(id),
    };
    if (groups.length <= 1) return { ...item, type: 'movie' };
    // Several separate videos in one item: show them as episodes.
    return {
      ...item,
      type: 'series',
      episodes: groups.map((name, i) => ({ id: `${id}/${name}`, ...episodeInfo(name, i) })),
    };
  },

  async loadLinks(id) {
    const slash = id.indexOf('/');
    const identifier = slash < 0 ? id : id.slice(0, slash);
    const part = slash < 0 ? null : id.slice(slash + 1);
    const { files } = await metadata(identifier);
    const groups = videoGroups(files);
    const group = part ? groups.get(part) : [...groups.values()][0];
    if (!group) return { links: [], subtitles: [] };

    const links = group.map((file) => ({
      url: downloadUrl(identifier, file.name),
      name: file.format ?? 'MP4',
      quality: heightOf(file),
    }));

    // Subtitles that belong to this part (same base name), or to the whole item.
    const base = (part ?? '').replace(/\.[^.]+$/, '');
    const subtitles = files
      .filter((f) => SUBTITLE.test(f.name) && (!part || f.name.startsWith(base)))
      .map((f) => ({
        url: downloadUrl(identifier, f.name),
        label: /\.asr\./i.test(f.name) ? 'English (otomatis)' : f.name.replace(/^.*\//, ''),
        language: 'en',
      }));
    return { links, subtitles };
  },
});
