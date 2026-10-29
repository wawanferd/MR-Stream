/**
 * Quality levels a room member can pick for their own phone. "original" plays the
 * file as-is; the others cap resolution and bitrate (Jellyfin transcodes, R2 uses a
 * pre-made variant such as `Movie.720p.mp4`).
 */
export const QUALITY_PRESETS = {
  '1080p': { height: 1080, maxWidth: 1920, maxBitrate: 10_000_000 },
  '720p': { height: 720, maxWidth: 1280, maxBitrate: 4_000_000 },
  '480p': { height: 480, maxWidth: 854, maxBitrate: 1_500_000 },
};

/** Best first. */
export const QUALITY_ORDER = ['original', ...Object.keys(QUALITY_PRESETS)];

export function normalizeQuality(quality) {
  return QUALITY_ORDER.includes(quality) ? quality : 'original';
}
