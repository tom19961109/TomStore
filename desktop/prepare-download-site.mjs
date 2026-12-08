import { createHash } from 'node:crypto';
import { createReadStream } from 'node:fs';
import { mkdir, readFile, writeFile } from 'node:fs/promises';
import { basename, dirname, join } from 'node:path';

const [installer, directory, previousDeployment] = process.argv.slice(2);
const filename = installer && basename(installer);
const version = filename?.match(/^TomStore-(\d+\.\d+\.\d+\.\d+)-setup-x64\.exe$/)?.[1];
if (!version || !directory || (previousDeployment &&
    !/^https:\/\/[a-f0-9]{8}\.tomstore-downloads\.pages\.dev$/.test(previousDeployment))) {
  throw new Error('Usage: node prepare-download-site.mjs <installer.exe> <new output directory> [previous production deployment URL]');
}

const checksumFile = await readFile(installer + '.sha256', 'utf8');
const certificateName = 'TomForge-Software-Signing.cer';
const certificate = await readFile(join(dirname(installer), certificateName));
await mkdir(directory);
await mkdir(join(directory, 'parts'));
const parts = [];
const hash = createHash('sha256');
let length = 0;
for await (const chunk of createReadStream(installer, { highWaterMark: 20 * 1024 * 1024 })) {
  const path = 'parts/' + parts.length + '.bin';
  await writeFile(join(directory, path), chunk);
  parts.push(path);
  hash.update(chunk);
  length += chunk.length;
}
const sha256 = hash.digest('hex');
const checksum = sha256 + '  ' + filename + '\n';
if (!length || checksumFile.trim() !== checksum.trim()) throw new Error('Installer and checksum differ');

const worker = `
const { filename, parts, length, sha256, previousDeployment } = ${JSON.stringify({ filename, parts, length, sha256, previousDeployment })};

export default {
  fetch(request, env, context) {
    const url = new URL(request.url);
    if (url.pathname !== '/' + filename) {
      if (previousDeployment && /^\\/TomStore-\\d+\\.\\d+\\.\\d+\\.\\d+-setup-x64\\.exe(?:\\.sha256)?$/.test(url.pathname)
          && url.pathname !== '/' + filename + '.sha256' && ['GET', 'HEAD'].includes(request.method)) {
        return fetch(new URL(url.pathname, previousDeployment), { method: request.method });
      }
      return env.ASSETS.fetch(request);
    }
    if (!['GET', 'HEAD'].includes(request.method)) {
      return new Response(null, { status: 405, headers: { Allow: 'GET, HEAD' } });
    }
    const headers = {
      'Content-Type': 'application/octet-stream',
      'Content-Disposition': 'attachment; filename="' + filename + '"',
      'Content-Length': String(length),
      'Cache-Control': 'public, max-age=3600',
      ETag: '"' + sha256 + '"',
      'X-Content-Type-Options': 'nosniff',
    };
    if (request.method === 'HEAD') return new Response(null, { headers });
    const { readable, writable } = new FixedLengthStream(length);
    context.waitUntil((async () => {
      try {
        for (const part of parts) {
          const asset = await env.ASSETS.fetch(new URL('/' + part, url));
          if (!asset.ok || !asset.body) throw new Error('Installer part is unavailable');
          await asset.body.pipeTo(writable, { preventClose: true });
        }
        await writable.close();
      } catch (error) { await writable.abort(error).catch(() => {}); }
    })());
    return new Response(readable, { headers });
  },
};
`;

await Promise.all([
  writeFile(join(directory, '_worker.js'), worker),
  writeFile(join(directory, filename + '.sha256'), checksum),
  writeFile(join(directory, certificateName), certificate),
  writeFile(join(directory, 'index.html'),
    '<!doctype html><html lang="zh-Hant"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>TomStore Windows 下載</title>' +
    '<h1>TomStore Windows ' + version + '</h1><p><a href="/' + filename + '">下載 Windows x64 安裝檔</a></p>' +
    '<p><a href="/' + filename + '.sha256">SHA-256 校驗檔</a> · <a href="/' + certificateName + '">發行憑證</a></p></html>\n'),
]);
console.log(filename, length, sha256);
