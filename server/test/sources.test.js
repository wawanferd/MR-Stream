import assert from 'node:assert/strict';
import { test } from 'node:test';
import { JellyfinSource } from '../src/sources/jellyfin.js';
import { decodeKey, encodeKey, findSidecars, isVariant, pickVariant, titleFromKey } from '../src/sources/r2.js';

function fakeJellyfin(playbackInfo) {
  const calls = [];
  const fetchImpl = async (url, init = {}) => {
    calls.push({ url, init });
    const json = (body) => ({ ok: true, status: 200, json: async () => body });
    if (url.endsWith('/Users/AuthenticateByName')) return json({ AccessToken: 'TOKEN', User: { Id: 'user1' } });
    if (url.includes('/PlaybackInfo')) return json(playbackInfo);
    return { ok: true, status: 204, json: async () => ({}) };
  };
  const source = new JellyfinSource(
    {
      url: 'http://jellyfin:8096',
      publicUrl: 'http://minipc:8096',
      username: 'nobar',
      password: 'x',
      maxBitrate: 120_000_000,
      videoCodecs: ['h264', 'hevc', 'vp9'],
      audioCodecs: ['aac', 'mp3'],
    },
    fetchImpl,
  );
  return { source, calls };
}

test('jellyfin direct play gives a static stream URL with external subtitles', async () => {
  const { source, calls } = fakeJellyfin({
    PlaySessionId: 'ps1',
    MediaSources: [
      {
        Id: 'ms1',
        SupportsDirectPlay: true,
        RunTimeTicks: 72_000_000_000,
        MediaStreams: [
          { Type: 'Video', Index: 0 },
          {
            Type: 'Subtitle',
            Index: 2,
            Language: 'ind',
            DisplayTitle: 'Indonesian - SUBRIP',
            DeliveryMethod: 'External',
            DeliveryUrl: '/Videos/abc/ms1/Subtitles/2/0/Stream.srt?ApiKey=TOKEN',
          },
          { Type: 'Subtitle', Index: 3, DeliveryMethod: 'Encode' },
        ],
      },
    ],
  });
  const media = await source.resolve('abc');
  assert.equal(media.kind, 'progressive');
  assert.equal(
    media.url,
    'http://minipc:8096/Videos/abc/stream?static=true&mediaSourceId=ms1&playSessionId=ps1&ApiKey=TOKEN',
  );
  assert.equal(media.durationMs, 7_200_000);
  assert.deepEqual(media.subtitles, [
    {
      url: 'http://minipc:8096/Videos/abc/ms1/Subtitles/2/0/Stream.srt?ApiKey=TOKEN',
      label: 'Indonesian - SUBRIP',
      language: 'ind',
      mimeType: 'application/x-subrip',
    },
  ]);

  const body = JSON.parse(calls.find((c) => c.url.includes('/PlaybackInfo')).init.body);
  assert.equal(body.DeviceProfile.DirectPlayProfiles[0].AudioCodec, 'aac,mp3');
  assert.equal(body.SubtitleStreamIndex, -1);
  assert.match(calls[1].init.headers.Authorization, /Token="TOKEN"/);

  await media.release();
  assert.match(calls.at(-1).url, /ActiveEncodings\?deviceId=mr-stream-server&playSessionId=ps1/);
});

test('jellyfin falls back to the HLS transcoding URL', async () => {
  const { source } = fakeJellyfin({
    PlaySessionId: 'ps2',
    MediaSources: [
      {
        Id: 'ms1',
        SupportsDirectPlay: false,
        TranscodingUrl: '/videos/abc/master.m3u8?DeviceId=mr-stream-server&AudioCodec=aac',
        MediaStreams: [],
      },
    ],
  });
  const media = await source.resolve('abc');
  assert.equal(media.kind, 'hls');
  assert.equal(media.url, 'http://minipc:8096/videos/abc/master.m3u8?DeviceId=mr-stream-server&AudioCodec=aac&ApiKey=TOKEN');
});

test('r2 helpers', () => {
  const key = 'film/Dune.Part.Two.2024.mp4';
  assert.equal(decodeKey(encodeKey(key)), key);
  assert.equal(titleFromKey(key), 'Dune Part Two 2024');

  const sidecars = findSidecars(key, [
    key,
    'film/Dune.Part.Two.2024.srt',
    'film/Dune.Part.Two.2024.id.srt',
    'film/Dune.Part.Two.2024.en.vtt',
    'film/Dune.Part.Two.2024.jpg',
    'film/Dune.Part.Two.2024.Extras.mp4',
    'film/Other.srt',
  ]);
  assert.equal(sidecars.poster, 'film/Dune.Part.Two.2024.jpg');
  assert.deepEqual(
    sidecars.subtitles.map((s) => [s.language, s.mimeType]),
    [
      [null, 'application/x-subrip'],
      ['id', 'application/x-subrip'],
      ['en', 'text/vtt'],
    ],
  );
});

test('jellyfin quality caps bitrate and width', async () => {
  const { source, calls } = fakeJellyfin({
    PlaySessionId: 'ps3',
    MediaSources: [{ Id: 'ms1', SupportsDirectPlay: false, TranscodingUrl: '/videos/abc/master.m3u8?x=1', MediaStreams: [] }],
  });
  const media = await source.resolve('abc', { quality: '720p' });
  assert.equal(media.quality, '720p');
  assert.deepEqual(media.qualities, ['original', '1080p', '720p', '480p']);
  const body = JSON.parse(calls.find((c) => c.url.includes('/PlaybackInfo')).init.body);
  assert.equal(body.MaxStreamingBitrate, 4_000_000);
  assert.equal(body.DeviceProfile.MaxStaticBitrate, 4_000_000);
  assert.equal(body.DeviceProfile.CodecProfiles[0].Conditions[0].Value, '1280');

  const original = source.deviceProfile('original');
  assert.equal(original.MaxStreamingBitrate, 120_000_000);
  assert.deepEqual(original.CodecProfiles, []);
});

test('r2 quality variants', () => {
  const key = 'film/Dune.mp4';
  const keys = [key, 'film/Dune.720p.mp4', 'film/Dune.480p.mp4', 'film/Dune.id.srt'];
  assert.equal(isVariant('film/Dune.720p.mp4'), true);
  assert.equal(isVariant(key), false);
  const { variants, subtitles } = findSidecars(key, keys);
  assert.deepEqual(variants, { '720p': 'film/Dune.720p.mp4', '480p': 'film/Dune.480p.mp4' });
  assert.equal(subtitles.length, 1);
  assert.deepEqual(pickVariant(key, variants, '720p'), { key: 'film/Dune.720p.mp4', quality: '720p' });
  // No 1080p copy uploaded: fall back to the best lower one.
  assert.deepEqual(pickVariant(key, variants, '1080p'), { key: 'film/Dune.720p.mp4', quality: '720p' });
  assert.deepEqual(pickVariant(key, variants, 'original'), { key, quality: 'original' });
  assert.deepEqual(pickVariant(key, {}, '480p'), { key, quality: 'original' });
});
