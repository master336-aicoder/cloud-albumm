<#
.SYNOPSIS
  桌面端开发模式：同时启动后端(8080) + Vite(5173) + Tauri 窗口。
.NOTES
  若只需连接远程实例，可加 -SkipServer；单机模式调试时 Tauri 会自动拉起 sidecar。
#>
param(
    [switch]$SkipServer,
    [switch]$SkipInstall
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

. "$PSScriptRoot/lib/map-pack-probe.ps1"
. "$PSScriptRoot/lib/maven-env.ps1"
Write-MapPackSummary -Summary (Get-MapPackSummary -Root $root)

if (-not $env:JAVA_HOME) {
    $env:JAVA_HOME = 'D:\Programs\Java\jdk-21'
}
if (-not (Get-Command cargo -ErrorAction SilentlyContinue)) {
    $env:PATH = 'D:\Programs\cargo\bin;' + $env:PATH
}

$jobs = @()

if (-not $SkipServer) {
    Write-Host '启动后端（dev profile，H2 内存库）…' -ForegroundColor Cyan
    Set-MavenRepoEnv
$mvnArgs = @('-f', "$root\server\pom.xml", 'spring-boot:run', '-Dspring-boot.run.profiles=dev')
    $server = Start-Process -FilePath "$root\server\mvnw.cmd" `
        -ArgumentList $mvnArgs `
        -WorkingDirectory $root -PassThru -WindowStyle Minimized
    $jobs += $server
    Start-Sleep -Seconds 8
}

if (-not $SkipInstall) {
    npm --prefix web install --no-audit --no-fund
    npm --prefix desktop install --no-audit --no-fund
}

try {
    npm --prefix desktop run dev
}
finally {
    foreach ($job in $jobs) {
        if ($job -and -not $job.HasExited) { Stop-Process -Id $job.Id -Force -ErrorAction SilentlyContinue }
    }
}