import { verifyPassword } from './auth.js';

/**
 * Authoritative playback state of one watch-party room.
 *
 * Playback is described by a base position (ms into the movie) captured at a
 * server timestamp. While playing, everyone derives the current position as
 * `position + (serverNow - updatedAt)`, so the server only has to broadcast
 * when something changes (play, pause, seek, someone buffering).
 *
 * `paused` is what the members asked for; `playing` is what actually happens.
 * They differ while the room waits for a member that is still buffering.
 */
export class Room {
  constructor({ id, password, hostToken, solo = false, now = Date.now, stallTimeoutMs = 30_000 }) {
    this.id = id;
    /** Solo room ("nonton sendiri"): only its host can (re)join. */
    this.solo = solo;
    this.password = password;
    this.hostToken = hostToken;
    this.now = now;
    this.stallTimeoutMs = stallTimeoutMs;

    /** @type {Map<string, {id: string, name: string, isHost: boolean, buffering: boolean, bufferingSince: number, send: (msg: object) => void}>} */
    this.members = new Map();
    /** @type {{id: string, title: string, durationMs: number | null} | null} */
    this.media = null;
    this.mediaVersion = 0;
    /** The host's subtitle; while `forced`, every member switches to it. `choice` is null until the host reports one for this movie. */
    this.subtitle = { forced: false, choice: null };

    this.paused = true;
    this.playing = false;
    this.basePosition = 0;
    this.baseTime = now();
    this.emptySince = this.baseTime;
    this.stallTimer = null;
  }

  checkPassword(password) {
    return verifyPassword(password, this.password);
  }

  positionAt(at) {
    return this.playing ? this.basePosition + (at - this.baseTime) : this.basePosition;
  }

  /** Members the room is currently waiting for (buffering, but not stalled for too long). */
  waitingFor(at = this.now()) {
    return [...this.members.values()].filter(
      (m) => m.buffering && at - m.bufferingSince < this.stallTimeoutMs,
    );
  }

  /**
   * Applies a change while keeping the playback position continuous.
   * `change` may return a number to jump to that position instead.
   */
  update(change = () => {}) {
    const at = this.now();
    let position = this.positionAt(at);
    const jump = change();
    if (typeof jump === 'number' && Number.isFinite(jump)) position = jump;
    if (this.media?.durationMs) position = Math.min(position, this.media.durationMs);
    this.basePosition = Math.max(0, Math.round(position));
    this.baseTime = at;
    this.playing = !this.paused && this.media !== null && this.waitingFor(at).length === 0;
    this.#scheduleStallCheck(at);
  }

  addMember(member) {
    this.update(() => {
      this.members.set(member.id, {
        ...member,
        // A member joining a room with a movie has to load it first.
        buffering: this.media !== null,
        bufferingSince: this.now(),
      });
      this.emptySince = null;
    });
  }

  removeMember(id) {
    this.update(() => {
      this.members.delete(id);
      if (this.members.size === 0) {
        this.emptySince = this.now();
        // Nobody is watching: freeze playback so it resumes where everyone left.
        this.paused = true;
      }
    });
  }

  /** `position` keeps the room's place when the host only switches to another source of the same movie. */
  setMedia(media, position = 0) {
    this.mediaVersion += 1;
    this.update(() => {
      this.media = media;
      this.subtitle = { ...this.subtitle, choice: null };
      this.paused = true;
      for (const m of this.members.values()) {
        m.buffering = true;
        m.bufferingSince = this.now();
      }
      return Number.isFinite(position) && position > 0 ? position : 0;
    });
  }

  control(action, position) {
    const jump = typeof position === 'number' && Number.isFinite(position) ? position : undefined;
    this.update(() => {
      if (action === 'play') this.paused = false;
      else if (action === 'pause') this.paused = true;
      else if (action === 'seek' && jump === undefined) throw new Error('seek requires a position');
      return jump;
    });
  }

  setBuffering(memberId, buffering) {
    const member = this.members.get(memberId);
    if (!member || member.buffering === buffering) return false;
    this.update(() => {
      member.buffering = buffering;
      member.bufferingSince = this.now();
    });
    return true;
  }

  state() {
    return {
      playing: this.playing,
      paused: this.paused,
      position: this.basePosition,
      updatedAt: this.baseTime,
      waitingFor: this.waitingFor(this.baseTime).map((m) => m.name),
    };
  }

  memberList() {
    const at = this.now();
    return [...this.members.values()].map((m) => ({
      id: m.id,
      name: m.name,
      isHost: m.isHost,
      buffering: m.buffering,
      stalled: m.buffering && at - m.bufferingSince >= this.stallTimeoutMs,
    }));
  }

  broadcast(message) {
    for (const m of this.members.values()) m.send(message);
  }

  broadcastState() {
    this.broadcast({ type: 'state', state: this.state() });
  }

  broadcastMembers() {
    this.broadcast({ type: 'members', members: this.memberList() });
  }

  dispose() {
    clearTimeout(this.stallTimer);
  }

  /** Re-evaluates the room when the next buffering member times out, so one stuck phone cannot block everyone. */
  #scheduleStallCheck(at) {
    clearTimeout(this.stallTimer);
    this.stallTimer = null;
    const deadlines = this.waitingFor(at).map((m) => m.bufferingSince + this.stallTimeoutMs);
    if (deadlines.length === 0) return;
    const delay = Math.max(0, Math.min(...deadlines) - at) + 10;
    this.stallTimer = setTimeout(() => {
      this.update();
      this.broadcastState();
      this.broadcastMembers();
    }, delay);
    this.stallTimer.unref?.();
  }
}
