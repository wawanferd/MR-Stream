import assert from 'node:assert/strict';
import { test } from 'node:test';
import { clientIp, hashPassword } from '../src/auth.js';
import { Room } from '../src/room.js';

function makeRoom() {
  const clock = { t: 1_000_000 };
  const room = new Room({ id: 'ABC123', password: hashPassword('rahasia'), hostToken: 'tok', now: () => clock.t });
  const add = (id, name) => room.addMember({ id, name, isHost: id === '1', send: () => {} });
  return { room, clock, add };
}

test('password check', () => {
  const { room } = makeRoom();
  assert.equal(room.checkPassword('rahasia'), true);
  assert.equal(room.checkPassword('salah'), false);
});

test('position advances only while playing', () => {
  const { room, clock, add } = makeRoom();
  add('1', 'Host');
  room.setMedia({ id: 'jf:1', title: 'Film', durationMs: null });
  room.setBuffering('1', false);

  room.control('play');
  assert.equal(room.state().playing, true);
  clock.t += 85_000;
  assert.equal(room.positionAt(clock.t), 85_000);

  room.control('pause');
  assert.deepEqual(
    { playing: room.state().playing, position: room.state().position },
    { playing: false, position: 85_000 },
  );
  clock.t += 10_000;
  assert.equal(room.positionAt(clock.t), 85_000);
});

test('play waits for buffering members and resumes when everyone is ready', () => {
  const { room, clock, add } = makeRoom();
  add('1', 'Host');
  add('2', 'Pasangan');
  room.setMedia({ id: 'jf:1', title: 'Film', durationMs: null });
  room.setBuffering('1', false);

  room.control('play');
  let state = room.state();
  assert.equal(state.paused, false);
  assert.equal(state.playing, false);
  assert.deepEqual(state.waitingFor, ['Pasangan']);

  clock.t += 2_000;
  room.setBuffering('2', false);
  state = room.state();
  assert.equal(state.playing, true);
  assert.equal(state.position, 0, 'nobody moved while waiting');
  assert.equal(state.updatedAt, clock.t);
  room.dispose();
});

test('a member stuck buffering stops blocking after the stall timeout', () => {
  const { room, clock, add } = makeRoom();
  add('1', 'Host');
  add('2', 'Teman');
  room.setMedia({ id: 'jf:1', title: 'Film', durationMs: null });
  room.setBuffering('1', false);
  room.control('play');
  assert.equal(room.state().playing, false);

  clock.t += 31_000;
  room.update();
  assert.equal(room.state().playing, true);
  assert.equal(room.memberList().find((m) => m.id === '2').stalled, true);
  room.dispose();
});

test('seek keeps play state and clamps to the movie length', () => {
  const { room, clock, add } = makeRoom();
  add('1', 'Host');
  room.setMedia({ id: 'jf:1', title: 'Film', durationMs: 60_000 });
  room.setBuffering('1', false);
  room.control('play');
  clock.t += 1_000;
  room.control('seek', 30_000);
  assert.equal(room.state().position, 30_000);
  assert.equal(room.state().playing, true);
  room.control('seek', 999_999);
  assert.equal(room.state().position, 60_000);
  assert.throws(() => room.control('seek'));
});

test('room pauses when the last member leaves', () => {
  const { room, clock, add } = makeRoom();
  add('1', 'Host');
  room.setMedia({ id: 'jf:1', title: 'Film', durationMs: null });
  room.setBuffering('1', false);
  room.control('play');
  clock.t += 5_000;
  room.removeMember('1');
  assert.equal(room.state().paused, true);
  assert.equal(room.state().position, 5_000);
  assert.equal(room.emptySince, clock.t);
});

test('client address comes from Cloudflare only for tunnel traffic on loopback', () => {
  const req = (remoteAddress, ip) => ({ socket: { remoteAddress }, headers: ip ? { 'cf-connecting-ip': ip } : {} });
  assert.equal(clientIp(req('127.0.0.1', '36.1.2.3'), true), '36.1.2.3');
  assert.equal(clientIp(req('::1', '36.1.2.3'), true), '36.1.2.3');
  assert.equal(clientIp(req('127.0.0.1'), true), '127.0.0.1');
  // Header ignored when not behind the tunnel, or when it does not come from this machine.
  assert.equal(clientIp(req('127.0.0.1', '36.1.2.3'), false), '127.0.0.1');
  assert.equal(clientIp(req('192.168.1.20', '36.1.2.3'), true), '192.168.1.20');
});
