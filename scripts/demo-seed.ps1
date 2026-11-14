param(
    [int]$Count = 24,
    [string]$Out = "data/sample-photos",
    [switch]$Force
)

$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.Drawing

$target = [System.IO.Path]::GetFullPath((Join-Path (Get-Location) $Out))
[System.IO.Directory]::CreateDirectory($target) | Out-Null

for ($i = 1; $i -le $Count; $i++) {
    $file = Join-Path $target ("DEMO_{0:D4}.jpg" -f $i)
    if ((Test-Path $file) -and -not $Force) { continue }

    $width = 1200
    $height = 800
    $bitmap = [System.Drawing.Bitmap]::new($width, $height)
    $graphics = [System.Drawing.Graphics]::FromImage($bitmap)
    try {
        $graphics.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
        $hue = ($i * 0.13) % 1.0
        $start = [System.Drawing.Color]::FromArgb(235, [int](90 + 100 * $hue), [int](160 - 40 * $hue))
        $end = [System.Drawing.Color]::FromArgb(255, [int](40 + 80 * (1 - $hue)), [int](70 + 90 * $hue))
        $brush = [System.Drawing.Drawing2D.LinearGradientBrush]::new(
            [System.Drawing.Point]::new(0, 0),
            [System.Drawing.Point]::new($width, $height),
            $start,
            $end
        )
        $graphics.FillRectangle($brush, 0, 0, $width, $height)
        $brush.Dispose()

        $font = [System.Drawing.Font]::new("Segoe UI", 64, [System.Drawing.FontStyle]::Bold)
        $small = [System.Drawing.Font]::new("Segoe UI", 34, [System.Drawing.FontStyle]::Regular)
        $white = [System.Drawing.SolidBrush]::new([System.Drawing.Color]::FromArgb(225, 255, 255, 255))
        try {
            $graphics.DrawString("CloudAlbum Demo $i", $font, $white, 80, 260)
            $graphics.DrawString("自托管云相册 · 示例素材", $small, $white, 80, 350)
            $graphics.DrawString("2026-11-13", $small, $white, 80, 420)
        } finally {
            $font.Dispose()
            $small.Dispose()
            $white.Dispose()
        }
        $bitmap.Save($file, [System.Drawing.Imaging.ImageFormat]::Jpeg)
    } finally {
        $graphics.Dispose()
        $bitmap.Dispose()
    }
}

Write-Host "已生成/确认 $Count 张示例图：$target"