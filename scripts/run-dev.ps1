$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent
Set-Location $root

. "$PSScriptRoot/lib/map-pack-probe.ps1"
. "$PSScriptRoot/lib/maven-env.ps1"
Write-MapPackSummary -Summary (Get-MapPackSummary -Root $root)

if (-not (Test-Path "web/node_modules")) {
    Write-Host "安装前端依赖..." -ForegroundColor Cyan
    npm --prefix web install --no-audit --no-fund
    if ($LASTEXITCODE -ne 0) { throw "npm install 失败" }
}

if (-not (Test-Path "data/sample-photos/DEMO_0001.jpg")) {
    Write-Host "生成演示图片..." -ForegroundColor Cyan
    & "$PSScriptRoot/demo-seed.ps1" -Count 24 -Out "data/sample-photos"
}

Write-Host "启动后端 http://localhost:8080 ..." -ForegroundColor Cyan
Set-MavenRepoEnv
$backendCmd = "Set-Location '$root'; & '$root\server\mvnw.cmd' -f '$root\server\pom.xml' spring-boot:run '-Dspring-boot.run.profiles=dev' '-Dspring-boot.run.jvmArguments=-Djavax.net.ssl.trustStoreType=WINDOWS-ROOT'"
Start-Process powershell -ArgumentList @(
    "-NoExit",
    "-Command",
    $backendCmd
)

Write-Host "启动前端 http://localhost:5173 ..." -ForegroundColor Cyan
Start-Process powershell -ArgumentList @(
    "-NoExit",
    "-Command",
    "Set-Location '$root\web'; npm run dev"
)

Write-Host ""
Write-Host "后端: http://localhost:8080" -ForegroundColor Green
Write-Host "前端: http://localhost:5173" -ForegroundColor Green
Write-Host "默认账号: admin / CloudAlbum@2026" -ForegroundColor Green
Write-Host "Swagger: http://localhost:8080/swagger-ui.html" -ForegroundColor Green