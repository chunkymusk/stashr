'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const { nextStep, hardwareKey } = require('../src/main/video-check');

/** Runs launches until Stashr stops restarting; `works` lists the modes that play on this pretend computer. */
function boot(saved, works, key = () => 'k1') {
  let restarts = 0;
  for (;;) {
    const mode = saved ? saved.mode : 'auto';
    let step = nextStep(saved, key(), mode, null);
    if (step.test) step = nextStep(saved, key(), mode, works.includes(mode));
    if (step.save) saved = step.save;
    if (!step.restart) return { saved, mode, restarts };
    assert.ok(++restarts < 10, 'never restarts forever');
  }
}

test('a healthy computer is tested once and never restarted', () => {
  const r = boot(null, ['auto', 'lowpower', 'software']);
  assert.deepEqual([r.mode, r.restarts], ['auto', 0]);
  assert.deepEqual(nextStep(r.saved, 'k1', 'auto', null), {}, 'the next launch does nothing');
});

test('a broken driver moves to the first setup that works', () => {
  assert.equal(boot(null, ['lowpower', 'software']).mode, 'lowpower');
  assert.equal(boot(null, ['software']).mode, 'software');
  assert.equal(boot(null, []).mode, 'software');
});

test('a new driver gets a fresh chance', () => {
  const old = boot(null, ['software']).saved;
  const r = boot(old, ['auto', 'software'], () => 'k2');
  assert.equal(r.mode, 'auto');
  assert.ok(r.saved.done);
});

test('a driver that reports something different every time cannot cause endless restarts', () => {
  let n = 0;
  const r = boot(null, [], () => `k${n++}`);
  assert.equal(r.mode, 'software');
  assert.ok(r.restarts <= 6);
  assert.equal(boot(r.saved, [], () => `k${n++}`).restarts, 0, 'and the next launch is quiet');
});

test('the key follows cards, drivers and versions', () => {
  const gpu = (v) => ({ gpuDevice: [{ vendorId: 1, deviceId: 2, driverVersion: v }] });
  assert.notEqual(hardwareKey(gpu('1'), ['a']), hardwareKey(gpu('2'), ['a']));
  assert.notEqual(hardwareKey(gpu('1'), ['a']), hardwareKey(gpu('1'), ['b']));
  assert.equal(hardwareKey(null, ['a']), 'a');
});
