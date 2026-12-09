[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidatePattern('^tomcode-windows-v(?:0|[1-9][0-9]*)(?:\.(?:0|[1-9][0-9]*)){3}$')][string] $Tag,
    [string] $Installer,
    [string] $TomForgeFrontend = 'D:/workspace/TomForge/frontend',
    [string] $SigningScript = 'D:/workspace/TomTrade/scripts/windows-signing.ps1',
    [switch] $Apply
)

$ErrorActionPreference = 'Stop'
$store = Split-Path -Parent $PSScriptRoot
$version = $Tag.Substring('tomcode-windows-v'.Length)
$file = "TomCode-$version-Windows-x64-Setup.exe"
$download = "https://github.com/tom19961109/TomStore/releases/download/$Tag/$file"
$thumbprint = 'BA1499CA3BEA68FE0B74482106D3D13E048478FA'
$projectUrl = 'https://tomforge.com/api/content/tomcode'
$catalog = Join-Path $store 'software.json'
$env:GIT_TERMINAL_PROMPT = '0'
$env:GCM_INTERACTIVE = 'Never'
$env:GIT_SSH_COMMAND = 'ssh -o BatchMode=yes -o StrictHostKeyChecking=yes -o ConnectTimeout=10'
$env:WRANGLER_SEND_METRICS = 'false'

function Get-HttpText([string] $Url) {
    $result = curl.exe -fsSL --retry 2 --retry-all-errors --max-time 25 $Url
    if ($LASTEXITCODE -ne 0) { throw "Could not read $Url" }
    return $result
}

function Invoke-StoreGit {
    $result = git -C $store @args
    if ($LASTEXITCODE -ne 0) { throw "TomStore Git command failed: $($args[0])" }
    return $result
}

function ConvertTo-SqlLiteral([string] $Value) {
    return "'" + $Value.Replace("'", "''") + "'"
}

$release = Get-HttpText "https://api.github.com/repos/tom19961109/TomStore/releases/tags/$Tag" | ConvertFrom-Json
if ($release.draft -or $release.tag_name -ne $Tag -or !$release.published_at) {
    throw 'The TomCode release must be published on GitHub.'
}
$asset = @($release.assets | Where-Object name -EQ $file)
if ($asset.Count -ne 1 -or $asset[0].browser_download_url -ne $download -or $asset[0].state -ne 'uploaded' -or
    $asset[0].digest -cnotmatch '^sha256:([0-9a-f]{64})$') {
    throw 'GitHub does not provide a verified installer digest for this release.'
}
$hash = $asset[0].digest.Substring(7)
$checksum = Get-HttpText "$download.sha256"
if ($checksum -cne "$hash  $file") { throw 'Public SHA-256 checksum differs from the GitHub release asset.' }

$temp = Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString('N'))
try {
    [void][IO.Directory]::CreateDirectory($temp)
    if (!$Installer) {
        $Installer = Join-Path $temp $file
        curl.exe -fsSL --retry 1 --retry-all-errors --max-time 2400 $download -o $Installer
        if ($LASTEXITCODE -ne 0) { throw 'The public installer could not be downloaded. A fully verified copy can be provided with -Installer.' }
    } else {
        $Installer = (Resolve-Path -LiteralPath $Installer).Path
        $range = curl.exe -fsSL --range 0-0 --max-filesize 1024 --max-time 25 -o NUL -w '%{http_code} %header{content-range}' $download
        if ($LASTEXITCODE -ne 0 -or $range -ne "206 bytes 0-0/$($asset[0].size)") { throw 'The public installer URL did not return the expected artifact.' }
    }
    $package = Get-Item -LiteralPath $Installer
    if ($package.Length -ne $asset[0].size -or $package.VersionInfo.ProductVersion -ne $version -or
        (Get-FileHash -LiteralPath $Installer).Hash -ne $hash) {
        throw 'The installer size, version, or digest differs from the published release.'
    }
    & $SigningScript -Mode Verify -Path $Installer -Thumbprint $thumbprint

    $source = [IO.File]::ReadAllText($catalog)
    $entries = $source | ConvertFrom-Json
    $existing = @($entries | Where-Object app -EQ 'TomCode')
    if ($existing.Count -ne 1 -or $existing[0].category -ne 'desktop' -or $existing[0].platform -ne 'Windows x64') {
        throw 'Expected exactly one TomCode Windows catalog entry.'
    }
    $old = $existing[0]
    if ([version]$old.versionName -gt [version]$version) { throw 'Refusing to replace a newer version in TomStore.' }
    $updateStore = $old.versionName -ne $version
    if (!$updateStore -and ($old.url -ne $download -or $old.file -ne $file -or $old.sha256 -ne $hash -or $old.tag -ne $Tag)) {
        throw 'Existing TomStore metadata conflicts with this release version.'
    }

    $project = Get-HttpText $projectUrl | ConvertFrom-Json
    if ($project.id -ne 'tomcode' -or !$project.published -or $project.project_page.layout -ne 'software') {
        throw 'Could not read the published TomCode software page.'
    }
    $rows = $project.project_page.releases
    $alreadyListed = @($rows | Where-Object version -EQ $version)
    $updatePage = $alreadyListed.Count -eq 0
    if (!$updatePage -and ($alreadyListed.Count -ne 1 -or $alreadyListed[0].download -ne $download -or
        $alreadyListed[0].checksum -ne "$download.sha256")) {
        throw 'Existing TomForge download links conflict with this release version.'
    }
    if ($updatePage) {
        if ($rows.Count -and [version]$rows[0].version -gt [version]$version) {
            throw 'Refusing to move a newer TomForge release down the table.'
        }
        $changes = @($release.body -split '\r?\n' | ForEach-Object {
            if ($_ -match '^\s*[-*]\s+(\S.*)\s*$') { $Matches[1].Trim() }
        })
        if (!$changes.Count) { throw 'Add the version changes to the GitHub release notes as a bulleted list.' }
        if ([regex]::Matches($project.body,'<tbody>').Count -ne 1 -or $project.body.Contains($file)) {
            throw 'Unexpected TomForge version table format.'
        }
        $row = [ordered]@{ version=$version; status='開發中'; download=$download; checksum="$download.sha256"; changes=$changes }
        $rowJson = ConvertTo-SqlLiteral ($row | ConvertTo-Json -Compress)
        $columns = 'padding:.55rem .25rem;text-align:start;vertical-align:top;overflow-wrap:anywhere;border-bottom:1px solid var(--line,#bdbdbd);'
        $items = ($changes | ForEach-Object { '<li>' + [Net.WebUtility]::HtmlEncode($_) + '</li>' }) -join ''
        $html = ConvertTo-SqlLiteral ('<tr><th scope="row" style="{0}">{1}</th><td style="{0}">開發中</td><td style="{0}"><a href="{2}" style="white-space:nowrap">安裝包</a><br><a href="{2}.sha256">SHA-256</a></td><td style="{0}"><ul style="margin:0;padding-inline-start:1.1rem">{3}</ul></td></tr>' -f $columns,$version,$download,$items)
        $updated = ConvertTo-SqlLiteral $project.updated_at
        $sql = @"
UPDATE content_items
SET project_page = json_set(project_page, '$.releases',
    json('[' || $rowJson || CASE WHEN json_array_length(project_page, '$.releases') > 0
         THEN ',' || substr(json_extract(project_page, '$.releases'), 2) ELSE ']' END)),
    body = replace(body, '<tbody>', '<tbody>' || char(10) || $html),
    updated_at = CURRENT_TIMESTAMP
WHERE id = 'tomcode' AND kind = 'project' AND published = 1 AND updated_at = $updated
    AND json_extract(project_page, '$.layout') = 'software'
    AND instr(body, '$file') = 0
    AND NOT EXISTS (SELECT 1 FROM json_each(project_page, '$.releases') WHERE json_extract(value, '$.version') = '$version');
"@
    }

    Write-Output "TomCode $version SHA-256 $hash"
    Write-Output "TomStore catalog update: $updateStore. TomForge release-row update: $updatePage."
    if (!$Apply) { return }

    if ($updateStore) {
        if ((Invoke-StoreGit branch --show-current) -ne 'main' -or (Invoke-StoreGit status --porcelain --untracked-files=no)) {
            throw 'Run -Apply from a clean TomStore main checkout.'
        }
        $remoteMain = ((Invoke-StoreGit ls-remote origin refs/heads/main) -split '\s+')[0]
        if ($remoteMain -cne (Invoke-StoreGit rev-parse HEAD)) { throw 'Update the TomStore checkout to the latest main.' }
        $match = [regex]::Match($source, '(?s)\{\s*"app"\s*:\s*"TomCode"\s*,[^{}]*\}')
        if (!$match.Success) { throw 'Could not locate the TomCode catalog entry.' }
        $new = $match.Value.Replace($old.url,$download).Replace($old.file,$file).Replace($old.tag,$Tag).Replace($old.sha256,$hash)
        $new = [regex]::Replace($new, '("versionName"\s*:\s*")[^"]+(")', ('${1}' + $version + '${2}'))
        [IO.File]::WriteAllText($catalog,$source.Replace($match.Value,$new))
        Invoke-StoreGit diff --check -- software.json
        Invoke-StoreGit commit --only -m "Register TomCode Windows $version in TomStore" -- software.json
        Invoke-StoreGit push origin HEAD:refs/heads/main
    }

    if ($updatePage) {
        $wrangler = Join-Path $TomForgeFrontend 'node_modules/wrangler/bin/wrangler.js'
        $sqlPath = Join-Path $temp 'sync-tomcode-release.sql'
        [IO.File]::WriteAllText($sqlPath,$sql)
        Push-Location -LiteralPath $TomForgeFrontend
        try {
            node $wrangler d1 execute tomforge-db --remote --yes --file $sqlPath
            if ($LASTEXITCODE -ne 0) { throw 'TomForge update failed. Rerun after reviewing the TomStore and TomForge publication state.' }
        } finally {
            Pop-Location
        }
    }
    $deadline = [DateTime]::UtcNow.AddMinutes(5)
    do {
        $public = Get-HttpText 'https://raw.githubusercontent.com/tom19961109/TomStore/main/software.json' | ConvertFrom-Json
        $registered = @($public | Where-Object { $_.app -eq 'TomCode' -and $_.versionName -eq $version -and $_.url -eq $download -and $_.sha256 -eq $hash })
        $published = Get-HttpText $projectUrl | ConvertFrom-Json
        $listed = @($published.project_page.releases | Where-Object { $_.version -eq $version -and $_.download -eq $download -and $_.checksum -eq "$download.sha256" })
        if ($registered.Count -eq 1 -and $listed.Count -eq 1) {
            Write-Output 'Verified the TomStore catalog and TomForge project page.'
            return
        }
        Start-Sleep -Seconds 10
    } while ([DateTime]::UtcNow -lt $deadline)
    throw 'The public catalog and project page did not both report this release.'
} finally {
    foreach ($leaf in @($file, 'sync-tomcode-release.sql')) {
        $temporaryFile = Join-Path $temp $leaf
        if (Test-Path -LiteralPath $temporaryFile) { Remove-Item -LiteralPath $temporaryFile }
    }
    if (Test-Path -LiteralPath $temp) { [IO.Directory]::Delete($temp) }
}