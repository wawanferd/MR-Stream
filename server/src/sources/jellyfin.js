import { QUALITY_ORDER, QUALITY_PRESETS } from '../quality.js';

const CLIENT_VERSION = '0.1.0';
const DEVICE_ID = 'mr-stream-server';

const SUBTITLE_MIME = {
  srt: 'application/x-subrip',
  subrip: 'application/x-subrip',
  vtt: 'text/vtt',
  webvtt: 'text/vtt',
  ass: 'text/x-ssa',
  ssa: 'text/x-ssa',
};

/**
 * Media from a Jellyfin server (option 2: the mini PC at home).
 *
 * The sync server logs in as a dedicated, restricted Jellyfin user and hands
 * each room member a stream URL carrying that user's token. Jellyfin decides
 * per movie whether the phone can play the file as-is or whether it needs a
 * remux/transcode, based on the device profile below.
 */
export class JellyfinSource {
  constructor(config, fetchImpl = fetch) {
    this.config = config;
    this.fetch = fetchImpl;
    this.session = null;
  }

  #authorization(token) {
    const parts = [
      'Client="MR-Stream"',
      'Device="MR-Stream Server"',
      `DeviceId="${DEVICE_ID}"`,
      `Version="${CLIENT_VERSION}"`,
    ];
    if (token) parts.push(`Token="${token}"`);
    return `MediaBrowser ${parts.join(', ')}`;
  }

  async #login() {
    const res = await this.fetch(`${this.config.url}/Users/AuthenticateByName`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: this.#authorization() },
      body: JSON.stringify({ Username: this.config.username, Pw: this.config.password }),
    });
    if (!res.ok) throw new Error(`Jellyfin login failed (HTTP ${res.status})`);
    const body = await res.json();
    this.session = { token: body.AccessToken, userId: body.User.Id };
    return this.session;
  }

  async #request(path, init = {}, retry = true) {
    const session = this.session ?? (await this.#login());
    const res = await this.fetch(`${this.config.url}${path}`, {
      ...init,
      headers: { ...init.headers, Authorization: this.#authorization(session.token) },
    });
    if (res.status === 401 && retry) {
      this.session = null;
      return this.#request(path, init, false);
    }
    if (!res.ok) throw new Error(`Jellyfin ${init.method ?? 'GET'} ${path.split('?')[0]} failed (HTTP ${res.status})`);
    return res;
  }

  async list() {
    const { userId } = this.session ?? (await this.#login());
    const query = new URLSearchParams({
      userId,
      IncludeItemTypes: 'Movie,Video',
      Recursive: 'true',
      SortBy: 'SortName',
      SortOrder: 'Ascending',
      Fields: 'ProductionYear',
    });
    const body = await (await this.#request(`/Items?${query}`)).json();
    return (body.Items ?? []).map((item) => ({
      id: `jf:${item.Id}`,
      title: item.Name,
      year: item.ProductionYear ?? null,
      durationMs: item.RunTimeTicks ? Math.round(item.RunTimeTicks / 10_000) : null,
      source: 'jellyfin',
      posterUrl: item.ImageTags?.Primary ? `/api/poster/jf/${encodeURIComponent(item.Id)}` : null,
    }));
  }

  /** Bitrate and width limits for a quality level; "original" is only capped by the server config. */
  limits(quality) {
    const preset = QUALITY_PRESETS[quality];
    if (!preset) return { maxBitrate: this.config.maxBitrate, maxWidth: null };
    return { maxBitrate: Math.min(preset.maxBitrate, this.config.maxBitrate), maxWidth: preset.maxWidth };
  }

  deviceProfile(quality = 'original') {
    const { videoCodecs, audioCodecs } = this.config;
    const { maxBitrate, maxWidth } = this.limits(quality);
    const textSubtitles = ['srt', 'subrip', 'vtt', 'ass', 'ssa'];
    return {
      Name: 'MR-Stream Android',
      MaxStreamingBitrate: maxBitrate,
      MaxStaticBitrate: maxBitrate,
      DirectPlayProfiles: [
        {
          Container: 'mp4,m4v,mov,mkv,webm',
          Type: 'Video',
          VideoCodec: videoCodecs.join(','),
          AudioCodec: audioCodecs.join(','),
        },
      ],
      TranscodingProfiles: [
        {
          Container: 'ts',
          Type: 'Video',
          // Keep the original video stream when possible; usually only the audio
          // (AC3/DTS/TrueHD) needs converting, which is cheap for the mini PC.
          VideoCodec: videoCodecs.filter((c) => c === 'h264' || c === 'hevc').join(',') || 'h264',
          AudioCodec: 'aac',
          Protocol: 'hls',
          Context: 'Streaming',
          MaxAudioChannels: '2',
          BreakOnNonKeyFrames: true,
        },
      ],
      ContainerProfiles: [],
      // A wider video than the chosen quality cannot be played as-is, and the
      // transcode is scaled down to this width.
      CodecProfiles: maxWidth
        ? [
            {
              Type: 'Video',
              Conditions: [{ Condition: 'LessThanEqual', Property: 'Width', Value: String(maxWidth), IsRequired: false }],
            },
          ]
        : [],
      SubtitleProfiles: textSubtitles.map((format) => ({ Format: format, Method: 'External' })),
    };
  }

  #absolute(path) {
    return /^https?:\/\//.test(path) ? path : `${this.config.publicUrl}${path}`;
  }

  #withToken(url, token) {
    return /[?&](ApiKey|api_key)=/i.test(url) ? url : `${url}${url.includes('?') ? '&' : '?'}ApiKey=${token}`;
  }

  /** Builds a playback URL for one room member. Every member gets its own play session. */
  async resolve(itemId, { quality = 'original' } = {}) {
    const { userId, token } = this.session ?? (await this.#login());
    const { maxBitrate } = this.limits(quality);
    const res = await this.#request(
      `/Items/${encodeURIComponent(itemId)}/PlaybackInfo?userId=${encodeURIComponent(userId)}`,
      {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          UserId: userId,
          DeviceProfile: this.deviceProfile(quality),
          MaxStreamingBitrate: maxBitrate,
          EnableDirectPlay: true,
          EnableDirectStream: true,
          EnableTranscoding: true,
          AllowVideoStreamCopy: true,
          AllowAudioStreamCopy: true,
          // Never burn image subtitles (PGS) into the video by default; that forces a full video transcode.
          SubtitleStreamIndex: -1,
          AutoOpenLiveStream: false,
        }),
      },
    );
    const info = await res.json();
    const source = info.MediaSources?.[0];
    if (!source) throw new Error('Jellyfin returned no playable media source');

    let url;
    let kind;
    if (source.SupportsDirectPlay) {
      const query = new URLSearchParams({
        static: 'true',
        mediaSourceId: source.Id,
        playSessionId: info.PlaySessionId ?? '',
        ApiKey: token,
      });
      url = `${this.config.publicUrl}/Videos/${encodeURIComponent(itemId)}/stream?${query}`;
      kind = 'progressive';
    } else if (source.TranscodingUrl) {
      url = this.#withToken(this.#absolute(source.TranscodingUrl), token);
      kind = 'hls';
    } else {
      throw new Error('This movie cannot be played on the phone and Jellyfin offered no transcode');
    }

    const subtitles = (source.MediaStreams ?? [])
      .filter((s) => s.Type === 'Subtitle' && s.DeliveryMethod === 'External' && s.DeliveryUrl)
      .map((s) => {
        const subUrl = this.#withToken(this.#absolute(s.DeliveryUrl), token);
        const ext = (subUrl.split('?')[0].split('.').pop() ?? '').toLowerCase();
        return {
          url: subUrl,
          label: s.DisplayTitle ?? s.Title ?? s.Language ?? `Subtitle ${s.Index}`,
          language: s.Language ?? null,
          mimeType: SUBTITLE_MIME[ext] ?? SUBTITLE_MIME[(s.Codec ?? '').toLowerCase()] ?? 'application/x-subrip',
        };
      });

    const playSessionId = info.PlaySessionId;
    return {
      url,
      kind,
      subtitles,
      durationMs: source.RunTimeTicks ? Math.round(source.RunTimeTicks / 10_000) : null,
      quality,
      qualities: QUALITY_ORDER,
      release: () => this.#stopEncoding(playSessionId),
    };
  }

  async describe(itemId) {
    const { userId } = this.session ?? (await this.#login());
    const item = await (
      await this.#request(`/Items/${encodeURIComponent(itemId)}?userId=${encodeURIComponent(userId)}`)
    ).json();
    return { title: item.Name, durationMs: item.RunTimeTicks ? Math.round(item.RunTimeTicks / 10_000) : null };
  }

  async #stopEncoding(playSessionId) {
    if (!playSessionId) return;
    const query = new URLSearchParams({ deviceId: DEVICE_ID, playSessionId });
    try {
      await this.#request(`/Videos/ActiveEncodings?${query}`, { method: 'DELETE' });
    } catch {
      // Nothing was transcoding for this session; Jellyfin also cleans up idle jobs itself.
    }
  }

  async poster(itemId) {
    return this.#request(`/Items/${encodeURIComponent(itemId)}/Images/Primary?maxHeight=450&quality=85`);
  }
}
