# Collapses the shared library into one flat structure: every audio file lands in
# music/ and its sidecars go to the sibling folders the app reads.
# Writes a move map so the same reshuffle can be replayed on the phone.
param(
    [string]$Root = (Join-Path (Split-Path -Parent $PSScriptRoot) "MusicFile"),
    [string]$MapPath = (Join-Path $env:TEMP "musicfile-movemap.csv"),
    [switch]$DryRun
)
$ErrorActionPreference = "Stop"

$AudioExt = @('mp3','m4a','flac','aac','ogg','oga','opus','wav','wma','aiff','aif','dsf','dff','ape','mpc','ncm','mka','m4b')
$ImageExt = @('jpg','jpeg','png','webp','gif','bmp')
$Music = 'music'; $Lyrics = 'lyrics'; $Covers = 'covers'
$Artists = 'artists'; $Info = 'info'; $Playlists = 'playlists'
$FolderNames = @($Music, $Lyrics, $Covers, $Artists, $Info, $Playlists)

if (-not (Test-Path -LiteralPath $Root)) { throw "找不到音乐库目录：$Root" }
$Root = (Resolve-Path -LiteralPath $Root).Path
foreach ($name in $FolderNames) { New-Item -ItemType Directory -Force -Path (Join-Path $Root $name) | Out-Null }

function Rel([string]$full) { return $full.Substring($Root.Length + 1) }

function Target-Path([string]$sub, [string]$name) {
    $dir = Join-Path $Root $sub
    $candidate = Join-Path $dir $name
    $i = 1
    while (Test-Path -LiteralPath $candidate) {
        $i++
        $stem = [IO.Path]::GetFileNameWithoutExtension($name)
        $ext = [IO.Path]::GetExtension($name)
        $candidate = Join-Path $dir "$stem ($i)$ext"
    }
    return $candidate
}

$folderPaths = $FolderNames | ForEach-Object { Join-Path $Root $_ }
$all = @(Get-ChildItem -LiteralPath $Root -Recurse -File | Where-Object {
    # 共享用户数据（MusicFile/user/<user>/profile.json）由 sync-music.ps1 单独合并，
    # 不能被当成 json 边车挪进 info/。
    $rel = $_.FullName.Substring($Root.Length + 1)
    if ($rel -match '^user[\\/]') { return $false }
    $parent = $_.Directory.FullName
    $inFolder = $false
    foreach ($f in $folderPaths) { if ($parent -eq $f) { $inFolder = $true } }
    # Only music/ is re-read, so a stray cover inside it still gets classified.
    (-not $inFolder -or $parent -eq (Join-Path $Root $Music)) -and $_.Name -ne 'README.md'
})

$map = New-Object System.Collections.Generic.List[object]
$notes = New-Object System.Collections.Generic.List[string]
$audioBase = @{}

function Move-Into([System.IO.FileInfo]$file, [string]$sub, [string]$wantName, [string]$mapKey) {
    $dir = Join-Path $Root $sub
    if ($file.Directory.FullName -eq $dir -and $file.Name -eq $wantName) { return }
    $target = Join-Path $dir $wantName
    if (Test-Path -LiteralPath $target) {
        $existing = Get-Item -LiteralPath $target
        $same = ($existing.Length -eq $file.Length) -and
            ((Get-FileHash -LiteralPath $target -Algorithm MD5).Hash -eq
             (Get-FileHash -LiteralPath $file.FullName -Algorithm MD5).Hash)
        if ($same) {
            # Already in the library: drop the incoming copy instead of making a twin.
            if (-not $DryRun) { Remove-Item -LiteralPath $file.FullName -Force }
            $map.Add([pscustomobject]@{ From = Rel $file.FullName; To = Rel $target })
            return
        }
        $target = Target-Path $sub $wantName
    }
    if ($DryRun) {
        Write-Host ("  [dry] {0} -> {1}" -f (Rel $file.FullName), (Rel $target))
    } else {
        Move-Item -LiteralPath $file.FullName -Destination $target
    }
    $map.Add([pscustomobject]@{ From = Rel $file.FullName; To = Rel $target })
    if ($mapKey) {
        $audioBase[$mapKey] = [IO.Path]::GetFileNameWithoutExtension([IO.Path]::GetFileName($target))
    }
}

foreach ($file in @($all | Where-Object { $AudioExt -contains $_.Extension.ToLower().TrimStart('.') })) {
    $key = "{0}|{1}" -f $file.Directory.FullName, [IO.Path]::GetFileNameWithoutExtension($file.Name)
    Move-Into $file $Music $file.Name $key
}

foreach ($file in @($all | Where-Object { $AudioExt -notcontains $_.Extension.ToLower().TrimStart('.') })) {
    $ext = $file.Extension.ToLower().TrimStart('.')
    $stem = [IO.Path]::GetFileNameWithoutExtension($file.Name)
    $isInfo = ($file.Name -like '*.info.json') -or ($ext -eq 'json')
    $lookup = if ($isInfo) { "{0}|{1}" -f $file.Directory.FullName, ($stem -replace '\.info$', '') }
              else { "{0}|{1}" -f $file.Directory.FullName, $stem }
    $aligned = if ($audioBase.ContainsKey($lookup)) { $audioBase[$lookup] } else { $null }
    $mapped = if ($aligned) { "$aligned$($file.Extension)" } else { $file.Name }

    if ($isInfo) {
        $infoName = if ($aligned) { "$aligned.info.json" } else { $file.Name }
        Move-Into $file $Info $infoName $null
    } elseif ($ext -eq 'lrc') {
        Move-Into $file $Lyrics $mapped $null
    } elseif ($ImageExt -contains $ext -and $file.Directory.Name -eq $Artists) {
        Move-Into $file $Artists $file.Name $null
    } elseif ($ImageExt -contains $ext) {
        Move-Into $file $Covers $mapped $null
    } elseif ($ext -in @('m3u','m3u8')) {
        Move-Into $file $Playlists $file.Name $null
    } elseif ($file.Length -eq 0) {
        if (-not $DryRun) { Remove-Item -LiteralPath $file.FullName -Force }
        $notes.Add("已清理空文件：" + (Rel $file.FullName))
    } else {
        $notes.Add("无法识别，留在原地：" + (Rel $file.FullName))
    }
}

if (-not $DryRun) {
    Get-ChildItem -LiteralPath $Root -Directory | Where-Object {
        $FolderNames -notcontains $_.Name -and $_.Name -ne 'user' -and
        ( @(Get-ChildItem -LiteralPath $_.FullName -Recurse -File).Count -eq 0 )
    } | Remove-Item -Recurse -Force
    $map | Export-Csv -NoTypeInformation -Encoding UTF8 -Path $MapPath
}

if ($DryRun) { Write-Host "预演：将移动 $($map.Count) 个文件" }
else { Write-Host "已移动 $($map.Count) 个文件，统一结构在 $Root" }
if ($notes.Count) {
    Write-Host "其他："
    foreach ($n in $notes) { Write-Host "  $n" }
}
if (-not $DryRun) { Write-Host "移动记录：$MapPath" }
