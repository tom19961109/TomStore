const test = require('node:test');
const assert = require('node:assert/strict');
const { parseCatalog } = require('./catalog.cjs');

test('Android releases retain each version and mark only the highest code as latest', () => {
  const apk = { packageId: 'com.tomforge.tomstore', app: 'TomStore', versionName: '1.0.0.0', versionCode: 1 };
  const newest = { ...apk, versionName: '1.1.0.0', versionCode: 2, channel: 'development', abis: ['arm64-v8a'] };
  const { entries, downloads } = parseCatalog([apk, newest, { ...newest, abis: ['x86_64'] }], []);
  assert.deepEqual(entries.map(item => [item.version, item.latest]), [['1.0.0.0', false], ['1.1.0.0', true]]);
  assert.deepEqual(entries.map(item => [item.channel, item.latestInChannel]), [['stable', true], ['development', true]]);
  assert.equal(downloads.size, 0);
});

test('registered GitHub Windows and extension attachments enter the download map', () => {
  const file = 'TomBridge-0.1.1.0.zip';
  const base = 'https://github.com/tom19961109/TomStore/releases/download/';
  const tag = 'tombridge-extension-v0.1.1.0';
  const extension = { app: 'TomBridge', category: 'extension', platform: 'Chrome / Edge', versionName: '0.1.1.0',
    file, tag, url: base + tag + '/' + file, sha256: 'a'.repeat(64) };
  const desktopFile = 'TomTrade-0.4.1.0-setup-x64.exe';
  const desktopTag = 'tomtrade-windows-v0.4.1.0';
  const desktop = {...extension, app: 'TomTrade', category: 'desktop', platform: 'Windows x64', versionName: '0.4.1.0',
    file: desktopFile, tag: desktopTag, url: base + desktopTag + '/' + desktopFile };
  const { downloads } = parseCatalog([], [extension, desktop, {...extension, url: 'https://example.org/' + file},
    {...desktop, category: 'android'}, {...extension, sha256: 'invalid'}]);
  assert.deepEqual([...downloads.keys()], [extension.url, desktop.url]);
});

test('the dedicated Pages origin serves only version-matched TomStore Windows installers', () => {
  const file = 'TomStore-1.0.0.0-setup-x64.exe';
  const url = 'https://tomstore-downloads.pages.dev/' + file;
  const release = { app: 'TomStore', category: 'desktop', platform: 'Windows x64',
    versionName: '1.0.0.0', tag: 'tomstore-windows-v1.0.0.0', file, url, sha256: 'a'.repeat(64) };
  assert.deepEqual([...parseCatalog([], [release]).downloads.keys()], [url]);
  for (const invalid of [
    { ...release, app: 'TomTrade' },
    { ...release, category: 'extension' },
    { ...release, versionName: '1.0.1.0' },
    { ...release, url: url + '?download' },
    { ...release, url: url.replace('.pages.dev', '.pages.dev.example.org') },
  ]) {
    assert.equal(parseCatalog([], [invalid]).downloads.size, 0);
  }
});

test('latest is calculated separately for each software channel and platform', () => {
  function release(category, platform, version) {
    const tag = 'tomapp-' + category + '-v' + version;
    const file = 'TomApp-' + platform + '-' + version + '.zip';
    return { app: 'TomApp', category, platform, versionName: version, tag, file, sha256: 'a'.repeat(64),
      url: 'https://github.com/tom19961109/TomStore/releases/download/' + tag + '/' + file };
  }
  const { entries, downloads } = parseCatalog([], [
    { ...release('desktop', 'x64', '1.0.10.0'), channel: 'development' },
    release('desktop', 'x64', '1.0.9.0'),
    release('extension', 'x64', '1.0.1.0'),
    release('desktop', 'arm64', '1.0.2.0'),
  ]);
  assert.deepEqual(entries.map(item => item.latest), [true, false, true, true]);
  assert.deepEqual(entries.map(item => item.latestInChannel), [true, true, true, true]);
  assert.equal(downloads.size, 4);
});
