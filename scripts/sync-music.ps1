# Keeps the PC library and the phone library in one shared shape:
# MusicFile/music + MusicFile/{lyrics,covers,artists,info,playlists}.
# Compares content first, so an already-matching library is only reshuffled, not
# copied twice over USB. Anything missing on either side is filled in both ways.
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

function Phone-Manifest([string]$root) {
    $map = @{}
    foreach ($line in (adb shell "find $root -type f -exec md5sum {} +" 2>$null)) {
        $t = "$line".Trim()
        if ($t.Length -lt 34) { continue }
        $hash = $t.Substring(0, 32).ToLower()
        # Empty files carry nothing to sync; the reshuffle drops them.
        if ($hash -eq 'd41d8cd98f00b204e9800998ecf8427e') { continue }
        $path = $t.Substring(32).Trim()
        if (-not $path.StartsWith($root)) { continue }
        $rel = $path.Substring($root.Length + 1)
        # 共享用户数据走专门的合并流程（Sync-UserProfiles），不能当普通内容单向覆盖。
        if ($rel -match '^user/') { continue }
        $map[($path.Substring($path.LastIndexOf('/') + 1) + "|" + $hash)] = $rel
    }
    return $map
}

function Pc-Manifest([string]$root) {
    $map = @{}
    Get-ChildItem -LiteralPath $root -Recurse -File | Where-Object { $_.Length -gt 0 } | ForEach-Object {
        $rel = $_.FullName.Substring($root.Length + 1)
        if ($rel -match '^user[\\/]') { return }
        $h = (Get-FileHash -LiteralPath $_.FullName -Algorithm MD5).Hash.ToLower()
        $map[($_.Name + "|" + $h)] = $rel
    }
    return $map
}

Write-Host "比对两端内容..."
$phoneMap = Phone-Manifest $phone
$pcMap = Pc-Manifest $pc
$onlyPhone = @($phoneMap.Keys | Where-Object { -not $pcMap.ContainsKey($_) })
$onlyPc = @($pcMap.Keys | Where-Object { -not $phoneMap.ContainsKey($_) })
Write-Host ("手机 {0} 个文件，电脑 {1} 个文件；手机独有 {2}，电脑独有 {3}" -f `
    $phoneMap.Count, $pcMap.Count, $onlyPhone.Count, $onlyPc.Count)

# The PC is the editing bench: its content wins. The phone only contributes files
# the PC does not have at all, so a pull can never revert a PC-side edit.
$pcNames = @{}
foreach ($k in $pcMap.Keys) { $pcNames[($k -split '\|')[0]] = $true }
$pull = @($onlyPhone | Where-Object { -not $pcNames.ContainsKey(($_ -split '\|')[0]) })
$push = @($onlyPc)

if ($pull.Count) {
    Write-Host ("从手机补 {0} 个电脑没有的文件..." -f $pull.Count)
    foreach ($k in $pull) {
        $rel = $phoneMap[$k]
        $dest = Join-Path $pc $rel
        New-Item -ItemType Directory -Force -Path (Split-Path -Parent $dest) | Out-Null
        if (-not (Adb-Retry @("pull", "$phone/$rel", "$dest"))) { throw "从手机拉取失败：$rel" }
    }
}

Write-Host "统一电脑目录结构..."
& (Join-Path $PSScriptRoot "reorganize-music.ps1") -Root $pc | Out-Null

$deviceScript = Join-Path $PSScriptRoot "device-migrate.sh"
if (Test-Path $deviceScript) {
    Write-Host "在手机上做同样的位移..."
    adb push $deviceScript "/data/local/tmp/device-migrate.sh" | Out-Null
    adb shell "sh /data/local/tmp/device-migrate.sh $phone"
    adb shell "rm -f /data/local/tmp/device-migrate.sh" | Out-Null
}

if ($push.Count) {
    Write-Host ("补到手机 {0} 个文件..." -f $push.Count)
    foreach ($k in $push) {
        $rel = $pcMap[$k]
        $remote = $rel.Replace([IO.Path]::DirectorySeparatorChar, '/')
        if (-not (Adb-Retry @("push", (Join-Path $pc $rel), "$phone/$remote"))) { throw "推送到手机失败：$remote" }
    }
} else {
    Write-Host "两端内容一致，跳过重复传输。"
}

# ==================== 共享用户数据（MusicFile/user/<user>/profile.json） ====================
# 两端各有自己的 profile.json，先拉到临时目录、逐用户合并（每条取时间戳新的），
# 再写回电脑并推回手机。user/ 不参与上面的音频/边车单向同步。

function Files-Equal([byte[]]$a, [byte[]]$b) {
    if ($null -eq $a -or $null -eq $b) { return $false }
    if ($a.Length -ne $b.Length) { return $false }
    for ($i = 0; $i -lt $a.Length; $i++) { if ($a[$i] -ne $b[$i]) { return $false } }
    return $true
}

function Find-Python {
    $python = Get-Command python -ErrorAction SilentlyContinue
    if ($null -ne $python) { return @{ Exe = $python.Source; Prefix = @() } }
    $py = Get-Command py -ErrorAction SilentlyContinue
    if ($null -ne $py) { return @{ Exe = $py.Source; Prefix = @("-3") } }
    throw "找不到 Python 3，无法合并两端用户数据。请安装 python 后再同步。"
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
            $callArgs = @($python.Prefix) + @($mergeScript, $pcProfile, $phoneProfile, "--out", $mergedFile)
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

adb shell "content call --uri content://media --method scan_volume --arg external_primary" | Out-Null
Write-Host "同步完成。手机媒体库已重新扫描。"
Write-Host "手机路径：$phone ；电脑路径：$pc"
