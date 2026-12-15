# Keeps the PC library and the phone library in one shared shape:
# MusicFile/music + MusicFile/{lyrics,covers,artists,info,playlists}.
# Content identity is still the file name plus MD5, but unchanged files are not
# read again: MusicFile/.yelv-sync remembers size and modification time, and only
# files that differ are hashed. Anything missing on either side is filled in both ways.
# 共享用户数据 MusicFile/user/<user>/profile.json 不参与这种单向补全：两端逐用户
# 合并（docs/sync.md 的规则）后再分别写回，任何一端的改动都不会被另一边覆盖。
$ErrorActionPreference = "Stop"
# adb prints UTF-8; without this, non-ASCII names arrive mangled and compare unequal.
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$OutputEncoding = [System.Text.Encoding]::UTF8

# adb 在长时间批量传输时偶发掉线：失败就重启 server 重试，避免整轮同步中断。
function Adb-Retry {
    param([string[]]$Cmd, [int]$Tries = 5)
    for ($i = 0; $i -lt $Tries; $i++) {
        & adb @Cmd | Out-Null
        if ($LASTEXITCODE -eq 0) { return $true }
        Start-Sleep -Seconds 2
        & adb start-server | Out-Null
        Start-Sleep -Seconds 3
    }
    return $false
}

# adb 把进度写在 stderr。$ErrorActionPreference = Stop 时，2>$null 会把这行当成终止错误。
function Adb-Quiet {
    param([string[]]$Cmd)
    $prev = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        & adb @Cmd 2>&1 | Out-Null
        return $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prev
    }
}


$pc = Join-Path (Split-Path -Parent $PSScriptRoot) "MusicFile"
$phone = "/sdcard/Music/MusicFile"
$legacy = "/sdcard/MusicFile"

adb start-server | Out-Null
if (-not (adb devices | Select-String "\tdevice$")) {
    throw "没有检测到已连接的手机。请打开 USB 调试后再运行。"
}

# Older copies of the library sat at the storage root.
$hasLegacy = (adb shell "test -d $legacy && echo yes" 2>$null) -match "yes"
$hasNew = (adb shell "test -d $phone && echo yes" 2>$null) -match "yes"
if ($hasLegacy -and -not $hasNew) {
    Write-Host "把旧的 /sdcard/MusicFile 挪到 $phone ..."
    adb shell "mkdir -p /sdcard/Music && mv $legacy $phone" | Out-Null
}
adb shell "mkdir -p $phone" | Out-Null
if (-not (Test-Path $pc)) { New-Item -ItemType Directory -Path $pc | Out-Null }

# @{} 用当前区域比较字符串，会把「é」和「e + 重音」当成同一个键。
# 曲库里这两种写法是两个文件，必须按字符本身区分，否则每次同步都要重算那一个。
function New-OrdMap {
    return New-Object "System.Collections.Generic.Dictionary[string,object]" ([StringComparer]::Ordinal)
}

function Norm-Name([string]$name) {
    if ([string]::IsNullOrEmpty($name)) { return "" }
    return $name.Normalize([Text.NormalizationForm]::FormC)
}

function Test-LayoutClean($rels) {
    foreach ($rel in $rels) {
        $r = "$rel".Replace('\', '/')
        if ($r -eq "README.md") { continue }
        if ($r -match '^(music|lyrics|covers|artists|info|playlists)/[^/]+$') { continue }
        return $false
    }
    return $true
}

function Read-Index([string]$path) {
    $map = New-OrdMap
    if (-not (Test-Path -LiteralPath $path)) { return ,$map }
    foreach ($line in [IO.File]::ReadAllLines($path)) {
        if ($line.Length -eq 0 -or $line.StartsWith("#")) { continue }
        $p = $line.Split("`t", 4)
        if ($p.Length -lt 4) { continue }
        $map[$p[3]] = @{ Size = [int64]$p[0]; Mtime = $p[1]; Hash = $p[2] }
    }
    return ,$map
}

function Write-Index([string]$path, $rows) {
    $dir = Split-Path -Parent $path
    if (-not (Test-Path -LiteralPath $dir)) { New-Item -ItemType Directory -Force -Path $dir | Out-Null }
    $sb = New-Object Text.StringBuilder
    [void]$sb.AppendLine("# yelv-sync-index v1")
    foreach ($r in $rows) {
        [void]$sb.AppendLine("$($r.Size)`t$($r.Mtime)`t$($r.Hash)`t$($r.Rel)")
    }
    $utf8 = New-Object Text.UTF8Encoding $false
    $tmp = $path + ".tmp"
    [IO.File]::WriteAllText($tmp, $sb.ToString(), $utf8)
    Move-Item -LiteralPath $tmp -Destination $path -Force
}

function Save-Cache([string]$path, $hashInfo, $fresh) {
    $rows = New-Object System.Collections.Generic.List[object]
    foreach ($f in $fresh) {
        $info = $hashInfo[$f.RelUnix]
        if ($null -eq $info) { continue }
        if ([int64]$info.Size -ne [int64]$f.Size) { continue }
        [void]$rows.Add([pscustomobject]@{ Size = $f.Size; Mtime = $f.Mtime; Hash = $info.Hash; Rel = $f.RelUnix })
    }
    Write-Index $path $rows
}

function Get-PcFiles([string]$root) {
    $list = New-Object System.Collections.Generic.List[object]
    Get-ChildItem -LiteralPath $root -Recurse -File | Where-Object { $_.Length -gt 0 } | ForEach-Object {
        $native = $_.FullName.Substring($root.Length + 1)
        $unix = $native.Replace('\', '/')
        if ($unix -match '^(user|\.yelv-sync)(/|$)') { return }
        [void]$list.Add([pscustomobject]@{
            Full = $_.FullName
            RelNative = $native
            RelUnix = $unix
            Size = [int64]$_.Length
            Mtime = $_.LastWriteTimeUtc.Ticks.ToString()
            Name = $_.Name
        })
    }
    return ,$list
}

function Get-PhoneFiles([string]$root) {
    $list = New-Object System.Collections.Generic.List[object]
    $raw = & adb shell "find '$root' -type f -exec stat -c '%s %Y %n' {} +"
    foreach ($line in @($raw)) {
        $t = "$line".Trim()
        if ($t -notmatch '^(\d+) (\d+) (.+)$') { continue }
        $size = [int64]$Matches[1]
        if ($size -le 0) { continue }
        $path = $Matches[3].Trim()
        if (-not $path.StartsWith($root + "/")) { continue }
        $unix = $path.Substring($root.Length + 1)
        if ($unix -match '^(user|\.yelv-sync)(/|$)') { continue }
        $name = $unix.Substring($unix.LastIndexOf('/') + 1)
        [void]$list.Add([pscustomobject]@{
            RelUnix = $unix
            Size = $size
            Mtime = $Matches[2]
            Name = $name
        })
    }
    return ,$list
}

function Get-PcHashes([string[]]$fullPaths) {
    $result = New-OrdMap
    if ($fullPaths.Count -eq 0) { return ,$result }
    $worker = {
        param([string[]]$paths)
        $rows = New-Object System.Collections.Generic.List[string]
        foreach ($path in $paths) {
            $md5 = [Security.Cryptography.MD5]::Create()
            $fs = [IO.File]::Open($path, [IO.FileMode]::Open, [IO.FileAccess]::Read, [IO.FileShare]::ReadWrite)
            try { $bytes = $md5.ComputeHash($fs) } finally { $fs.Dispose(); $md5.Dispose() }
            [void]$rows.Add((([BitConverter]::ToString($bytes)).Replace("-", "").ToLower()) + "`t" + $path)
        }
        ,$rows.ToArray()
    }
    $workers = [Math]::Min(8, [Math]::Max(1, $fullPaths.Count))
    $pool = [runspacefactory]::CreateRunspacePool(1, $workers)
    $pool.Open()
    $chunks = @()
    for ($i = 0; $i -lt $workers; $i++) { $chunks += ,([System.Collections.Generic.List[string]]::new()) }
    for ($i = 0; $i -lt $fullPaths.Count; $i++) { [void]$chunks[$i % $workers].Add($fullPaths[$i]) }
    try {
        $jobs = @()
        foreach ($c in $chunks) {
            if ($c.Count -eq 0) { continue }
            $ps = [powershell]::Create().AddScript($worker).AddArgument($c.ToArray())
            $ps.RunspacePool = $pool
            $jobs += @{ Ps = $ps; H = $ps.BeginInvoke() }
        }
        foreach ($j in $jobs) {
            $returned = $j.Ps.EndInvoke($j.H)
            if ($j.Ps.HadErrors) {
                $msg = ($j.Ps.Streams.Error | ForEach-Object { $_.ToString() }) -join "; "
                throw "校验电脑文件失败：$msg"
            }
            $lines = @($returned)
            if ($lines.Count -eq 1 -and $lines[0] -is [System.Array]) { $lines = @($lines[0]) }
            foreach ($line in $lines) {
                $tab = "$line".IndexOf("`t")
                if ($tab -lt 1) { continue }
                $result["$line".Substring($tab + 1)] = "$line".Substring(0, $tab)
            }
            $j.Ps.Dispose()
        }
    } finally {
        $pool.Close()
        $pool.Dispose()
    }
    return ,$result
}

function Get-PhoneHashes([string]$root, [string[]]$rels) {
    $result = New-OrdMap
    if ($rels.Count -eq 0) { return ,$result }
    $list = Join-Path $env:TEMP ("yelv-md5-" + [guid]::NewGuid().ToString("N") + ".bin")
    $utf8 = New-Object Text.UTF8Encoding $false
    $ms = New-Object IO.MemoryStream
    foreach ($rel in $rels) {
        $b = $utf8.GetBytes($rel)
        $ms.Write($b, 0, $b.Length)
        $ms.WriteByte(0)
    }
    [IO.File]::WriteAllBytes($list, $ms.ToArray())
    & adb push $list /data/local/tmp/yelv-md5.bin | Out-Null
    Remove-Item $list -Force -ErrorAction SilentlyContinue
    if ($LASTEXITCODE -ne 0) { throw "无法把待校验清单送到手机" }
    $raw = & adb shell "cd '$root' && xargs -0 md5sum < /data/local/tmp/yelv-md5.bin"
    & adb shell "rm -f /data/local/tmp/yelv-md5.bin" | Out-Null
    foreach ($line in @($raw)) {
        $t = "$line".Trim()
        if ($t.Length -lt 34 -or $t.StartsWith("\")) { continue }
        $hash = $t.Substring(0, 32).ToLower()
        if ($hash -notmatch '^[0-9a-f]{32}$') { continue }
        $rel = $t.Substring(32).Trim()
        if ($rel.StartsWith("*")) { $rel = $rel.Substring(1) }
        $result[$rel] = $hash
    }
    if ($result.Count -ne $rels.Count) { throw "手机校验结果不完整（$($result.Count)/$($rels.Count)）。" }
    return ,$result
}

# $cache key is the unix relative path. Returns a content map (name|hash -> transfer path)
# and hashInfo (unix path -> size + hash) for the files that were actually read or reused.
function Build-PcSide([string]$root, $cache) {
    $files = Get-PcFiles $root
    $needFull = New-Object System.Collections.Generic.List[string]
    $hashByUnix = New-OrdMap
    foreach ($f in $files) {
        $hit = $cache[$f.RelUnix]
        if ($null -ne $hit -and $hit.Size -eq $f.Size -and $hit.Mtime -eq $f.Mtime -and $hit.Hash) {
            $hashByUnix[$f.RelUnix] = $hit.Hash
        } else {
            [void]$needFull.Add($f.Full)
        }
    }
    Write-Host ("电脑 {0} 个文件，重新校验 {1} 个" -f $files.Count, $needFull.Count)
    if ($needFull.Count -gt 0) {
        $hashed = Get-PcHashes $needFull.ToArray()
        foreach ($f in $files) {
            if ($hashByUnix.ContainsKey($f.RelUnix)) { continue }
            $h = $hashed[$f.Full]
            if (-not $h) { throw "校验失败：$($f.RelUnix)" }
            $hashByUnix[$f.RelUnix] = $h
        }
    }
    $map = New-OrdMap
    $info = New-OrdMap
    foreach ($f in $files) {
        $h = $hashByUnix[$f.RelUnix]
        $map[($f.Name + "|" + $h)] = $f.RelNative
        $info[$f.RelUnix] = @{ Hash = $h; Size = $f.Size }
    }
    return ,@{ Map = $map; Info = $info; Rels = @($files | ForEach-Object { $_.RelUnix }) }
}

function Build-PhoneSide([string]$root, $cache) {
    $files = Get-PhoneFiles $root
    $need = New-Object System.Collections.Generic.List[string]
    $hashByUnix = New-OrdMap
    foreach ($f in $files) {
        $hit = $cache[$f.RelUnix]
        if ($null -ne $hit -and $hit.Size -eq $f.Size -and $hit.Mtime -eq $f.Mtime -and $hit.Hash) {
            $hashByUnix[$f.RelUnix] = $hit.Hash
        } else {
            [void]$need.Add($f.RelUnix)
        }
    }
    Write-Host ("手机 {0} 个文件，重新校验 {1} 个" -f $files.Count, $need.Count)
    if ($need.Count -gt 0) {
        $hashed = Get-PhoneHashes $root $need.ToArray()
        foreach ($rel in $need) {
            $h = $hashed[$rel]
            if (-not $h) { throw "校验失败：$rel" }
            $hashByUnix[$rel] = $h
        }
    }
    $map = New-OrdMap
    $info = New-OrdMap
    foreach ($f in $files) {
        $h = $hashByUnix[$f.RelUnix]
        $map[($f.Name + "|" + $h)] = $f.RelUnix
        $info[$f.RelUnix] = @{ Hash = $h; Size = $f.Size }
    }
    return ,@{ Map = $map; Info = $info; Rels = @($files | ForEach-Object { $_.RelUnix }) }
}

function Find-Python {
    $python = Get-Command python -ErrorAction SilentlyContinue
    if ($null -ne $python) { return @{ Exe = $python.Source; Prefix = @() } }
    $py = Get-Command py -ErrorAction SilentlyContinue
    if ($null -ne $py) { return @{ Exe = $py.Source; Prefix = @("-3") } }
    throw "找不到 Python 3，无法合并两端用户数据。请安装 python 后再同步。"
}

function Receive-AdbTar([string]$outFile) {
    $psi = New-Object Diagnostics.ProcessStartInfo
    $psi.FileName = "adb"
    $psi.Arguments = "exec-out tar -cf - -C $phone -T /data/local/tmp/yelv-pull.txt"
    $psi.UseShellExecute = $false
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    $psi.CreateNoWindow = $true
    $proc = [Diagnostics.Process]::Start($psi)
    $errTask = $proc.StandardError.ReadToEndAsync()
    $fs = [IO.File]::Create($outFile)
    try { $proc.StandardOutput.BaseStream.CopyTo($fs) } finally { $fs.Dispose() }
    $proc.WaitForExit()
    $err = $errTask.Result
    if ($proc.ExitCode -ne 0 -or -not (Test-Path -LiteralPath $outFile) -or (Get-Item -LiteralPath $outFile).Length -lt 1) {
        if ($err) { Write-Host $err }
        return $false
    }
    return $true
}

function Expand-TarHere([string]$tar, [string]$dest) {
    $python = Find-Python
    $code = "import tarfile, sys`nsrc, dest = sys.argv[1], sys.argv[2]`nwith tarfile.open(src, 'r:') as t:`n    if hasattr(tarfile, 'data_filter'):`n        t.extractall(dest, filter='data')`n    else:`n        t.extractall(dest)`n"
    $pyFile = Join-Path $env:TEMP "yelv-untar.py"
    [IO.File]::WriteAllText($pyFile, $code, (New-Object Text.UTF8Encoding $false))
    & $python.Exe @($python.Prefix + @($pyFile, $tar, $dest))
    return ($LASTEXITCODE -eq 0)
}

function Pull-FilesBatch([string[]]$unixRels) {
    $id = [guid]::NewGuid().ToString("N")
    $list = Join-Path $env:TEMP "yelv-pull-$id.txt"
    $tar = Join-Path $env:TEMP "yelv-pull-$id.tar"
    $utf8 = New-Object Text.UTF8Encoding $false
    [IO.File]::WriteAllLines($list, $unixRels, $utf8)
    & adb push $list /data/local/tmp/yelv-pull.txt | Out-Null
    Remove-Item $list -Force -ErrorAction SilentlyContinue
    if ($LASTEXITCODE -ne 0) { return $false }
    $ok = Receive-AdbTar $tar
    & adb shell "rm -f /data/local/tmp/yelv-pull.txt" | Out-Null
    if ($ok) { $ok = Expand-TarHere $tar $pc }
    Remove-Item $tar -Force -ErrorAction SilentlyContinue
    return $ok
}

function Push-FilesBatch([string[]]$nativeRels) {
    $id = [guid]::NewGuid().ToString("N")
    $list = Join-Path $env:TEMP "yelv-push-$id.txt"
    $tar = Join-Path $env:TEMP "yelv-push-$id.tar"
    $unix = foreach ($r in $nativeRels) { $r.Replace('\', '/') }
    [IO.File]::WriteAllLines($list, [string[]]$unix, [Text.Encoding]::Default)
    & tar.exe -cf $tar -C $pc -T $list
    $packed = ($LASTEXITCODE -eq 0)
    Remove-Item $list -Force -ErrorAction SilentlyContinue
    if (-not $packed) {
        Remove-Item $tar -Force -ErrorAction SilentlyContinue
        return $false
    }
    $pushed = Adb-Retry @("push", $tar, "/data/local/tmp/yelv-batch.tar")
    $extracted = $false
    if ($pushed) {
        $extracted = Adb-Retry @("shell", "tar -xf /data/local/tmp/yelv-batch.tar -C '$phone' && rm -f /data/local/tmp/yelv-batch.tar")
    }
    Remove-Item $tar -Force -ErrorAction SilentlyContinue
    return ($pushed -and $extracted)
}

function Move-HashInfo($info, [string]$csvPath) {
    if (-not (Test-Path -LiteralPath $csvPath)) { return }
    foreach ($row in @(Import-Csv -LiteralPath $csvPath)) {
        $from = "$($row.From)".Replace('\', '/')
        $to = "$($row.To)".Replace('\', '/')
        if ($from -eq $to -or -not $info.ContainsKey($from)) { continue }
        if (-not $info.ContainsKey($to)) { $info[$to] = $info[$from] }
        $info.Remove($from)
    }
}

# ==================== 已移除文件清单（scripts/removed-files.txt） ====================
# 普通同步是「两端缺什么补什么」：只删电脑或只删手机，都会被另一边补回来。
# 曲库整理时移走的文件记在 removed-files.txt 里，同步一开始先把两端都删掉再比对清单；
# 整轮同步成功后删除清单，中途失败则保留，下次重试（rm -f 幂等）。
$removedList = Join-Path $PSScriptRoot "removed-files.txt"
$removedEntries = @()
$removedHash = ""
if (Test-Path -LiteralPath $removedList -PathType Leaf) {
    $removedHash = (Get-FileHash -LiteralPath $removedList -Algorithm SHA256).Hash
    foreach ($line in (Get-Content -LiteralPath $removedList -Encoding UTF8)) {
        $entry = "$line".Trim()
        if ($entry.Length -eq 0 -or $entry.StartsWith("#")) { continue }
        $rel = $entry.Replace("\", "/")
        $segments = $rel -split "/"
        if ($rel.StartsWith("/") -or $rel -match '^[A-Za-z]:' -or @($segments | Where-Object { $_ -eq "" -or $_ -eq "." -or $_ -eq ".." }).Count -gt 0) {
            throw "removed-files.txt 中的路径不合法（必须是 MusicFile 下的相对路径）：$entry"
        }
        $removedEntries += $rel
    }
}

# 两端在不喜欢列表里「删除全部」时，把相对路径写进 MusicFile/.yelv-sync/removed.txt。
# 电脑写电脑的，手机写手机的；这里合并后再从两端一起删掉。
function Add-RemovalFile([string]$text) {
    if ([string]::IsNullOrWhiteSpace($text)) { return }
    foreach ($line in ($text -split "\r?\n")) {
        $entry = "$line".Trim()
        if ($entry.Length -eq 0 -or $entry.StartsWith("#")) { continue }
        $rel = $entry.Replace("\", "/")
        $segments = $rel -split "/"
        if ($rel.StartsWith("/") -or $rel -match '^[A-Za-z]:' -or @($segments | Where-Object { $_ -eq "" -or $_ -eq "." -or $_ -eq ".." }).Count -gt 0) {
            throw "removed.txt 中的路径不合法（必须是 MusicFile 下的相对路径）：$entry"
        }
        if ($script:removedEntries -notcontains $rel) { $script:removedEntries += $rel }
    }
}
$removalSnapshots = @()
$pcRemovedFile = Join-Path $pc ".yelv-sync\removed.txt"
if (Test-Path -LiteralPath $pcRemovedFile -PathType Leaf) {
    $pcRemovedText = [IO.File]::ReadAllText($pcRemovedFile)
    Add-RemovalFile $pcRemovedText
    $removalSnapshots += @{ Kind = "pc"; Path = $pcRemovedFile; Text = $pcRemovedText }
}
$phoneRemovedLocal = Join-Path ([IO.Path]::GetTempPath()) ("yelv-phone-removed-" + [Guid]::NewGuid().ToString("N") + ".txt")
$phoneRemovedCode = Adb-Quiet @("pull", "$phone/.yelv-sync/removed.txt", $phoneRemovedLocal)
if ($phoneRemovedCode -eq 0 -and (Test-Path -LiteralPath $phoneRemovedLocal -PathType Leaf)) {
    $phoneRemovedText = [IO.File]::ReadAllText($phoneRemovedLocal)
    Add-RemovalFile $phoneRemovedText
    $removalSnapshots += @{ Kind = "phone"; Path = $phoneRemovedLocal; Text = $phoneRemovedText }
}

if ($removedEntries.Count) {
    Write-Host ("按 removed-files.txt 清理两端已移除文件（{0} 项）..." -f $removedEntries.Count)
    foreach ($rel in $removedEntries) {
        $localPath = Join-Path $pc $rel
        if (Test-Path -LiteralPath $localPath -PathType Leaf) {
            try {
                Remove-Item -LiteralPath $localPath -Force
            } catch {
                throw "删除电脑上的 $rel 失败：$($_.Exception.Message)"
            }
        }
        # 手机端用单引号包住完整路径（含空格/中文/全角符号）；文件名里的单引号按 POSIX 规则转义。
        $remotePath = "$phone/$rel"
        $quoted = "'" + $remotePath.Replace("'", "'\''") + "'"
        if (-not (Adb-Retry @("shell", "rm -f -- $quoted"))) {
            throw "删除手机上的 $rel 失败（removed-files.txt 已保留，下次同步会重试）。"
        }
        Write-Host ("  已清理：{0}" -f $rel)
    }
}

Write-Host "比对两端内容（未改动的文件沿用上次校验）..."
$serialLine = adb devices | Select-String "\tdevice$" | Select-Object -First 1
$serial = "device"
if ($serialLine) { $serial = (($serialLine.Line -split "\s+")[0] -replace '[^A-Za-z0-9._-]', '_') }
$indexDir = Join-Path $pc ".yelv-sync"
$pcIndex = Join-Path $indexDir "pc.tsv"
$phoneIndex = Join-Path $indexDir ("phone-" + $serial + ".tsv")
$pcSide = Build-PcSide $pc (Read-Index $pcIndex)
$phoneSide = Build-PhoneSide $phone (Read-Index $phoneIndex)
$phoneMap = $phoneSide.Map
$pcMap = $pcSide.Map
$onlyPhone = @($phoneMap.Keys | Where-Object { -not $pcMap.ContainsKey($_) })
$onlyPc = @($pcMap.Keys | Where-Object { -not $phoneMap.ContainsKey($_) })

# The PC is the editing bench: its content wins. The phone only contributes files
# the PC does not have at all, so a pull can never revert a PC-side edit.
# Names are compared in NFC. Windows can store both "é" and "e + accent" as two
# files; Android keeps one of them, and pushing the other every sync just flips it.
$pcNames = New-OrdMap
$pcNameCount = New-OrdMap
foreach ($k in $pcMap.Keys) {
    $name = Norm-Name (($k -split '\|', 2)[0])
    $pcNames[$name] = $true
    $pcNameCount[$name] = 1 + [int]$pcNameCount[$name]
}
$phoneNames = New-OrdMap
foreach ($k in $phoneMap.Keys) { $phoneNames[(Norm-Name (($k -split '\|', 2)[0]))] = $true }
$pull = @($onlyPhone | Where-Object { -not $pcNames.ContainsKey((Norm-Name (($_ -split '\|', 2)[0]))) })
$push = @($onlyPc | Where-Object {
    $name = Norm-Name (($_ -split '\|', 2)[0])
    -not ($pcNameCount[$name] -gt 1 -and $phoneNames.ContainsKey($name))
})
Write-Host ("手机 {0} 个文件，电脑 {1} 个文件；从手机补 {2}，补到手机 {3}" -f `
    $phoneMap.Count, $pcMap.Count, $pull.Count, $push.Count)

$phoneChanged = $removedEntries.Count -gt 0
if ($pull.Count) {
    Write-Host ("从手机补 {0} 个电脑没有的文件..." -f $pull.Count)
    $pullRels = @($pull | ForEach-Object { $phoneMap[$_] })
    $batched = $false
    if ($pullRels.Count -ge 2) { $batched = Pull-FilesBatch $pullRels }
    if (-not $batched) {
        foreach ($rel in $pullRels) {
            $dest = Join-Path $pc $rel
            New-Item -ItemType Directory -Force -Path (Split-Path -Parent $dest) | Out-Null
            if (-not (Adb-Retry @("pull", "$phone/$rel", "$dest"))) { throw "从手机拉取失败：$rel" }
        }
    }
    foreach ($k in $pull) {
        $rel = $phoneMap[$k]
        $hash = ($k -split '\|', 2)[1]
        $dest = Join-Path $pc $rel
        if (-not (Test-Path -LiteralPath $dest)) { throw "从手机拉取后找不到：$rel" }
        $pcSide.Info[$rel.Replace('\', '/')] = @{ Hash = $hash; Size = [int64](Get-Item -LiteralPath $dest).Length }
    }
}

Write-Host "统一电脑目录结构..."
$moveMap = Join-Path $env:TEMP "musicfile-movemap.csv"
& (Join-Path $PSScriptRoot "reorganize-music.ps1") -Root $pc -MapPath $moveMap | Out-Null
Move-HashInfo $pcSide.Info $moveMap

$deviceScript = Join-Path $PSScriptRoot "device-migrate.sh"
if (-not (Test-LayoutClean $phoneSide.Rels)) {
    if (Test-Path $deviceScript) {
        Write-Host "在手机上做同样的位移..."
        adb push $deviceScript "/data/local/tmp/device-migrate.sh" | Out-Null
        adb shell "sh /data/local/tmp/device-migrate.sh $phone"
        adb shell "rm -f /data/local/tmp/device-migrate.sh" | Out-Null
        $phoneChanged = $true
    }
} else {
    Write-Host "手机目录已是统一结构，跳过整理。"
}

if ($push.Count) {
    Write-Host ("补到手机 {0} 个文件..." -f $push.Count)
    $pushRels = @($push | ForEach-Object { $pcMap[$_] })
    $batched = $false
    if ($pushRels.Count -ge 2) { $batched = Push-FilesBatch $pushRels }
    if (-not $batched) {
        foreach ($rel in $pushRels) {
            $remote = $rel.Replace([IO.Path]::DirectorySeparatorChar, '/')
            if (-not (Adb-Retry @("push", (Join-Path $pc $rel), "$phone/$remote"))) { throw "推送到手机失败：$remote" }
        }
    }
    foreach ($k in $push) {
        $rel = $pcMap[$k].Replace([IO.Path]::DirectorySeparatorChar, '/')
        $hash = ($k -split '\|', 2)[1]
        $local = Join-Path $pc $pcMap[$k]
        $phoneSide.Info[$rel] = @{ Hash = $hash; Size = [int64](Get-Item -LiteralPath $local).Length }
    }
    $phoneChanged = $true
} else {
    Write-Host "两端内容一致，跳过重复传输。"
}

Save-Cache $pcIndex $pcSide.Info (Get-PcFiles $pc)
Save-Cache $phoneIndex $phoneSide.Info (Get-PhoneFiles $phone)

# ==================== 共享用户数据（MusicFile/user/<user>/profile.json） ====================
# 两端各有自己的 profile.json，先拉到临时目录、逐用户合并（每条取时间戳新的），
# 再写回电脑并推回手机。user/ 不参与上面的音频/边车单向同步。

function Files-Equal([byte[]]$a, [byte[]]$b) {
    if ($null -eq $a -or $null -eq $b) { return $false }
    if ($a.Length -ne $b.Length) { return $false }
    for ($i = 0; $i -lt $a.Length; $i++) { if ($a[$i] -ne $b[$i]) { return $false } }
    return $true
}

function Sync-UserProfiles {
    $pcUser = Join-Path $pc "user"
    $phoneUser = "$phone/user"
    New-Item -ItemType Directory -Force -Path $pcUser | Out-Null
    $python = Find-Python
    $mergeScript = Join-Path $PSScriptRoot "merge-user-profile.py"
    if (-not (Test-Path -LiteralPath $mergeScript)) { throw "找不到合并脚本：$mergeScript" }

    $tmp = Join-Path ([IO.Path]::GetTempPath()) ("yelv-user-" + [Guid]::NewGuid().ToString("N"))
    New-Item -ItemType Directory -Force -Path $tmp | Out-Null
    try {
        $hasPhoneUser = (adb shell "test -d $phoneUser && echo yes" 2>$null) -match "yes"
        if ($hasPhoneUser) {
            Write-Host "拉取手机用户数据..."
            # 整目录 pull 会让 adb 用本地码页转换远端中文名（Illegal byte sequence），
            # 所以先拿 UTF-8 清单，再逐文件 pull 到显式本地路径。
            $remoteFiles = @(adb shell "find $phoneUser -type f" 2>$null | ForEach-Object { "$_".Trim() } | Where-Object { $_.StartsWith($phoneUser) })
            $i = 0
            foreach ($rf in $remoteFiles) {
                $rel = $rf.Substring($phoneUser.Length + 1)
                $dest = Join-Path $tmp $rel
                New-Item -ItemType Directory -Force -Path (Split-Path -Parent $dest) | Out-Null
                $staging = Join-Path $tmp ("pull-" + $i + ".bin")
                $i++
                if (-not (Adb-Retry @("pull", "$rf", "$staging"))) { throw "从手机拉取用户数据失败：$rel" }
                Move-Item -LiteralPath $staging -Destination $dest -Force
            }
        }
        adb shell "mkdir -p $phoneUser" | Out-Null

        # 两端出现过的用户（目录名即用户 ID；为空时是 default）
        $users = @{}
        foreach ($dir in (Get-ChildItem -LiteralPath $pcUser -Directory -ErrorAction SilentlyContinue)) {
            $users[$dir.Name] = $true
        }
        foreach ($dir in (Get-ChildItem -LiteralPath $tmp -Directory -ErrorAction SilentlyContinue)) {
            if ($dir.Name -like "yelv-*") { continue }
            $users[$dir.Name] = $true
        }

        $pcWrites = 0
        $pushWrites = 0
        foreach ($user in ($users.Keys | Sort-Object)) {
            $pcProfile = Join-Path (Join-Path $pcUser $user) "profile.json"
            $phoneProfile = Join-Path (Join-Path $tmp $user) "profile.json"
            $hadPc = Test-Path -LiteralPath $pcProfile
            $hadPhone = Test-Path -LiteralPath $phoneProfile
            if (-not $hadPc -and -not $hadPhone) { continue }
            New-Item -ItemType Directory -Force -Path (Join-Path $pcUser $user) | Out-Null
            New-Item -ItemType Directory -Force -Path (Join-Path $tmp $user) | Out-Null

            $mergedFile = Join-Path (Join-Path $tmp $user) "merged-profile.json"
            # --prune-missing：合并后清掉 key 指向的本地文件已不存在的收藏/历史/歌单歌曲条目。
            $callArgs = @($python.Prefix) + @($mergeScript, $pcProfile, $phoneProfile, "--out", $mergedFile, "--prune-missing", $pc)
            & $python.Exe @callArgs
            if ($LASTEXITCODE -ne 0) { throw "合并用户「$user」的数据失败（python 退出码 $LASTEXITCODE）。" }
            $merged = [IO.File]::ReadAllBytes($mergedFile)

            $writePc = $true
            if ($hadPc) { $writePc = -not (Files-Equal ([IO.File]::ReadAllBytes($pcProfile)) $merged) }
            if ($writePc) {
                # 原子替换，避免桌面应用读取时拿到半截 JSON。
                $tempPc = $pcProfile + ".sync-tmp"
                [IO.File]::WriteAllBytes($tempPc, $merged)
                Move-Item -LiteralPath $tempPc -Destination $pcProfile -Force
                $pcWrites++
            }

            $writePhone = $true
            if ($hadPhone) { $writePhone = -not (Files-Equal ([IO.File]::ReadAllBytes($phoneProfile)) $merged) }
            if ($writePhone) {
                $tempPush = Join-Path (Join-Path $tmp $user) "merged-profile.push.json"
                [IO.File]::WriteAllBytes($tempPush, $merged)
                adb shell "mkdir -p $phoneUser/$user" | Out-Null
                if (-not (Adb-Retry @("push", $tempPush, "$phoneUser/$user/profile.json"))) { throw "推送用户「$user」的数据失败。" }
                $pushWrites++
            }

            if ($writePc -or $writePhone) {
                Write-Host ("用户「{0}」数据已合并（电脑{1}，手机{2}）" -f $user,
                    ($(if ($writePc) { "写入" } else { "未变" })),
                    ($(if ($writePhone) { "推送" } else { "未变" })))
            } else {
                Write-Host ("用户「{0}」数据两端一致。" -f $user)
            }
        }
        Write-Host ("共享用户数据同步完成（电脑更新 {0} 个，手机更新 {1} 个）。" -f $pcWrites, $pushWrites)
    }
    finally {
        Remove-Item -LiteralPath $tmp -Recurse -Force -ErrorAction SilentlyContinue
    }
}

Sync-UserProfiles

if ($phoneChanged) {
    Write-Host "手机文件有变化，重新扫描媒体库..."
    adb shell "content call --uri content://media --method scan_volume --arg external_primary" | Out-Null
} else {
    Write-Host "手机文件没有变化，跳过媒体库扫描。"
}

# 走到这里说明文件补全、reorganize 与用户数据合并写回都已成功，移除清单才作废；
# 中途任何一步失败都会保留它，下次同步重新执行（删除与 rm -f 都是幂等的）。
foreach ($snap in $removalSnapshots) {
    if ($snap.Kind -eq "pc") {
        if ((Test-Path -LiteralPath $snap.Path) -and ([IO.File]::ReadAllText($snap.Path) -eq $snap.Text)) {
            Remove-Item -LiteralPath $snap.Path -Force
            Write-Host "电脑上的删除清单已处理完毕。"
        } else {
            Write-Host "电脑上的删除清单在同步期间有新增，已保留，下次同步再处理。"
        }
    } else {
        $nowPath = Join-Path ([IO.Path]::GetTempPath()) ("yelv-phone-removed-now-" + [Guid]::NewGuid().ToString("N") + ".txt")
        $nowCode = Adb-Quiet @("pull", "$phone/.yelv-sync/removed.txt", $nowPath)
        $unchanged = $nowCode -eq 0 -and (Test-Path -LiteralPath $nowPath) -and ([IO.File]::ReadAllText($nowPath) -eq $snap.Text)
        Remove-Item -LiteralPath $snap.Path, $nowPath -Force -ErrorAction SilentlyContinue
        if ($unchanged) {
            adb shell "rm -f '$phone/.yelv-sync/removed.txt'" | Out-Null
            Write-Host "手机上的删除清单已处理完毕。"
        } else {
            Write-Host "手机上的删除清单在同步期间有新增，已保留，下次同步再处理。"
        }
    }
}

if ($removedEntries.Count -and (Test-Path -LiteralPath $removedList -PathType Leaf)) {
    $currentHash = (Get-FileHash -LiteralPath $removedList -Algorithm SHA256).Hash
    if ($currentHash -eq $removedHash) {
        Remove-Item -LiteralPath $removedList -Force
        Write-Host ("removed-files.txt 已处理完毕并删除（{0} 项）。" -f $removedEntries.Count)
    } else {
        # 同步期间有人往清单里加了新条目：保留文件，避免把这些新条目一起丢掉。
        Write-Host "removed-files.txt 在同步期间被改动，已保留当前内容，下次同步再处理。"
    }
}

if ($phoneChanged) { Write-Host "同步完成。手机媒体库已重新扫描。" }
else { Write-Host "同步完成。" }
Write-Host "手机路径：$phone ；电脑路径：$pc"
