[CmdletBinding()]
param(
    [Parameter(Mandatory)][string] $Path,
    [Parameter(Mandatory)][string] $Version,
    [Parameter(Mandatory)][ValidateSet('TomCode','TomStore','TomTrade','TomRPA','TomBridge','TomNote')][string] $App
)

$ErrorActionPreference = 'Stop'
$publisher = 'CN=TomForge Software Signing'
$expectedThumbprint = 'BA1499CA3BEA68FE0B74482106D3D13E048478FA'

function Confirm-Signature([string] $File, [string] $ExpectedThumbprint) {
    if ($ExpectedThumbprint -notmatch '^[0-9A-Fa-f]{40}$') { throw 'Provide the pinned signing certificate thumbprint.' }
    $signature = Get-AuthenticodeSignature -LiteralPath $File
    if ($signature.SignerCertificate.Thumbprint -ne $ExpectedThumbprint) {
        throw "The file does not carry the expected signer: $File"
    }
    if ($signature.Status -eq 'Valid') { return 'Valid' }

    # Read the exact Windows trust error independently of the localized PowerShell message.
    if (-not ('TomForge.WinTrust' -as [type])) {
        Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;

namespace TomForge {
    public static class WinTrust {
        [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
        struct FileInfo {
            public uint Size;
            [MarshalAs(UnmanagedType.LPWStr)] public string Path;
            public IntPtr Handle, KnownSubject;
        }

        [StructLayout(LayoutKind.Sequential)]
        struct VerifyData {
            public uint Size;
            public IntPtr PolicyData, SipData;
            public uint UiChoice, RevocationChecks, UnionChoice;
            public IntPtr File;
            public uint StateAction;
            public IntPtr State, Url;
            public uint Flags, UiContext;
            public IntPtr SignatureSettings;
        }

        [DllImport("wintrust.dll", ExactSpelling = true, PreserveSig = true)]
        static extern uint WinVerifyTrust(IntPtr window, [In] ref Guid action, [In] ref VerifyData data);

        public static string Verify(string path) {
            var file = new FileInfo { Size = (uint)Marshal.SizeOf(typeof(FileInfo)), Path = path };
            var pointer = Marshal.AllocHGlobal(Marshal.SizeOf(typeof(FileInfo)));
            try {
                Marshal.StructureToPtr(file, pointer, false);
                var data = new VerifyData {
                    Size = (uint)Marshal.SizeOf(typeof(VerifyData)), File = pointer,
                    UiChoice = 2, UnionChoice = 1, Flags = 0x1000
                };
                var action = new Guid("00AAC56B-CD44-11D0-8CC2-00C04FC295EE");
                return WinVerifyTrust(new IntPtr(-1), ref action, ref data).ToString("X8");
            } finally {
                Marshal.DestroyStructure(pointer, typeof(FileInfo));
                Marshal.FreeHGlobal(pointer);
            }
        }
    }
}
'@
    }
    $status = [TomForge.WinTrust]::Verify($File)
    $signer = $signature.SignerCertificate
    $now = Get-Date
    $usage = $signer.Extensions | Where-Object { $_.Oid.Value -eq '2.5.29.37' }
    $codeSigning = $usage.EnhancedKeyUsages | Where-Object { $_.Value -eq '1.3.6.1.5.5.7.3.3' }
    if ($status -eq '800B0109' -and $signer.Subject -eq $publisher -and $signer.Issuer -eq $publisher -and
        $signer.NotBefore -le $now -and $signer.NotAfter -gt $now -and $codeSigning -and $signature.Status -ne 'HashMismatch') {
        return 'Signed, untrusted self-signed publisher (CERT_E_UNTRUSTEDROOT)'
    }
    throw "Authenticode verification failed ($status, $($signature.Status)): $File"
}

function Confirm-ProductVersion([string] $File) {
    if ((Get-Item -LiteralPath $File).VersionInfo.ProductVersion -ne $Version) {
        throw "Windows product version does not match the release tag: $File"
    }
    Confirm-Signature $File $expectedThumbprint
}

$installer = Get-Item -LiteralPath $Path
if ($installer.Extension -eq '.exe') {
    Confirm-ProductVersion $installer.FullName
    return
}

Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::OpenRead($installer.FullName)
try {
    if ($App -in @('TomBridge', 'TomNote')) {
        $manifest = $zip.GetEntry('manifest.json')
        if (!$manifest -or $manifest.Length -gt 100000) { throw 'Extension manifest missing or too large.' }
        $reader = [IO.StreamReader]::new($manifest.Open())
        try { $data = $reader.ReadToEnd() | ConvertFrom-Json } finally { $reader.Dispose() }
        if ($App -eq 'TomNote' -and ($data.name -notmatch '^TomNote\b' -or $data.manifest_version -ne 3)) {
            throw 'Expected a TomNote Manifest V3 extension.'
        }
        if ($data.version -ne $Version -or $data.manifest_version -notin @(2, 3)) { throw 'Extension manifest version differs.' }
        return
    }
    if ($App -ne 'TomRPA') { throw 'Unsupported ZIP product.' }
    $executables = @($zip.Entries | Where-Object Name -EQ 'TomRpa.exe')
    if ($executables.Count -ne 1 -or !$executables[0].Length -or $executables[0].Length -gt 1GB) {
        throw 'Expected one TomRPA executable inside the ZIP.'
    }
    $temp = Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString('N') + '.exe')
    try {
        [IO.Compression.ZipFileExtensions]::ExtractToFile($executables[0],$temp)
        Confirm-ProductVersion $temp
    } finally {
        if (Test-Path -LiteralPath $temp) { Remove-Item -LiteralPath $temp }
    }
} finally {
    $zip.Dispose()
}
