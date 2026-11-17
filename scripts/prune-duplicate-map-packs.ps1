param(
    [string]$Primary = "data/maps",
    [string]$Duplicate = "server/data/maps",
    [switch]$Apply
)

$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent

$primaryDir = if ([System.IO.Path]::IsPathRooted($Primary)) { $Primary } else { Join-Path $root $Primary }
$duplicateDir = if ([System.IO.Path]::IsPathRooted($Duplicate)) { $Duplicate } else { Join-Path $root $Duplicate }
$primaryDir = [System.IO.Path]::GetFullPath($primaryDir)
$duplicateDir = [System.IO.Path]::GetFullPath($duplicateDir)

Write-Output "primary=$primaryDir"
Write-Output "duplicate=$duplicateDir"

if (-not (Test-Path -LiteralPath $duplicateDir)) {
    Write-Output "pairs=0"
    exit 0
}

$files = @(Get-ChildItem -LiteralPath $duplicateDir -Filter *.pmtiles -File -ErrorAction SilentlyContinue)
if ($files.Count -eq 0) {
    Write-Output "pairs=0"
    exit 0
}

$exitCode = 0
foreach ($duplicateFile in $files) {
    $primaryFile = Join-Path $primaryDir $duplicateFile.Name
    if (-not (Test-Path -LiteralPath $primaryFile)) {
        Write-Output ("pair=" + $duplicateFile.Name + " size=" + $duplicateFile.Length + " identical=missing action=keep-duplicate")
        $exitCode = 1
        continue
    }

    $primaryItem = Get-Item -LiteralPath $primaryFile
    if ($primaryItem.Length -ne $duplicateFile.Length) {
        Write-Output ("pair=" + $duplicateFile.Name + " size=" + $duplicateFile.Length + " identical=false action=skip")
        $exitCode = 1
        continue
    }

    $primaryHash = (Get-FileHash -LiteralPath $primaryItem.FullName -Algorithm SHA256).Hash.ToLower()
    $duplicateHash = (Get-FileHash -LiteralPath $duplicateFile.FullName -Algorithm SHA256).Hash.ToLower()
    if ($primaryHash -ne $duplicateHash) {
        Write-Output ("pair=" + $duplicateFile.Name + " size=" + $duplicateFile.Length + " sha256=" + $duplicateHash + " identical=false action=skip")
        $exitCode = 1
        continue
    }

    if ($Apply) {
        Remove-Item -LiteralPath $duplicateFile.FullName -Force
        Write-Output ("pair=" + $duplicateFile.Name + " size=" + $duplicateFile.Length + " sha256=" + $duplicateHash + " identical=true action=deleted")
    } else {
        Write-Output ("pair=" + $duplicateFile.Name + " size=" + $duplicateFile.Length + " sha256=" + $duplicateHash + " identical=true action=delete(dry-run)")
    }
}

exit $exitCode