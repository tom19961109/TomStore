const base = 'https://github.com/tom19961109/TomStore/releases/download/';
const tomStoreDownloadOrigin = 'https://tomstore-downloads.pages.dev';
const versionPattern = /^(?:0|[1-9]\d*)(?:\.(?:0|[1-9]\d*)){3}$/;
const digestPattern = /^[0-9a-f]{64}$/i;

function isDownloadUrl(item) {
  if (item.url === base + item.tag + '/' + item.file) return true;
  return item.category === 'desktop' && item.app === 'TomStore'
    && item.tag === 'tomstore-windows-v' + item.versionName
    && item.file === 'TomStore-' + item.versionName + '-setup-x64.exe'
    && item.url === tomStoreDownloadOrigin + '/' + item.file;
}

function parseCatalog(android, software) {
  if (!Array.isArray(android) || !Array.isArray(software)) throw new Error('Invalid catalog');
  const byPackage = new Map();
  for (const item of android) {
    if (typeof item?.packageId !== 'string' || typeof item.app !== 'string'
        || !item.app.trim() || !versionPattern.test(item.versionName ?? '')
        || !Number.isSafeInteger(item.versionCode) || item.versionCode < 1) continue;
    const previous = byPackage.get(item.packageId);
    if (!previous || previous.code < item.versionCode) {
      byPackage.set(item.packageId, {
        id: item.packageId, app: item.app, category: 'android', platform: 'Android',
        version: item.versionName, code: item.versionCode
      });
    }
  }
  const downloads = new Map();
  for (const item of software) {
    if (!item || !['desktop', 'extension'].includes(item.category)
        || typeof item.app !== 'string' || !item.app.trim() || typeof item.platform !== 'string'
        || !versionPattern.test(item.versionName ?? '') || !digestPattern.test(item.sha256 ?? '')
        || !/^[A-Za-z0-9][A-Za-z0-9.-]*$/.test(item.tag ?? '')
        || !/^[A-Za-z0-9][A-Za-z0-9_.-]*\.(exe|msi|zip)$/i.test(item.file ?? '')
        || (item.category === 'extension' && !/\.zip$/i.test(item.file))
        || !isDownloadUrl(item)) continue;
    downloads.set(item.url, {
      id: item.url, app: item.app, category: item.category, platform: item.platform,
      version: item.versionName, file: item.file, url: item.url, sha256: item.sha256.toLowerCase()
    });
  }
  return { entries: [...byPackage.values(), ...downloads.values()], downloads };
}

module.exports = { parseCatalog, tomStoreDownloadOrigin };
