const { app, BrowserWindow, dialog, ipcMain, shell } = require('electron');
const { createHash } = require('node:crypto');
const { createWriteStream, readFileSync } = require('node:fs');
const { copyFile, mkdtemp, readFile, rename, rm, writeFile } = require('node:fs/promises');
const { COPYFILE_EXCL } = require('node:fs').constants;
const { join, basename } = require('node:path');
const { pathToFileURL } = require('node:url');
const { tmpdir } = require('node:os');
const { Readable, Transform } = require('node:stream');
const { pipeline } = require('node:stream/promises');
const { compareVersions, parseCatalog, tomStoreDownloadOrigin } = require('./catalog.cjs');

const registry = 'https://raw.githubusercontent.com/tom19961109/TomStore/main/';
const entry = join(__dirname, 'index.html');
const trustedPage = pathToFileURL(entry).href;
const version = readFileSync(join(__dirname, 'VERSION'), 'utf8').trim();
const maxFileSize = 1024 ** 3;
let downloads = new Map();
let saving = false;
let catalogState;
let refreshing;

function trusted(event) {
  if (event.senderFrame?.url !== trustedPage) throw new Error('Invalid sender');
}

async function fetchCatalog(file) {
  const response = await fetch(registry + file, { redirect: 'error', signal: AbortSignal.timeout(15000) });
  if (!response.ok) throw new Error('Catalog unavailable');
  const bytes = await response.arrayBuffer();
  if (bytes.byteLength > 1024 * 1024) throw new Error('Catalog too large');
  return JSON.parse(new TextDecoder().decode(bytes));
}

function catalogCachePath() {
  return join(app.getPath('userData'), 'catalog-cache.json');
}

function loadCatalogState() {
  catalogState ??= readFile(catalogCachePath(), 'utf8')
    .then(JSON.parse)
    .then(state => state && typeof state === 'object' ? state : {})
    .catch(() => ({}));
  return catalogState;
}

async function saveCatalogState(state) {
  const path = catalogCachePath();
  const temporary = path + '.tmp';
  try {
    await writeFile(temporary, JSON.stringify(state));
    await rename(temporary, path);
  } catch (error) {
    console.warn('Unable to save the catalog cache', error);
  }
}

function presentCatalog(catalog) {
  downloads = catalog.downloads;
  const newest = catalog.entries.filter(item => item.latest && item.category === 'desktop' && item.app === 'TomStore')
    .sort((a, b) => compareVersions(b.version, a.version))[0]?.version;
  return {
    version,
    update: newest && compareVersions(newest, version) > 0 ? newest : null,
    hasTomStore: Boolean(newest),
    entries: catalog.entries.map(({ id, app, category, platform, version, channel, latest, latestInChannel }) =>
      ({ id, app, category, platform, version, channel, latest, latestInChannel })),
  };
}

async function refreshCatalog(automatic) {
  const state = await loadCatalogState();
  if (automatic) {
    const now = new Date();
    const today = [now.getFullYear(), now.getMonth() + 1, now.getDate()].join('-');
    if (state.autoRefreshDay === today) return null;
    state.autoRefreshDay = today;
    await saveCatalogState(state);
  }
  const [android, software] = await Promise.all([fetchCatalog('android.json'), fetchCatalog('software.json')]);
  const catalog = parseCatalog(android, software);
  state.android = android;
  state.software = software;
  await saveCatalogState(state);
  return presentCatalog(catalog);
}

async function releaseResponse(url) {
  const signal = AbortSignal.timeout(5 * 60 * 1000);
  for (let i = 0; i < 5; i++) {
    const response = await fetch(url, { redirect: 'manual', signal });
    if (response.status === 200) {
      if (!response.body || Number(response.headers.get('content-length')) > maxFileSize) throw new Error('File unavailable');
      return response;
    }
    const location = response.headers.get('location');
    await response.body?.cancel();
    if (new URL(url).origin === tomStoreDownloadOrigin ||
        ![301, 302, 303, 307, 308].includes(response.status) || !location) {
      throw new Error('File unavailable');
    }
    const target = new URL(location, url);
    if (target.origin !== 'https://release-assets.githubusercontent.com' || target.username || target.password) {
      throw new Error('Unexpected release host');
    }
    url = target.href;
  }
  throw new Error('Too many redirects');
}

ipcMain.handle('catalog:load', async event => {
  trusted(event);
  const state = await loadCatalogState();
  if (Array.isArray(state.android) && Array.isArray(state.software)) {
    return presentCatalog(parseCatalog(state.android, state.software));
  }
  return { version, entries: [], hasTomStore: false };
});

ipcMain.handle('catalog:refresh', (event, automatic) => {
  trusted(event);
  refreshing ??= refreshCatalog(automatic === true).finally(() => { refreshing = null; });
  return refreshing;
});

ipcMain.handle('catalog:download', async (event, id) => {
  trusted(event);
  const file = typeof id === 'string' ? downloads.get(id) : undefined;
  if (!file || saving) throw new Error('Download unavailable');
  saving = true;
  let temp;
  try {
    const result = await dialog.showSaveDialog(BrowserWindow.fromWebContents(event.sender), {
      title: '儲存 ' + file.app,
      defaultPath: join(app.getPath('downloads'), file.file),
    });
    if (result.canceled || !result.filePath) return null;
    if (basename(result.filePath).split('.').at(-1).toLowerCase() !== file.file.split('.').at(-1).toLowerCase()) {
      throw new Error('Unexpected file extension');
    }
    temp = await mkdtemp(join(tmpdir(), 'tomstore-'));
    const tempFile = join(temp, file.file);
    const hash = createHash('sha256');
    let bytes = 0;
    const monitor = new Transform({
      transform(chunk, encoding, callback) {
        bytes += chunk.length;
        if (bytes > maxFileSize) return callback(new Error('File too large'));
        hash.update(chunk);
        callback(null, chunk);
      },
    });
    const response = await releaseResponse(file.url);
    await pipeline(Readable.fromWeb(response.body), monitor, createWriteStream(tempFile, { flags: 'wx' }));
    if (hash.digest('hex') !== file.sha256) throw new Error('Invalid SHA-256');
    await copyFile(tempFile, result.filePath, COPYFILE_EXCL);
    shell.showItemInFolder(result.filePath);
    return basename(result.filePath);
  } finally {
    saving = false;
    if (temp) await rm(temp, { recursive: true, force: true }).catch(() => {});
  }
});

if (!app.requestSingleInstanceLock()) app.quit();
else app.whenReady().then(() => {
  const window = new BrowserWindow({
    title: 'TomStore',
    width: 940,
    height: 760,
    minWidth: 540,
    minHeight: 480,
    backgroundColor: '#f6f5ee',
    webPreferences: {
      preload: join(__dirname, 'preload.cjs'),
      sandbox: true,
      contextIsolation: true,
      nodeIntegration: false,
    },
  });
  window.removeMenu();
  window.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  window.webContents.on('will-navigate', event => event.preventDefault());
  window.loadFile(entry);
  app.on('second-instance', () => {
    if (window.isMinimized()) window.restore();
    window.focus();
    window.webContents.send('catalog:opened');
  });
});
app.on('window-all-closed', () => app.quit());
