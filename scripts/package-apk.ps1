param([switch]$Offline)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$tools = Join-Path $env:ANDROID_HOME 'build-tools/36.0.0'
$keyDir = Join-Path $env:LOCALAPPDATA 'TomForge/Signing/TomStore'
$keystore = Join-Path $keyDir 'tomstore-release.p12'
$passwordFile = Join-Path $keyDir 'tomstore-release.dpapi'
$signer = Join-Path $tools 'apksigner.bat'
$aapt = Join-Path $tools 'aapt2.exe'
$fingerprint = '31cf218a44836b032cecb672495709cc067b1699c55c72e6a2f4bb22967f4c35'
foreach ($inputFile in @($keystore,$passwordFile,$signer,$aapt)) {
    if (!(Test-Path -LiteralPath $inputFile -PathType Leaf)) { throw "Required signing input is unavailable: $inputFile" }
}
function Confirm-Step([string]$step) {
    if ($LASTEXITCODE -ne 0) { throw "$step failed ($LASTEXITCODE)." }
}

Push-Location $root
try {
    $arguments = @(':app:lintRelease', ':app:assembleRelease')
    if ($Offline) { $arguments = @('--offline') + $arguments }
    & .\android\gradlew.bat -p android @arguments
    Confirm-Step 'Gradle and Release Lint'

    $directory = Join-Path $root 'android/app/build/outputs/apk/release'
    $unsigned = Join-Path $directory 'app-release-unsigned.apk'
    $metadata = & $aapt dump badging $unsigned
    Confirm-Step 'Read package metadata'
    $metadata = $metadata[0]
    if ($metadata -notmatch "^package: name='com\.tomforge\.tomstore' versionCode='([1-9][0-9]*)' versionName='((?:[0-9]+\.){3}[0-9]+)'") {
        throw 'Unexpected TomStore package metadata.'
    }
    $version = $Matches[2]
    $release = Join-Path $root 'release'
    $filename = "TomStore-$version.apk"
    $apk = Join-Path $release $filename
    if (Test-Path -LiteralPath $apk) { throw "The candidate $filename already exists." }

    $aligned = Join-Path $directory 'tomstore-aligned.tmp.apk'
    $signed = Join-Path $directory 'tomstore-signed.tmp.apk'
    & (Join-Path $tools 'zipalign.exe') -f -P 16 4 $unsigned $aligned
    Confirm-Step 'APK alignment'
    $sealed = [IO.File]::ReadAllText($passwordFile).Trim()
    $pointer = [IntPtr]::Zero
    $bytes = $null
    try {
        if ($sealed -match '^[0-9a-fA-F]{128,}$') {
            $secret = ConvertTo-SecureString $sealed
            $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secret)
            $env:TOMSTORE_SIGNING_PASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)
        } else {
            Add-Type -AssemblyName System.Security
            $bytes = [Security.Cryptography.ProtectedData]::Unprotect(
                [IO.File]::ReadAllBytes($passwordFile), $null, [Security.Cryptography.DataProtectionScope]::CurrentUser)
            $env:TOMSTORE_SIGNING_PASSWORD = [Text.Encoding]::UTF8.GetString($bytes)
        }
        & $signer sign --ks $keystore --ks-pass env:TOMSTORE_SIGNING_PASSWORD --key-pass env:TOMSTORE_SIGNING_PASSWORD --v4-signing-enabled false --out $signed $aligned
        Confirm-Step 'APK signing'
    } finally {
        Remove-Item Env:TOMSTORE_SIGNING_PASSWORD -ErrorAction SilentlyContinue
        if ($pointer -ne [IntPtr]::Zero) { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer) }
        if ($null -ne $bytes) { [Array]::Clear($bytes, 0, $bytes.Length) }
    }
    $certificate = & $signer verify --print-certs $signed
    Confirm-Step 'APK signature verification'
    if (($certificate -join [Environment]::NewLine) -notmatch "Signer #1 certificate SHA-256 digest: $fingerprint\b") {
        throw 'Candidate certificate differs from the published TomStore certificate.'
    }
    $signedMetadata = & $aapt dump badging $signed
    Confirm-Step 'Signed package metadata'
    $signedMetadata = $signedMetadata[0]
    if ($signedMetadata -ne $metadata) { throw 'Package metadata changed after signing.' }
    New-Item -ItemType Directory -Force -Path $release | Out-Null
    Copy-Item -LiteralPath $signed -Destination $apk
    $hash = (Get-FileHash -Algorithm SHA256 -LiteralPath $apk).Hash.ToLowerInvariant()
    "$hash  $filename" | Set-Content -LiteralPath "$apk.sha256" -Encoding ASCII
    $signedMetadata
    "Signer SHA-256 $fingerprint"
    "APK SHA-256 $hash"
    $apk
} finally {
    Pop-Location
}
