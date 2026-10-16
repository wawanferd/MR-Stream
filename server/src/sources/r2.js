import { GetObjectCommand, ListObjectsV2Command, S3Client } from '@aws-sdk/client-s3';
import { getSignedUrl } from '@aws-sdk/s3-request-presigner';

const VIDEO_EXTENSIONS = ['mp4', 'm4v', 'mkv', 'mov', 'webm'];
const POSTER_EXTENSIONS = ['jpg', 'jpeg', 'png', 'webp'];
const SUBTITLE_MIME = { srt: 'application/x-subrip', vtt: 'text/vtt', ass: 'text/x-ssa', ssa: 'text/x-ssa' };

export function encodeKey(key) {
  return Buffer.from(key, 'utf8').toString('base64url');
}

export function decodeKey(id) {
  return Buffer.from(id, 'base64url').toString('utf8');
}

function splitExtension(key) {
  const dot = key.lastIndexOf('.');
  if (dot <= key.lastIndexOf('/')) return [key, ''];
  return [key.slice(0, dot), key.slice(dot + 1).toLowerCase()];
}

export function titleFromKey(key) {
  const [base] = splitExtension(key);
  return base
    .slice(base.lastIndexOf('/') + 1)
    .replace(/[._]+/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

/**
 * Finds files that belong to a video: `Movie.srt`, `Movie.id.srt`, `Movie.en.vtt`
 * become subtitles, `Movie.jpg` / `Movie.poster.jpg` becomes the poster.
 */
export function findSidecars(videoKey, allKeys) {
  const [base] = splitExtension(videoKey);
  const subtitles = [];
  let poster = null;
  for (const key of allKeys) {
    if (key === videoKey || !key.startsWith(`${base}.`)) continue;
    // "<base>.srt" -> tag "", ext "srt";  "<base>.id.srt" -> tag "id", ext "srt"
    const rest = key.slice(base.length + 1);
    const dot = rest.lastIndexOf('.');
    const tag = dot < 0 ? '' : rest.slice(0, dot);
    const ext = rest.slice(dot + 1).toLowerCase();
    if (SUBTITLE_MIME[ext]) {
      subtitles.push({ key, label: tag ? tag.toUpperCase() : 'Subtitle', language: tag || null, mimeType: SUBTITLE_MIME[ext] });
    } else if (POSTER_EXTENSIONS.includes(ext) && (tag === '' || tag === 'poster')) {
      poster = key;
    }
  }
  return { subtitles, poster };
}

/**
 * Media from a Cloudflare R2 bucket (option 3), served straight from R2 to the
 * phones with short-lived presigned URLs. R2 does not transcode, so upload
 * files the phones can play (H.264/HEVC + AAC in MP4, see tools/prepare-video.sh).
 */
export class R2Source {
  constructor(config) {
    this.config = config;
    this.client = new S3Client({
      region: 'auto',
      endpoint: config.endpoint,
      credentials: { accessKeyId: config.accessKeyId, secretAccessKey: config.secretAccessKey },
    });
  }

  async #listKeys(prefix = this.config.prefix) {
    const keys = [];
    let token;
    do {
      const page = await this.client.send(
        new ListObjectsV2Command({ Bucket: this.config.bucket, Prefix: prefix || undefined, ContinuationToken: token }),
      );
      for (const obj of page.Contents ?? []) keys.push(obj.Key);
      token = page.IsTruncated ? page.NextContinuationToken : undefined;
    } while (token);
    return keys;
  }

  #presign(key) {
    return getSignedUrl(this.client, new GetObjectCommand({ Bucket: this.config.bucket, Key: key }), {
      expiresIn: this.config.urlTtlSeconds,
    });
  }

  async list() {
    const keys = await this.#listKeys();
    const videos = keys.filter((k) => VIDEO_EXTENSIONS.includes(splitExtension(k)[1])).sort();
    return Promise.all(
      videos.map(async (key) => {
        const { poster } = findSidecars(key, keys);
        return {
          id: `r2:${encodeKey(key)}`,
          title: titleFromKey(key),
          year: null,
          durationMs: null,
          source: 'r2',
          posterUrl: poster ? await this.#presign(poster) : null,
        };
      }),
    );
  }

  async describe(id) {
    return { title: titleFromKey(decodeKey(id)), durationMs: null };
  }

  async resolve(id) {
    const key = decodeKey(id);
    if (!key.startsWith(this.config.prefix) || !VIDEO_EXTENSIONS.includes(splitExtension(key)[1])) {
      throw new Error('Not a video in this library');
    }
    const [base] = splitExtension(key);
    const { subtitles } = findSidecars(key, await this.#listKeys(base));
    return {
      url: await this.#presign(key),
      kind: 'progressive',
      subtitles: await Promise.all(
        subtitles.map(async ({ key: subKey, ...sub }) => ({ ...sub, url: await this.#presign(subKey) })),
      ),
      durationMs: null,
      release: async () => {},
    };
  }
}
