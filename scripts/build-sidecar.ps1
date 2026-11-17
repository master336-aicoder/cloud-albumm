<#
.SYNOPSIS
  构建单机模式 sidecar：Spring Boot Jar + jlink 精简 JRE，并复制到 desktop/src-tauri/resources。
.DESCRIPTION
  产物：
    desktop/src-tauri/resources/cloudalbum-server.jar
    desktop/src-tauri/resources/runtime/            （jlink 运行时，含 java.exe）
#>
param(
    [switch]$SkipJre,
    [string]$JarPath = "server/target/cloudalbum-server-0.1.0.jar"
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
. "$root\scripts\lib\maven-env.ps1"
Set-MavenRepoEnv

Write-Host '[1/4] 构建后端单 Jar…' -ForegroundColor Cyan
& "$root\server\mvnw.cmd" -f "$root\server\pom.xml" -q -DskipTests clean package
if ($LASTEXITCODE -ne 0) { throw 'Maven 打包失败' }

$jar = Join-Path $root $JarPath
if (-not (Test-Path $jar)) {
    $candidate = Get-ChildItem "$root\server\target\cloudalbum-server-*.jar" |
        Where-Object { $_.Name -notmatch 'sources|original' } |
        Select-Object -First 1
    if (-not $candidate) { throw "未找到服务端 Jar：$JarPath" }
    $jar = $candidate.FullName
}

& "$root\scripts\check-release-artifact.ps1" -Jar $jar
if ($LASTEXITCODE -ne 0) { throw '发布物校验失败：jar 缺少 geo 模块或前端/字形资源' }

$resources = Join-Path $root 'desktop\src-tauri\resources'
New-Item -ItemType Directory -Force -Path $resources | Out-Null
Copy-Item $jar (Join-Path $resources 'cloudalbum-server.jar') -Force
Write-Host "      Jar → $(Join-Path $resources 'cloudalbum-server.jar')" -ForegroundColor Green

if ($SkipJre) {
    Write-Host '[2/4] 跳过 jlink（使用本机 JAVA_HOME）' -ForegroundColor Yellow
    exit 0
}

$javaHome = $env:JAVA_HOME
if (-not $javaHome -or -not (Test-Path "$javaHome\bin\jlink.exe")) {
    if (Test-Path 'D:\Programs\Java\jdk-21\bin\jlink.exe') {
        $env:JAVA_HOME = 'D:\Programs\Java\jdk-21'
        $javaHome = $env:JAVA_HOME
    }
}
if (-not $javaHome -or -not (Test-Path "$javaHome\bin\jlink.exe")) {
    throw '未找到 jlink：请设置 JAVA_HOME 指向 JDK 21'
}

Write-Host '[2/4] 分析模块依赖（jdeps）…' -ForegroundColor Cyan
$modules = (& "$javaHome\bin\jdeps.exe" --ignore-missing-deps --print-module-deps --multi-release 21 $jar) 2>$null
if (-not $modules) { $modules = 'java.base' }
$extra = 'java.logging,java.naming,java.sql,java.transaction.xa,java.xml,java.management,java.instrument,jdk.crypto.ec,jdk.unsupported,java.desktop,java.security.jgss,jdk.zipfs,jdk.localedata'
$moduleSet = (($modules + ',' + $extra) -split ',' | Where-Object { $_ } | Select-Object -Unique) -join ','
Write-Host "      模块：$moduleSet" -ForegroundColor DarkGray

$runtime = Join-Path $resources 'runtime'
if (Test-Path $runtime) { Remove-Item $runtime -Recurse -Force }
Write-Host '[3/4] jlink 生成精简运行时…' -ForegroundColor Cyan
& "$javaHome\bin\jlink.exe" --add-modules $moduleSet --strip-debug --no-header-files --no-man-pages --compress=zip-6 --output $runtime
if ($LASTEXITCODE -ne 0) { throw 'jlink 失败' }

Write-Host '[4/4] 校验…' -ForegroundColor Cyan
& "$runtime\bin\java.exe" -version
$size = (Get-ChildItem $runtime -Recurse -File | Measure-Object Length -Sum).Sum / 1MB
Write-Host ("      sidecar 运行时 {0:N1} MB" -f $size) -ForegroundColor Green
Write-Host '完成。可执行 scripts/build-desktop.ps1 生成安装包。' -ForegroundColor Green