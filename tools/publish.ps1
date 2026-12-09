<#
  NotiBridge 一键发布
  ------------------------------------------------------------
  解决的问题：解压/上传工具经常把 .github 这种点开头的目录丢掉，
  导致 GitHub 上的 Actions 里看不到工作流。
  这个脚本每次都会从 tools/workflow-build-apk.yml 重新生成它，
  然后提交并推送。

  用法（在工程根目录执行）：
      powershell -ExecutionPolicy Bypass -File tools\publish.ps1
      powershell -ExecutionPolicy Bypass -File tools\publish.ps1 -Message "fix: xxx"
      powershell -ExecutionPolicy Bypass -File tools\publish.ps1 -NoPush
#>
param(
    [string]$Message = "update",
    [switch]$NoPush
)

$ErrorActionPreference = "Stop"

# 工程根目录 = 本脚本所在目录的上一级
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

$stamp = Get-Date -Format "yyyy-MM-dd HH:mm"
if ($Message -eq "update") { $Message = "update $stamp" }

Write-Host "[1/3] 还原 .github/workflows/build-apk.yml" -ForegroundColor Cyan
$template = Join-Path $PSScriptRoot "workflow-build-apk.yml"
if (-not (Test-Path $template)) {
    Write-Host "  模板丢失：$template" -ForegroundColor Red
    exit 1
}
$wfDir = Join-Path $root ".github\workflows"
New-Item -ItemType Directory -Path $wfDir -Force | Out-Null
Copy-Item $template (Join-Path $wfDir "build-apk.yml") -Force
Write-Host "  已写入 .github\workflows\build-apk.yml"

Write-Host "[2/3] 检查工程完整性" -ForegroundColor Cyan
$required = @(
    "settings.gradle",
    "build.gradle",
    "app\build.gradle",
    "app\src\main\AndroidManifest.xml"
)
$missing = @()
foreach ($file in $required) {
    if (-not (Test-Path (Join-Path $root $file))) { $missing += $file }
}
if ($missing.Count -gt 0) {
    Write-Host "  缺少以下文件，先确认解压的是不是最新包：" -ForegroundColor Red
    $missing | ForEach-Object { Write-Host "    $_" }
    exit 1
}
Write-Host "  工程文件齐全"

if (-not (Test-Path (Join-Path $root ".git"))) {
    Write-Host "[3/3] 当前目录还不是 git 仓库，先做一次初始化：" -ForegroundColor Yellow
    Write-Host "    git init"
    Write-Host "    git add ."
    Write-Host "    git commit -m init"
    Write-Host "    git branch -M main"
    Write-Host "    git remote add origin https://github.com/<用户名>/<仓库名>.git"
    Write-Host "    git push -u origin main"
    Write-Host ""
    Write-Host "  初始化完成后，再运行本脚本即可。"
    exit 0
}

Write-Host "[3/3] 提交并推送" -ForegroundColor Cyan
git add .
$changes = git status --porcelain
if (-not $changes) {
    Write-Host "  没有需要提交的改动"
} else {
    git commit -m $Message | Out-Host
}

if ($NoPush) {
    Write-Host "  已跳过推送（-NoPush）"
    exit 0
}

git push
if ($LASTEXITCODE -ne 0) {
    Write-Host "  推送失败：检查网络，或先执行 git pull 合并远端改动" -ForegroundColor Red
    exit 1
}

Write-Host ""
Write-Host "推送完成。去仓库的 Actions 页看构建进度，" -ForegroundColor Green
Write-Host "完成后在 Artifacts 里下载 notibridge-apk。" -ForegroundColor Green
