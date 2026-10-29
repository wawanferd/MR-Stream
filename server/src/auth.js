import { createHash, randomBytes, randomInt, scryptSync, timingSafeEqual } from 'node:crypto';

export function hashPassword(password) {
  const salt = randomBytes(16);
  return { salt, hash: scryptSync(String(password), salt, 32) };
}

export function verifyPassword(password, { salt, hash }) {
  return timingSafeEqual(scryptSync(String(password), salt, 32), hash);
}

/** Constant-time string comparison that does not leak length. */
export function safeEqual(a, b) {
  const digest = (s) => createHash('sha256').update(String(s)).digest();
  return timingSafeEqual(digest(a), digest(b));
}

export function randomToken() {
  return randomBytes(18).toString('base64url');
}

const ROOM_ALPHABET = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';

export function randomRoomId(length = 6) {
  let id = '';
  for (let i = 0; i < length; i++) id += ROOM_ALPHABET[randomInt(ROOM_ALPHABET.length)];
  return id;
}

/** Counts failed attempts per key and blocks the key once it hits the limit. */
export class FailureLimiter {
  constructor({ maxFailures = 8, windowMs = 10 * 60_000, now = Date.now } = {}) {
    this.maxFailures = maxFailures;
    this.windowMs = windowMs;
    this.now = now;
    this.entries = new Map();
  }

  #entry(key) {
    const entry = this.entries.get(key);
    if (entry && this.now() - entry.since > this.windowMs) {
      this.entries.delete(key);
      return null;
    }
    return entry ?? null;
  }

  isBlocked(key) {
    return (this.#entry(key)?.count ?? 0) >= this.maxFailures;
  }

  fail(key) {
    const entry = this.#entry(key) ?? { count: 0, since: this.now() };
    entry.count += 1;
    this.entries.set(key, entry);
  }
}
