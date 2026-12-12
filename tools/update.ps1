# 每次啟動伺服器前自動執行：先備份世界，再下載最新插件與材質包，並把材質包設定寫進 server.properties。
# 由 start.bat 呼叫。任何一步失敗都只會警告，伺服器仍會用現有版本啟動。
$ErrorActionPreference = "Continue"
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$ProgressPreference = "SilentlyContinue"
$base = "https://github.com/bmotional/magic-survival/releases/download/latest"
$here = (Get-Location).Path

# 0. 開服前備份（2026-12-13 定案）：在下載新外掛之前先備一份，新版出錯時可以退回。
#    內容：世界資料夾（server.properties 的 level-name 開頭的資料夾、外掛建的 ms_ 世界）＋ plugins\MagicSurvival。
#    存到 backups\，和伺服器開著時每 6 小時的自動備份共用，只留最新 10 份。失敗只警告，不擋開服。
$keepBackups = 10
try {
    $level = "world"
    $propsFile = Join-Path $here "server.properties"
    if (Test-Path $propsFile) {
        foreach ($ln in (Get-Content $propsFile -Encoding UTF8)) {
            if ($ln -match "^level-name=(.+)$") { $level = $Matches[1].Trim() }
        }
    }
    $sources = @()
    foreach ($d in (Get-ChildItem -Path $here -Directory -ErrorAction SilentlyContinue)) {
        if ($d.Name -eq $level -or $d.Name.StartsWith($level + "_") -or $d.Name.StartsWith("ms_")) { $sources += $d.FullName }
    }
    $pluginData = Join-Path $here "plugins\MagicSurvival"
    $hasWorld = $sources.Count -gt 0
    if (Test-Path $pluginData) { $sources += $pluginData }
    if (-not $hasWorld) {
        Write-Host "[備份] 還沒有世界，跳過開服前備份。" -ForegroundColor DarkGray
    } else {
        Write-Host "[備份] 開服前備份中，世界越大越久，請稍候..." -ForegroundColor Cyan
        Add-Type -AssemblyName System.IO.Compression
        Add-Type -AssemblyName System.IO.Compression.FileSystem
        $bdir = Join-Path $here "backups"
        New-Item -ItemType Directory -Force -Path $bdir | Out-Null
        $name = (Get-Date -Format "yyyy-MM-dd_HH-mm") + "_start.zip"
        $part = Join-Path $bdir ($name + ".part")
        if (Test-Path $part) { Remove-Item -Force $part }
        $zip = [System.IO.Compression.ZipFile]::Open($part, [System.IO.Compression.ZipArchiveMode]::Create)
        $skipped = 0
        try {
            foreach ($src in $sources) {
                foreach ($f in (Get-ChildItem -Path $src -Recurse -File -Force -ErrorAction SilentlyContinue)) {
                    if ($f.Name -eq "session.lock") { continue }
                    $entry = $f.FullName.Substring($here.Length).TrimStart('\', '/').Replace('\', '/')
                    try {
                        [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $f.FullName, $entry, [System.IO.Compression.CompressionLevel]::Fastest) | Out-Null
                    } catch { $skipped++ }
                }
            }
        } finally { $zip.Dispose() }
        Move-Item -Force $part (Join-Path $bdir $name)
        $mb = [math]::Round((Get-Item (Join-Path $bdir $name)).Length / 1MB, 1)
        Write-Host "[備份] 完成：backups\$name（$mb MB）" -ForegroundColor Green
        if ($skipped -gt 0) { Write-Host "[備份] 有 $skipped 個檔案讀不到，已跳過。" -ForegroundColor Yellow }
        $old = Get-ChildItem -Path $bdir -Filter "*.zip" | Sort-Object Name -Descending | Select-Object -Skip $keepBackups
        foreach ($o in $old) { Remove-Item -Force $o.FullName -ErrorAction SilentlyContinue }
    }
} catch {
    Write-Host "[備份] 開服前備份失敗，照常開服。($($_.Exception.Message))" -ForegroundColor Yellow
}

Write-Host "[更新] 檢查最新版本..." -ForegroundColor Cyan

# 1. 插件
try {
    New-Item -ItemType Directory -Force -Path (Join-Path $here "plugins") | Out-Null
    $tmp = Join-Path $here "plugins\MagicSurvival.jar.new"
    Invoke-WebRequest -Uri "$base/MagicSurvival.jar" -OutFile $tmp
    Move-Item -Force $tmp (Join-Path $here "plugins\MagicSurvival.jar")
    Write-Host "[更新] 插件已更新。" -ForegroundColor Green
} catch {
    Write-Host "[更新] 插件下載失敗，使用現有版本。($($_.Exception.Message))" -ForegroundColor Yellow
}

# 2. 材質包雜湊值，寫進 server.properties
try {
    $sha = (Invoke-WebRequest -Uri "$base/resourcepack.sha1" -UseBasicParsing).Content
    if ($sha -is [byte[]]) { $sha = [System.Text.Encoding]::ASCII.GetString($sha) }
    $sha = ($sha.Trim()).ToLower()
    if ($sha -notmatch "^[0-9a-f]{40}$") { throw "雜湊值格式不正確" }
    $propsPath = Join-Path $here "server.properties"
    $lines = @()
    if (Test-Path $propsPath) { $lines = Get-Content $propsPath -Encoding UTF8 }
    $want = [ordered]@{
        "resource-pack"         = "$base/resourcepack.zip"
        "resource-pack-sha1"    = $sha
        "require-resource-pack" = "true"
    }
    foreach ($k in $want.Keys) {
        $found = $false
        for ($i = 0; $i -lt $lines.Count; $i++) {
            if ($lines[$i] -match ("^" + [regex]::Escape($k) + "=")) {
                $lines[$i] = "$k=" + $want[$k]
                $found = $true
            }
        }
        if (-not $found) { $lines += "$k=" + $want[$k] }
    }
    [System.IO.File]::WriteAllLines($propsPath, $lines, (New-Object System.Text.UTF8Encoding($false)))
    Write-Host "[更新] 材質包設定已更新。" -ForegroundColor Green
} catch {
    Write-Host "[更新] 材質包設定失敗，沿用現有設定。($($_.Exception.Message))" -ForegroundColor Yellow
}
