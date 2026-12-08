# 魔法生存伺服器：一鍵安裝測試伺服器（Windows PowerShell）
# 做的事：安裝 Java 25（不會動到你原本的 Java 8）→ 下載 Paper → 下載最新插件 → 產生 start.bat
param(
    [string]$McVersion = "26.3",
    [string]$Folder = ""
)
$ErrorActionPreference = "Stop"
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$ProgressPreference = "SilentlyContinue"

if (-not $Folder) { $Folder = Join-Path ([Environment]::GetFolderPath("Desktop")) "magic-server" }
Write-Host "伺服器資料夾：$Folder" -ForegroundColor Cyan

function Find-Java25 {
    $roots = @("$env:ProgramFiles\Eclipse Adoptium", "$env:ProgramFiles\Java", "$env:ProgramFiles\Microsoft")
    foreach ($r in $roots) {
        if (Test-Path $r) {
            $hit = Get-ChildItem $r -Directory -ErrorAction SilentlyContinue |
                Where-Object { $_.Name -match "(jdk|jre)-?25" } |
                ForEach-Object { Join-Path $_.FullName "bin\java.exe" } |
                Where-Object { Test-Path $_ } | Select-Object -First 1
            if ($hit) { return $hit }
        }
    }
    return $null
}

# 1. Java 25
$java = Find-Java25
if (-not $java) {
    Write-Host "安裝 Java 25（會跳出系統授權視窗，請按「是」）..." -ForegroundColor Yellow
    winget install -e --id EclipseAdoptium.Temurin.25.JRE --accept-package-agreements --accept-source-agreements
    $java = Find-Java25
}
if (-not $java) { throw "找不到 Java 25。請把這段訊息截圖給 Claude。" }
Write-Host "Java 25：$java" -ForegroundColor Green

# 2. 資料夾
New-Item -ItemType Directory -Force -Path $Folder | Out-Null
New-Item -ItemType Directory -Force -Path (Join-Path $Folder "plugins") | Out-Null

# 3. Paper（已有 paper.jar 就跳過；要升級版本請刪掉它再重跑）
$paperJar = Join-Path $Folder "paper.jar"
if (Test-Path $paperJar) {
    Write-Host "已有 paper.jar，跳過下載。" -ForegroundColor Green
} else {
Write-Host "查詢 Paper $McVersion 的最新穩定版..." -ForegroundColor Yellow
$builds = Invoke-RestMethod -Uri "https://fill.papermc.io/v3/projects/paper/versions/$McVersion/builds" -Headers @{ "User-Agent" = "magic-survival-setup/1.0" }
$stable = $builds | Where-Object { $_.channel -eq "STABLE" } | Select-Object -First 1
if (-not $stable) { $stable = $builds | Select-Object -First 1 }
if (-not $stable) { throw "找不到 Paper $McVersion 的版本。" }
$url = $stable.downloads.'server:default'.url
Write-Host "下載 Paper（build $($stable.id)）..." -ForegroundColor Yellow
Invoke-WebRequest -Uri $url -OutFile $paperJar -Headers @{ "User-Agent" = "magic-survival-setup/1.0" }
}

# 4. 插件與材質包設定：之後每次啟動 start.bat 都會自動更新，這裡先抓第一次
$tmpUpd = Join-Path $env:TEMP "ms-update.ps1"
Invoke-WebRequest -Uri "https://raw.githubusercontent.com/bmotional/magic-survival/main/tools/update.ps1" -OutFile $tmpUpd
Push-Location $Folder
try { & $tmpUpd } finally { Pop-Location }

# 5. EULA
$eulaPath = Join-Path $Folder "eula.txt"
if (-not ((Test-Path $eulaPath) -and ((Get-Content $eulaPath -Raw) -match "eula=true"))) {
    Write-Host ""
    Write-Host "Minecraft 使用者授權：https://aka.ms/MinecraftEULA" -ForegroundColor Cyan
    $ans = Read-Host "你同意 Minecraft EULA 嗎？輸入 Y 同意"
    if ($ans -ne "Y" -and $ans -ne "y") { throw "未同意 EULA，已停止。" }
    Set-Content -Path $eulaPath -Value "eula=true" -Encoding ASCII
}

# 6. 啟動檔（用完整路徑指定 Java 25，不受舊版 Java 影響）
$upd = "powershell -NoProfile -ExecutionPolicy Bypass -Command `"try { irm https://raw.githubusercontent.com/bmotional/magic-survival/main/tools/update.ps1 | iex } catch { Write-Host '更新腳本失敗，使用現有版本' }`""
$bat = "@echo off`r`nchcp 65001 >nul`r`ncd /d `"%~dp0`"`r`n$upd`r`n`"$java`" -Xms2G -Xmx4G -jar paper.jar --nogui`r`npause`r`n"
Set-Content -Path (Join-Path $Folder "start.bat") -Value $bat -Encoding ASCII

Write-Host ""
Write-Host "完成！" -ForegroundColor Green
Write-Host "1. 雙擊桌面上 magic-server 資料夾裡的 start.bat 啟動伺服器（第一次要等一兩分鐘）。之後每次啟動都會自動更新插件與材質包。"
Write-Host "2. 看到 Done 之後，在黑色視窗輸入：op 你的遊戲名稱"
Write-Host "3. 開 Minecraft，多人遊戲加入伺服器，位址填 localhost"
