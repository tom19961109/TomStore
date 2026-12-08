const { app, BrowserWindow, dialog, ipcMain, shell } = require('electron');
const { createHash } = require('node:crypto');
const { createWriteStream, readFileSync } = require('node:fs');
const { copyFile, mkdtemp, rm } = require('node:fs/promises');
const { COPYFILE_EXCL } = require('node:fs').constants;
const { join, basename } = require('node:path');
const { pathToFileURL } = require('node:url');
const { tmpdir } = require('node:os');
const { Readable, Transform } = require('node:stream');
const { pipeline } = require('node:stream/promises');
const { parseCatalog, tomStoreDownloadOrigin } = require('./catalog.cjs');

const registry = 'https://raw.githubusercontent.com/tom19961109/TomStore/main/';
const entry = join(__dirname, 'index.html');
const trustedPage = pathToFileURL(entry).href;
const version = readFileSync(join(__dirname, 'VERSION'), 'utf8').trim();
const maxFileSize = 1024 ** 3;
let downloads = new Map();
let saving = false;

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

ipcMain.handle('catalog:refresh', async event => {
  trusted(event);
  const [android, software] = await Promise.all([fetchCatalog('android.json'), fetchCatalog('software.json')]);
  const catalog = parseCatalog(android, software);
  downloads = catalog.downloads;
  return { version, entries: catalog.entries.map(({ id, app, category, platform, version }) => ({ id, app, category, platform, version })) };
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

app.whenReady().then(() => {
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
});
app.on('window-all-closed', () => app.quit());
