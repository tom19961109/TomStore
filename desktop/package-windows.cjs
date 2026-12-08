const { execFileSync } = require('node:child_process');
const { createHash } = require('node:crypto');
const { createReadStream, readFileSync } = require('node:fs');
const { mkdir, mkdtemp, copyFile, writeFile, rm } = require('node:fs/promises');
const { basename, dirname, join, resolve } = require('node:path');
const { Arch, build, Platform } = require('electron-builder');
const pkg = require('./package.json');

const root = __dirname;
const version = readFileSync(join(root, 'VERSION'), 'utf8').trim();
const signingScript = process.env.TOMFORGE_SIGNING_SCRIPT || resolve(root, '../../TomTrade/scripts/windows-signing.ps1');
const output = join(root, 'release');

function signing(mode, options = [], silent = false) {
  const result = execFileSync('powershell.exe', ['-NoLogo', '-NoProfile', '-NonInteractive',
    '-File', signingScript, '-Mode', mode, ...options], { encoding: 'utf8', windowsHide: true }).trim();
  if (!silent) console.log(result);
  return result;
}

async function packageWindows() {
  const thumbprint = process.env.TOMFORGE_SIGNING_THUMBPRINT || 'BA1499CA3BEA68FE0B74482106D3D13E048478FA';
  const expected = ['-Thumbprint', thumbprint];
  await mkdir(output, { recursive: true });
  const stage = await mkdtemp(join(output, 'package-'));
  try {
    for (const file of pkg.build.files.filter(name => name !== 'package.json')) {
      await copyFile(join(root, file), join(stage, file));
    }
    await writeFile(join(stage, 'package.json'), JSON.stringify({
      name: pkg.name, productName: pkg.productName, version: pkg.version,
      main: pkg.main, description: 'TomForge Windows 下載目錄', author: 'TomForge'
    }));
    await build({
      projectDir: stage,
      targets: Platform.WINDOWS.createTarget('nsis', Arch.x64),
      config: {
        ...pkg.build,
        directories: { output },
        electronVersion: pkg.devDependencies.electron,
        electronDist: join(root, 'node_modules/electron/dist'),
        buildVersion: version,
        npmRebuild: false,
        forceCodeSigning: true,
        win: {
          ...pkg.build.win,
          signtoolOptions: {
            signingHashAlgorithms: ['sha256'],
            async sign({ path }) { signing('Sign', [...expected, '-Path', path]); }
          }
        }
      },
      publish: 'never',
      effectiveOptionComputed: ([defines, commands]) => {
        defines.VERSION = version;
        commands.VIAddVersionKey = commands.VIAddVersionKey.map(key =>
          key.replace(/ ProductVersion "[^"]+"$/, ` ProductVersion "${version}"`));
        return false;
      }
    });
  } finally {
    if (dirname(stage) === output) await rm(stage, { recursive: true, force: true });
  }

  const installer = join(output, `TomStore-${version}-setup-x64.exe`);
  for (const file of [join(output, 'win-unpacked', 'TomStore.exe'), installer]) {
    signing('Verify', [...expected, '-Path', file]);
  }
  signing('Export', [...expected, '-Path', join(output, 'TomForge-Software-Signing.cer')]);
  const hash = createHash('sha256');
  for await (const data of createReadStream(installer)) hash.update(data);
  const checksum = `${hash.digest('hex')}  ${basename(installer)}\n`;
  await writeFile(installer + '.sha256', checksum);
  console.log(checksum.trim());
}

packageWindows().catch(error => {
  console.error(error);
  process.exitCode = 1;
});
