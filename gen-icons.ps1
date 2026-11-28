Add-Type -AssemblyName System.Drawing
$ErrorActionPreference = 'Stop'

function New-RoundedRectPath([float]$x, [float]$y, [float]$w, [float]$h, [float]$r) {
    $p = New-Object System.Drawing.Drawing2D.GraphicsPath
    $p.AddArc($x, $y, 2*$r, 2*$r, 180, 90)
    $p.AddArc($x+$w-2*$r, $y, 2*$r, 2*$r, 270, 90)
    $p.AddArc($x+$w-2*$r, $y+$h-2*$r, 2*$r, 2*$r, 0, 90)
    $p.AddArc($x, $y+$h-2*$r, 2*$r, 2*$r, 90, 90)
    $p.CloseFigure()
    return $p
}

function Draw-Icon([int]$size, [string]$outPath) {
    $bmp = New-Object System.Drawing.Bitmap($size, $size)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $g.Clear([System.Drawing.Color]::Transparent)

    # Rounded dark navy background
    $m = 0.06 * $size
    $r = 0.20 * $size
    $bg = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 15, 23, 42))
    $bgPath = New-RoundedRectPath $m $m ($size - 2*$m) ($size - 2*$m) $r
    $g.FillPath($bg, $bgPath)

    # Blue box
    $bx = 0.28 * $size; $by = 0.42 * $size
    $bw = 0.44 * $size; $bh = 0.38 * $size
    $blue = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 59, 130, 246))
    $g.FillRectangle($blue, [float]$bx, [float]$by, [float]$bw, [float]$bh)
    $light = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 96, 165, 250))
    $g.FillRectangle($light, [float]$bx, [float]$by, [float]$bw, [float](0.07 * $size))

    # White drop arrow
    $cx = 0.5 * $size
    $pts = @(
        (New-Object System.Drawing.PointF([float]($cx - 0.09*$size), [float](0.14*$size))),
        (New-Object System.Drawing.PointF([float]($cx + 0.09*$size), [float](0.14*$size))),
        (New-Object System.Drawing.PointF([float]($cx + 0.09*$size), [float](0.42*$size))),
        (New-Object System.Drawing.PointF([float]($cx + 0.18*$size), [float](0.42*$size))),
        (New-Object System.Drawing.PointF([float]$cx, [float](0.66*$size))),
        (New-Object System.Drawing.PointF([float]($cx - 0.18*$size), [float](0.42*$size))),
        (New-Object System.Drawing.PointF([float]($cx - 0.09*$size), [float](0.42*$size)))
    )
    $white = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::White)
    $g.FillPolygon($white, [System.Drawing.PointF[]]$pts)

    $bmp.Save($outPath, [System.Drawing.Imaging.ImageFormat]::Png)
    $g.Dispose()
    $bmp.Dispose()
    Write-Host "Icon saved: $outPath ($size px)"
}

function Draw-Banner([int]$w, [int]$h, [string]$outPath) {
    $bmp = New-Object System.Drawing.Bitmap($w, $h)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias

    # Dark navy background
    $bg = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 15, 23, 42))
    $g.FillRectangle($bg, 0, 0, $w, $h)

    $u = $w / 320.0

    # Blue box
    $bx = 90*$u; $by = 70*$u; $bw = 140*$u; $bh = 80*$u
    $blue = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 59, 130, 246))
    $g.FillRectangle($blue, [float]$bx, [float]$by, [float]$bw, [float]$bh)
    $light = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 96, 165, 250))
    $g.FillRectangle($light, [float]$bx, [float]$by, [float]$bw, [float](12*$u))

    # White drop arrow
    $pts = @(
        (New-Object System.Drawing.PointF([float](145*$u), [float](30*$u))),
        (New-Object System.Drawing.PointF([float](175*$u), [float](30*$u))),
        (New-Object System.Drawing.PointF([float](175*$u), [float](80*$u))),
        (New-Object System.Drawing.PointF([float](200*$u), [float](80*$u))),
        (New-Object System.Drawing.PointF([float](160*$u), [float](120*$u))),
        (New-Object System.Drawing.PointF([float](120*$u), [float](80*$u))),
        (New-Object System.Drawing.PointF([float](145*$u), [float](80*$u)))
    )
    $white = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::White)
    $g.FillPolygon($white, [System.Drawing.PointF[]]$pts)

    $bmp.Save($outPath, [System.Drawing.Imaging.ImageFormat]::Png)
    $g.Dispose()
    $bmp.Dispose()
    Write-Host "Banner saved: $outPath (${w}x${h} px)"
}

$base = "app\src\main\res"

New-Item -ItemType Directory -Force -Path "$base\mipmap-mdpi","$base\mipmap-hdpi","$base\mipmap-xhdpi","$base\mipmap-xxhdpi","$base\mipmap-xxxhdpi","$base\drawable-mdpi","$base\drawable-xhdpi" | Out-Null

Draw-Icon 48  "$base\mipmap-mdpi\ic_launcher.png"
Draw-Icon 72  "$base\mipmap-hdpi\ic_launcher.png"
Draw-Icon 96  "$base\mipmap-xhdpi\ic_launcher.png"
Draw-Icon 144 "$base\mipmap-xxhdpi\ic_launcher.png"
Draw-Icon 192 "$base\mipmap-xxxhdpi\ic_launcher.png"

Draw-Banner 320 180 "$base\drawable-mdpi\ic_banner.png"
Draw-Banner 640 360 "$base\drawable-xhdpi\ic_banner.png"

Write-Host "Done."
