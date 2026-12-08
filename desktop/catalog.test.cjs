const test = require('node:test');
const assert = require('node:assert/strict');
const { parseCatalog } = require('./catalog.cjs');

test('Android releases are listed once and never enter the desktop download map', () => {
  const apk = { packageId: 'com.tomforge.tomstore', app: 'TomStore', versionName: '1.0.0.0', versionCode: 1 };
  const { entries, downloads } = parseCatalog([apk, {...apk, versionName: '1.1.0.0', versionCode: 2}], []);
  assert.equal(entries.length, 1);
  assert.equal(entries[0].version, '1.1.0.0');
  assert.equal(downloads.size, 0);
});

test('only registered GitHub Windows and extension attachments enter the download map', () => {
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
