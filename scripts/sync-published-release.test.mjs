import test from 'node:test';
import assert from 'node:assert/strict';
import { parseTag, planCatalog } from './sync-published-release.mjs';

const release = parseTag('tomtranslate-android-v1.0.8.0');
const apk = (versionName, versionCode, abi, extras = {}) => ({
  app: 'TomTranslate', packageId: release.packageId, versionName, versionCode,
  abis: [abi], signerSha256: 'a'.repeat(64), tag: 'tomtranslate-android-v' + versionName,
  file: abi + '.apk', url: 'https://github.com/' + versionName + '/' + abi, sha256: 'b'.repeat(64), ...extras,
});
const previous = [apk('1.0.7.0', 10, 'arm64-v8a'), apk('1.0.7.0', 10, 'x86_64')];
const next = [apk('1.0.8.0', 11, 'arm64-v8a'), apk('1.0.8.0', 11, 'x86_64')];

test('routes only known product tags with four numeric version components', () => {
  assert.equal(parseTag('tomcode-windows-v1.1.2.0').category, 'desktop');
  assert.equal(parseTag('tombridge-extension-v0.1.1.0').category, 'extension');
  assert.deepEqual(parseTag('tomnote-extension-v0.1.3.0'), {
    app: 'TomNote', category: 'extension', suffix: '.zip', version: '0.1.3.0',
    packageId: undefined, tag: 'tomnote-extension-v0.1.3.0',
  });
  for (const tag of ['fake-android-v1.0.0.0', 'tomcode-windows-v1.2.3', 'tomcode-windows-v01.1.2.0']) {
    assert.equal(parseTag(tag), null);
  }
});

test('updates APK variants together and preserves other projects', () => {
  const other = { app: 'TomNote', packageId: 'com.tomforge.tomnote' };
  assert.deepEqual(planCatalog([other, ...previous], release, next), [other, ...next]);
  assert.throws(() => planCatalog(previous, release, next.slice(0, 1)), /architecture/);
  assert.throws(() => planCatalog(previous, release, [{ ...next[0], versionCode: 10 }, next[1]]), /versionCode/);
  assert.throws(() => planCatalog(previous, release, [{ ...next[0], signerSha256: 'c'.repeat(64) }, next[1]]), /signing/);
});

test('development release retains the stable APK variants', () => {
  const development = { ...release, channel: 'development' };
  const offers = next.map(row => ({ ...row, channel: 'development' }));
  assert.deepEqual(planCatalog(previous, development, offers), [...offers, ...previous]);
  assert.equal(planCatalog([...offers, ...previous], development, offers), 'current');
  const promoted = next.map(row => ({ ...row, channel: 'stable' }));
  assert.deepEqual(planCatalog([...offers, ...previous], release, promoted), promoted);
});

test('replay does not rewrite a matching release or downgrade a newer one', () => {
  assert.equal(planCatalog(next, release, next), 'current');
  assert.equal(planCatalog(next, parseTag('tomtranslate-android-v1.0.7.0'), previous), 'stale');
  assert.throws(() => planCatalog(next, release, [{ ...next[0], sha256: 'c'.repeat(64) }, next[1]]), /different/);
});
