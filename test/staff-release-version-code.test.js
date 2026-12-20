import test from 'node:test';
import assert from 'node:assert/strict';
import { assertVersionCodeAdvance } from '../scripts/staff-release-version-code.mjs';

test('next release code increases beyond the current release', () => {
  assert.equal(assertVersionCodeAdvance(7, 8), true);
});

test('rollback artifact cannot reuse or lower the published version code', () => {
  assert.throws(() => assertVersionCodeAdvance(8, 8), /must advance/u);
  assert.throws(() => assertVersionCodeAdvance(8, 3), /must advance/u);
});

test('Core resume accepts only the same version, code and APK checksum', () => {
  assert.equal(assertVersionCodeAdvance(2, 2, {
    previousVersion: '1.1.0', nextVersion: '1.1.0', previousSha256: 'a'.repeat(64), nextSha256: 'a'.repeat(64),
  }), true);
  assert.throws(() => assertVersionCodeAdvance(2, 2, {
    previousVersion: '1.1.0', nextVersion: '1.1.0', previousSha256: 'a'.repeat(64), nextSha256: 'b'.repeat(64),
  }));
  assert.throws(() => assertVersionCodeAdvance(2, 3, {
    previousVersion: '1.1.0', nextVersion: '1.1.0', previousSha256: 'a'.repeat(64), nextSha256: 'b'.repeat(64),
  }));
  assert.throws(() => assertVersionCodeAdvance(2, 2, {
    previousVersion: '1.1.0', nextVersion: '1.2.0', previousSha256: 'a'.repeat(64), nextSha256: 'a'.repeat(64),
  }));
});
