[CmdletBinding()]
param(
    [Parameter(Mandatory)][string] $Installer,
    [Parameter(Mandatory)][string] $Notes,
    [string] $Certificate = 'D:/workspace/TomStore/desktop/release/TomForge-Software-Signing.cer',
    [string] $SigningScript = 'D:/workspace/TomTrade/scripts/windows-signing.ps1',
    [switch] $Apply
)

$ErrorActionPreference = 'Stop'
$store = Split-Path -Parent $PSScriptRoot
$file = Get-Item -LiteralPath $Installer
$version = $file.VersionInfo.ProductVersion
if ($version -notmatch '^(?:0|[1-9][0-9]*)(?:\.(?:0|[1-9][0-9]*)){3}$' -or
    $file.Name -cne "TomCode-$version-Windows-x64-Setup.exe") { throw 'Unexpected TomCode installer filename or PE version.' }
$certificateFile = Get-Item -LiteralPath $Certificate
$thumbprint = 'BA1499CA3BEA68FE0B74482106D3D13E048478FA'
if ($certificateFile.Name -cne 'TomForge-Software-Signing.cer' -or
    (Get-PfxCertificate -FilePath $certificateFile.FullName).Thumbprint -ne $thumbprint) {
    throw 'Unexpected TomForge public signing certificate.'
}
& $SigningScript -Mode Verify -Path $file.FullName -Thumbprint $thumbprint
$hash = (Get-FileHash -LiteralPath $file.FullName).Hash.ToLowerInvariant()
$body = Get-Content -LiteralPath $Notes -Encoding UTF8 -Raw
if ($body -notmatch '(?m)^\s*[-*]\s+\S') { throw 'Supply a Markdown list of changes in the release notes.' }
$tag = "tomcode-windows-v$version"
Write-Output "$tag SHA-256 $hash"
if (!$Apply) { return }

$env:GIT_TERMINAL_PROMPT = '0'
$env:GCM_INTERACTIVE = 'Never'
$env:GIT_SSH_COMMAND = 'ssh -o BatchMode=yes -o StrictHostKeyChecking=yes -o ConnectTimeout=10'
$branch = git -C $store branch --show-current
$status = git -C $store status --porcelain --untracked-files=no
$head = git -C $store rev-parse HEAD
$main = git -C $store ls-remote origin refs/heads/main
if ($LASTEXITCODE -ne 0 -or $branch -ne 'main' -or $status -or ($main -split '\s+')[0] -ne $head) {
    throw 'Run -Apply from a clean TomStore main checkout that matches origin.'
}
$entry = Get-Content -LiteralPath (Join-Path $store 'software.json') -Raw -Encoding UTF8 | ConvertFrom-Json |
    Where-Object app -EQ 'TomCode'
if (!$entry -or [version]$entry.versionName -gt [version]$version) { throw 'TomStore already lists a newer version, or the product entry is missing.' }

$newline = [Environment]::NewLine
$credential = ('protocol=https' + $newline + 'host=github.com' + $newline + $newline) | git -C $store credential fill
$line = $credential | Where-Object { $_.StartsWith('password=') } | Select-Object -First 1
if (!$line) { throw 'GitHub release credentials unavailable.' }
$headers = @{Authorization='Bearer '+$line.Substring(9);Accept='application/vnd.github+json';'X-GitHub-Api-Version'='2022-11-28'}
$credential = $null
$line = $null
$api = 'https://api.github.com/repos/tom19961109/TomStore/releases'
$release = Invoke-RestMethod "$($api)?per_page=100" -Headers $headers -TimeoutSec 30 |
    Where-Object tag_name -EQ $tag | Select-Object -First 1
$alreadyPublished = $release -and !$release.draft
$temp = Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString('N'))
try {
    [void][IO.Directory]::CreateDirectory($temp)
    $checksum = Join-Path $temp ($file.Name + '.sha256')
    [IO.File]::WriteAllText($checksum, "$hash  $($file.Name)" + [Environment]::NewLine)
    if (!$release) {
        $payload = @{
            tag_name=$tag; target_commitish=$head; name="TomCode Windows $version"
            body=$body; draft=$true; prerelease=$true; make_latest='false'
        }
        $release = Invoke-RestMethod $api -Headers $headers -Method Post -ContentType 'application/json; charset=utf-8' -Body ($payload | ConvertTo-Json -Compress) -TimeoutSec 30
    }
    $upload = $release.upload_url -replace '\{.*$',''
    foreach ($path in @($file.FullName,$checksum,$certificateFile.FullName)) {
        $name = Split-Path -Leaf $path
        $asset = $release.assets | Where-Object name -EQ $name | Select-Object -First 1
        $expected = (Get-FileHash -LiteralPath $path).Hash.ToLowerInvariant()
        if (!$asset) {
            if (!$release.draft) { throw "Published release is missing $name." }
            $url = $upload + '?name=' + [uri]::EscapeDataString($name)
            $asset = Invoke-RestMethod $url -Headers $headers -Method Post -ContentType 'application/octet-stream' -InFile $path -TimeoutSec 600
        }
        if ($asset.state -ne 'uploaded' -or $asset.digest -cne "sha256:$expected" -or $asset.size -ne (Get-Item -LiteralPath $path).Length) {
            throw "Release asset verification failed: $name"
        }
    }
    if ($release.draft) {
        $release = Invoke-RestMethod "$api/$($release.id)" -Headers $headers -Method Patch -ContentType 'application/json' -Body '{"draft":false,"prerelease":true,"make_latest":"false"}' -TimeoutSec 30
    }
    if ($release.draft -or !$release.prerelease -or $release.tag_name -ne $tag) { throw 'Unexpected release state.' }
    Write-Output $release.html_url
    if ($alreadyPublished) {
        $dispatch = @{ ref='main'; inputs=@{ tag=$tag; apply='true' } }
        Invoke-RestMethod 'https://api.github.com/repos/tom19961109/TomStore/actions/workflows/release-sync.yml/dispatches' -Headers $headers -Method Post -ContentType 'application/json' -Body ($dispatch | ConvertTo-Json -Compress) -TimeoutSec 30 | Out-Null
    }
    Write-Output 'TomStore and TomForge synchronization is queued in GitHub Actions.'
} finally {
    if ($checksum -and (Test-Path -LiteralPath $checksum)) { Remove-Item -LiteralPath $checksum }
    if (Test-Path -LiteralPath $temp) { [IO.Directory]::Delete($temp) }
}