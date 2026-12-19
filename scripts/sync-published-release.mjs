import { createHash } from 'node:crypto';
import { createWriteStream } from 'node:fs';
import { mkdtemp, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { Readable, Transform } from 'node:stream';
import { pipeline } from 'node:stream/promises';
import { execFileSync } from 'node:child_process';

const repo = 'tom19961109/TomStore';
const api = 'https://api.github.com/repos/' + repo;
const releaseBase = 'https://github.com/' + repo + '/releases/download/';
const website = 'https://tomforge.com/api/internal/tomstore-release';
const projects = {
  'tomcode-windows': ['TomCode', '.exe'],
  'tomstore-windows': ['TomStore', '.exe'],
  'tomtrade-windows': ['TomTrade', '.exe'],
  'tomrpa-windows': ['TomRPA', '.zip'],
  'tombridge-extension': ['TomBridge', '.zip'],
  'tomnote-extension': ['TomNote', '.zip'],
  'tomstore-android': ['TomStore', '.apk', 'com.tomforge.tomstore'],
  'tomlift-android': ['TomLift', '.apk', 'com.tomforge.lift'],
  'tomremote-android': ['TomRemote', '.apk', 'com.tomforge.tomremote'],
  'tomlink-android': ['TomLink', '.apk', 'com.tomforge.tomlink'],
  'tomlingo-android': ['TomLingo', '.apk', 'com.tomforge.tomlingo'],
  'tomnote-android': ['TomNote', '.apk', 'com.tomforge.tomnote'],
  'tomtranslate-android': ['TomTranslate', '.apk', 'com.tomforge.tomtranslate'],
};
const filenamePattern = /^[A-Za-z0-9][A-Za-z0-9._-]{0,159}$/;
const digestPattern = /^sha256:[a-f0-9]{64}$/;
const maxBytes = 1024 ** 3;

export function parseTag(tag) {
  const match = /^([a-z]+)-(android|windows|extension)-v((?:0|[1-9][0-9]{0,8})(?:\.(?:0|[1-9][0-9]{0,8})){3})$/.exec(tag);
  if (!match) return null;
  const project = projects[match[1] + '-' + match[2]];
  if (!project) return null;
  const [, , platform, version] = match;
  const [app, suffix, packageId] = project;
  return { tag, app, version, suffix, packageId, category: packageId ? 'android' : platform === 'windows' ? 'desktop' : 'extension' };
}

function compare(a, b) {
  const left = a.split('.').map(Number);
  const right = b.split('.').map(Number);
  return left.reduce((order, part, index) => order || (part - right[index]), 0);
}

const abiKey = (row) => [...(row.abis ?? [])].sort().join(',');

function currentEntries(rows, release) {
  return rows.filter(row => release.packageId ? row.packageId === release.packageId :
    row.app === release.app && row.category === release.category);
}

const channel = row => row.channel === 'development' ? 'development' : 'stable';

export function planCatalog(rows, release, verified) {
  const product = currentEntries(rows, release);
  if (!product.length) throw new Error('This product has no approved TomStore catalog entry.');
  const old = product.filter(row => channel(row) === channel(release));
  if (old.some(row => compare(row.versionName, release.version) > 0)) return 'stale';
  const current = product.filter(row => row.versionName === release.version);
  if (current.length) {
    const matches = current.length === verified.length && current.every(row =>
      verified.some(item => item.tag === row.tag && item.file === row.file && item.url === row.url && item.sha256 === row.sha256));
    if (!matches) throw new Error('The same version already has different catalog assets.');
    if (current.every(row => channel(row) === channel(release))) return 'current';
  }
  if (release.packageId) {
    const newest = product.reduce((a, b) => compare(a.versionName, b.versionName) > 0 ? a : b);
    const reference = old.length ? old : product.filter(row => row.versionName === newest.versionName);
    const groups = new Map(verified.map(item => [abiKey(item), item]));
    if (groups.size !== reference.length || groups.size !== verified.length || reference.some(row => {
      const next = groups.get(abiKey(row));
      return !next || next.signerSha256 !== row.signerSha256 ||
        Math.sign(next.versionCode - row.versionCode) !== Math.sign(compare(release.version, row.versionName));
    })) throw new Error('Android signing, architecture coverage, or versionCode differs from the approved channel.');
  }
  const replaced = new Set([...old, ...current]);
  const first = rows.indexOf(product[0]);
  return [...rows.slice(0, first), ...verified, ...rows.slice(first).filter(row => !replaced.has(row))];
}

const token = () => process.env.GH_TOKEN || '';
async function github(path, method = 'GET', body) {
  const response = await fetch(api + path, {
    method,
    headers: {
      Accept: 'application/vnd.github+json',
      ...(token() ? { Authorization: 'Bearer ' + token() } : {}),
      ...(body ? { 'Content-Type': 'application/json' } : {}),
    },
    ...(body ? { body: JSON.stringify(body) } : {}),
    signal: AbortSignal.timeout(30000),
  });
  if (!response.ok) {
    const error = new Error('GitHub ' + method + ' ' + path + ' returned ' + response.status);
    error.status = response.status;
    throw error;
  }
  return response.json();
}

function releaseAssets(data, release) {
  if (data.draft || !data.published_at || data.tag_name !== release.tag) throw new Error('The release is not published.');
  const assets = data.assets.filter(asset => asset.name.toLowerCase().endsWith(release.suffix));
  if (!assets.length || assets.length > (release.packageId ? 8 : 1)) throw new Error('Unexpected number of installer assets.');
  return assets.map(asset => {
    const url = releaseBase + release.tag + '/' + asset.name;
    if (!filenamePattern.test(asset.name) || asset.browser_download_url !== url || asset.state !== 'uploaded' ||
        !digestPattern.test(asset.digest) || !Number.isSafeInteger(asset.size) || asset.size < 1 || asset.size > maxBytes) {
      throw new Error('Release asset lacks a valid GitHub digest or immutable download URL.');
    }
    return { asset, file: asset.name, url, sha256: asset.digest.slice(7), tag: release.tag, versionName: release.version, app: release.app };
  });
}

async function download(item, destination) {
  let url = item.url;
  const signal = AbortSignal.timeout(12 * 60 * 1000);
  for (let redirect = 0; redirect < 4; redirect++) {
    const response = await fetch(url, { redirect: 'manual', signal });
    if (response.status === 200 && response.body) {
      let size = 0;
      const hash = createHash('sha256');
      const check = new Transform({ transform(chunk, _encoding, callback) {
        size += chunk.length;
        if (size > item.asset.size) return callback(new Error('Release asset exceeds its published size.'));
        hash.update(chunk);
        callback(null, chunk);
      } });
      await pipeline(Readable.fromWeb(response.body), check, createWriteStream(destination, { flags: 'wx' }), { signal });
      if (size !== item.asset.size || hash.digest('hex') !== item.sha256) throw new Error('Public asset SHA-256 or size differs.');
      return;
    }
    await response.body?.cancel();
    const location = response.headers.get('location');
    if (![301, 302, 303, 307, 308].includes(response.status) || !location) throw new Error('Public asset HTTP ' + response.status);
    const next = new URL(location, url);
    if (next.origin !== 'https://release-assets.githubusercontent.com' || next.username || next.password) throw new Error('Unexpected download host.');
    url = next.href;
  }
  throw new Error('Too many download redirects.');
}

function executable(name, ...args) {
  return execFileSync(name, args, { encoding: 'utf8', timeout: 90000, stdio: ['ignore', 'pipe', 'pipe'] });
}

function androidInfo(path, release) {
  const tools = join(process.env.ANDROID_HOME || process.env.ANDROID_SDK_ROOT || '', 'build-tools', '36.0.0');
  const windows = process.platform === 'win32';
  const manifest = executable(join(tools, windows ? 'aapt.exe' : 'aapt'), 'dump', 'badging', path);
  const [, packageId, versionCodeText, version] =
    /^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'/m.exec(manifest) ?? [];
  const versionCode = Number(versionCodeText);
  if (packageId !== release.packageId || version !== release.version || !Number.isSafeInteger(versionCode) || versionCode < 1) {
    throw new Error('APK package ID, versionName, or versionCode differs.');
  }
  const signerCommand = join(tools, windows ? 'apksigner.bat' : 'apksigner');
  const signing = windows ? executable(process.env.ComSpec || 'cmd.exe', '/d', '/c', signerCommand, 'verify', '--print-certs', path) :
    executable(signerCommand, 'verify', '--print-certs', path);
  const signers = [...signing.matchAll(/^Signer #\d+ certificate SHA-256 digest: ([a-f0-9]{64})\s*$/gmi)];
  if (signers.length !== 1) throw new Error('Expected exactly one verified Android signer.');
  const native = /^native-code:(.*)$/m.exec(manifest)?.[1] ?? '';
  const abis = [...native.matchAll(/'([^']+)'/g)].map(item => item[1]);
  return { packageId, versionCode, abis, signerSha256: signers[0][1].toLowerCase() };
}

async function verifyAssets(items, release, old) {
  const directory = await mkdtemp(join(tmpdir(), 'tomstore-release-'));
  try {
    const entries = [];
    for (const item of items) {
      const { asset, ...entry } = item;
      const existing = old.find(row => row.tag === item.tag && row.url === item.url && row.file === item.file && row.sha256 === item.sha256);
      if (existing) {
        entries.push(existing);
        continue;
      }
      const path = join(directory, item.file);
      await download(item, path);
      if (release.packageId) {
        Object.assign(entry, androidInfo(path, release));
      } else {
        const script = fileURLToPath(new URL('./Verify-TomStoreAsset.ps1', import.meta.url));
        executable('powershell.exe', '-NoProfile', '-NonInteractive', '-File', script,
          '-Path', path, '-Version', release.version, '-App', release.app);
        Object.assign(entry, { category: release.category, platform: old[0].platform });
      }
      console.log('Verified ' + entry.file + ' SHA-256 ' + entry.sha256);
      entries.push(entry);
    }
    if (release.packageId && new Set(entries.map(entry => entry.versionCode)).size !== 1) throw new Error('APK variants have different versionCodes.');
    return entries;
  } finally {
    await rm(directory, { recursive: true, force: true });
  }
}

async function readCatalog(path) {
  const response = await github('/contents/' + path + '?ref=main');
  const text = Buffer.from(response.content, 'base64').toString('utf8');
  return { sha: response.sha, rows: JSON.parse(text), text };
}

async function syncWebsite(tag) {
  const tokenUrl = new URL(process.env.ACTIONS_ID_TOKEN_REQUEST_URL);
  tokenUrl.searchParams.set('audience', website);
  const response = await fetch(tokenUrl, { headers: { Authorization: 'Bearer ' + process.env.ACTIONS_ID_TOKEN_REQUEST_TOKEN } });
  if (!response.ok) throw new Error('GitHub did not issue an OIDC token.');
  const { value } = await response.json();
  for (let attempt = 0; attempt < 6; attempt++) {
    const result = await fetch(website + '?tag=' + encodeURIComponent(tag), {
      method: 'POST', redirect: 'error', signal: AbortSignal.timeout(30000),
      headers: { Authorization: 'Bearer ' + value, 'Content-Type': 'application/json' },
    });
    const data = await result.json();
    if (result.ok) {
      console.log('TomForge release row verified', data);
      return;
    }
    if (result.status === 401) {
      const claims = JSON.parse(Buffer.from(value.split('.')[1], 'base64url').toString('utf8'));
      const fields = ['iss', 'aud', 'repository', 'repository_id', 'event_name', 'ref', 'workflow_ref'];
      const details = Object.fromEntries(fields.map(field => [field, claims[field]]));
      console.error('OIDC workflow identity rejected:', details, 'token lifetime seconds:', claims.exp - claims.iat);
    }
    if (![409, 503].includes(result.status) || attempt === 5) throw new Error('TomForge HTTP ' + result.status + ': ' + data.detail);
    await new Promise(resolve => setTimeout(resolve, 15000));
  }
}

async function run(tag, apply) {
  const release = parseTag(tag);
  if (!release) {
    if (process.env.GITHUB_EVENT_NAME === 'release') {
      console.log('No TomStore catalog mapping for this release tag.');
      return;
    }
    throw new Error('Unsupported release tag.');
  }
  const path = release.packageId ? 'android.json' : 'software.json';
  const [data, catalog] = await Promise.all([github('/releases/tags/' + tag), readCatalog(path)]);
  release.channel = data.prerelease ? 'development' : 'stable';
  const old = currentEntries(catalog.rows, release);
  if (!old.length) throw new Error('No approved catalog entry for ' + release.app);
  if (old.some(row => channel(row) === channel(release) && compare(row.versionName, release.version) > 0)) {
    console.log('This release is older than the current catalog channel.');
    return;
  }
  if (apply && (!token() || !process.env.ACTIONS_ID_TOKEN_REQUEST_URL || !process.env.ACTIONS_ID_TOKEN_REQUEST_TOKEN)) {
    throw new Error('Applying the release requires the TomStore GitHub Actions job.');
  }
  const entries = (await verifyAssets(releaseAssets(data, release), release, old))
    .map(row => ({ ...row, channel: release.channel }));
  let source = catalog;
  for (let attempt = 0; attempt < 3; attempt++) {
    const plan = planCatalog(source.rows, release, entries);
    if (plan === 'stale') {
      console.log('The catalog advanced to a newer release.');
      return;
    }
    if (plan === 'current') {
      console.log('TomStore catalog already matches ' + tag);
      break;
    }
    if (!apply) {
      console.log('Verified release; would update ' + path);
      return;
    }
    const indent = /\n([ \t]+)\{/.exec(source.text)?.[1] || '  ';
    let serialized = JSON.stringify(plan, null, indent) + '\n';
    if (/": {2}\S/.test(source.text)) serialized = serialized.replace(/^(\s*"[^"]+":) /gm, '$1  ');
    if (source.text.includes('\r\n')) serialized = serialized.replace(/\n/g, '\r\n');
    const content = Buffer.from(serialized).toString('base64');
    try {
      const saved = await github('/contents/' + path, 'PUT', {
        message: 'Register ' + tag + ' in TomStore', content, sha: source.sha, branch: 'main',
      });
      console.log('Updated TomStore catalog: ' + saved.commit.sha);
      break;
    } catch (error) {
      if (![409, 422].includes(error.status) || attempt === 2) throw error;
      source = await readCatalog(path);
    }
  }
  if (apply) await syncWebsite(tag);
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  run(process.argv[2] || '', process.argv.includes('--apply')).catch(error => {
    console.error(error.message);
    process.exitCode = 1;
  });
}
