const base = 'https://github.com/tom19961109/TomStore/releases/download/';
const tomStoreDownloadOrigin = 'https://tomstore-downloads.pages.dev';
const versionPattern = /^(?:0|[1-9]\d*)(?:\.(?:0|[1-9]\d*)){3}$/;
const digestPattern = /^[0-9a-f]{64}$/i;

function compareVersions(left, right) {
  const parts = right.split('.');
  for (const [index, part] of left.split('.').entries()) {
    const difference = part.length - parts[index].length;
    if (difference) return difference;
    if (part !== parts[index]) return part < parts[index] ? -1 : 1;
  }
  return 0;
}

function isDownloadUrl(item) {
  if (item.url === base + item.tag + '/' + item.file) return true;
  return item.category === 'desktop' && item.app === 'TomStore'
    && item.tag === 'tomstore-windows-v' + item.versionName
    && item.file === 'TomStore-' + item.versionName + '-setup-x64.exe'
    && item.url === tomStoreDownloadOrigin + '/' + item.file;
}

function parseCatalog(android, software) {
  if (!Array.isArray(android) || !Array.isArray(software)) throw new Error('Invalid catalog');
  const apkVersions = new Map();
  const apkLatest = new Map();
  const apkLatestInChannel = new Map();
  for (const item of android) {
    if (typeof item?.packageId !== 'string' || typeof item.app !== 'string'
        || !item.app.trim() || !versionPattern.test(item.versionName ?? '')
        || !Number.isSafeInteger(item.versionCode) || item.versionCode < 1) continue;
    const channel = item.channel === 'development' ? 'development' : 'stable';
    const channelGroup = JSON.stringify([item.packageId, channel]);
    const id = JSON.stringify([item.packageId, item.versionName, channel]);
    const release = {
      id, app: item.app, category: 'android', platform: 'Android',
      version: item.versionName, code: item.versionCode, channel, packageId: item.packageId
    };
    if ((apkVersions.get(id)?.code ?? 0) < release.code) apkVersions.set(id, release);
    const previous = apkLatest.get(item.packageId);
    if (!previous || previous.code < release.code
        || (previous.code === release.code && channel === 'stable' && previous.channel !== 'stable')) {
      apkLatest.set(item.packageId, release);
    }
    if ((apkLatestInChannel.get(channelGroup)?.code ?? 0) < release.code) apkLatestInChannel.set(channelGroup, release);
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
      channel: item.channel === 'development' ? 'development' : 'stable',
      version: item.versionName, file: item.file, url: item.url, sha256: item.sha256.toLowerCase()
    });
  }
  const softwareGroup = (item, channel) => JSON.stringify([item.category, item.app, item.platform, channel]);
  const softwareLatest = new Map();
  for (const item of downloads.values()) {
    for (const group of [softwareGroup(item), softwareGroup(item, item.channel)]) {
      const previous = softwareLatest.get(group);
      if (!previous || compareVersions(item.version, previous) > 0) softwareLatest.set(group, item.version);
    }
  }
  const entries = [
    ...[...apkVersions.values()].map(item => ({
      ...item,
      latest: item.id === apkLatest.get(item.packageId).id,
      latestInChannel: item.id === apkLatestInChannel.get(JSON.stringify([item.packageId, item.channel])).id,
    })),
    ...[...downloads.values()].map(item => ({
      ...item,
      latest: item.version === softwareLatest.get(softwareGroup(item)),
      latestInChannel: item.version === softwareLatest.get(softwareGroup(item, item.channel)),
    })),
  ];
  return { entries, downloads };
}

module.exports = { compareVersions, parseCatalog, tomStoreDownloadOrigin };
