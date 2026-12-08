# 每次啟動伺服器前自動執行：下載最新插件與材質包，並把材質包設定寫進 server.properties。
# 由 start.bat 呼叫。任何一步失敗都只會警告，伺服器仍會用現有版本啟動。
$ErrorActionPreference = "Continue"
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$ProgressPreference = "SilentlyContinue"
$base = "https://github.com/bmotional/magic-survival/releases/download/latest"
$here = (Get-Location).Path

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
