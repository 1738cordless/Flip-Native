# Bakes the authentic Nintendo DS 3D cartridge glTF source + textures into
# OpenGL ES 3.0-ready assets under android/app/src/main/assets/cart3d/.
#
# Output binary format (cart_model.bin, little-endian):
#   Header:
#     char[4]  magic = "FNC2"
#     uint32   version = 2
#     uint32   primCount
#   For each primitive:
#     uint32   materialType (0=front shell/sides, 1=back shell/fins, 2=metallic pins, 3=header clearcoat, 4=game label)
#     uint32   vertexCount
#     uint32   indexCount
#     float[vertexCount * 8]  interleaved (px, py, pz, nx, ny, nz, u, v)
#     uint16[indexCount]      triangle indices (guaranteed outward CCW)

param(
    [string]$SourceZip = 'C:\Users\Orion\Pictures\Vibe apps\Refrence Images\flip\source\NintendoDsCartridge@littlengvfx.zip'
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
Add-Type -AssemblyName System.Drawing

$repoRoot = Split-Path -Parent $PSScriptRoot
$outDir = Join-Path $repoRoot 'android\app\src\main\assets\cart3d'
New-Item -ItemType Directory -Force $outDir | Out-Null

$zip = [System.IO.Compression.ZipFile]::OpenRead($SourceZip)
try {
    # 1. Extract front_shell.png and back.png directly from the glTF 2.0 zip:
    #    glTF 2.0 PNGs are already top-down (v=0 at top, v=1 at bottom), matching Android
    #    GLUtils.texImage2D and v_gltf directly with zero flip needed!
    function Export-GltfPng($entryName, $destFileName) {
        $entry = $zip.GetEntry($entryName)
        if ($null -eq $entry) { throw "Missing $entryName in $SourceZip" }
        $destPath = Join-Path $outDir $destFileName
        $s = $entry.Open()
        $fs = [System.IO.File]::Create($destPath)
        try {
            $s.CopyTo($fs)
        } finally {
            $fs.Close()
            $s.Close()
        }
        $bmp = [System.Drawing.Bitmap]::FromFile($destPath)
        try {
            Write-Host ("Exported upright {0} ({1}x{2})" -f $destFileName, $bmp.Width, $bmp.Height)
        } finally {
            $bmp.Dispose()
        }
    }

    Export-GltfPng 'presetNdsiCartridgeFront.png' 'front_shell.png'
    Export-GltfPng 'presetNdsiCartridgeBack.png' 'back.png'

    # 2. Load glTF JSON & binary buffer
    $sr = New-Object System.IO.StreamReader($zip.GetEntry('NintendoDsCartridge@littlengvfx.gltf').Open())
    $gltf = $sr.ReadToEnd() | ConvertFrom-Json
    $sr.Close()

    $binMs = New-Object System.IO.MemoryStream
    $bs = $zip.GetEntry('NintendoDsCartridge@littlengvfx.bin').Open()
    $bs.CopyTo($binMs); $bs.Close()
    $bin = $binMs.ToArray()
    $binMs.Dispose()

    $node0 = $gltf.nodes[0]
    $sc0 = $node0.scale
    $tr0 = $node0.translation

    # Compute exact world bounding box across Node 0's 4 shell primitives after upright Rx(+90):
    #   sx = wx, sy = -wz, sz = wy
    $minX = 1e9; $maxX = -1e9
    $minY = 1e9; $maxY = -1e9
    $minZ = 1e9; $maxZ = -1e9

    foreach ($pi in 0..3) {
        $p = $gltf.meshes[0].primitives[$pi]
        $acc = $gltf.accessors[$p.attributes.POSITION]
        $off = $gltf.bufferViews[$acc.bufferView].byteOffset
        for ($i = 0; $i -lt $acc.count; $i++) {
            $sx = [BitConverter]::ToSingle($bin, $off + $i*12) * $sc0[0] + $tr0[0]
            $sz = [BitConverter]::ToSingle($bin, $off + $i*12 + 4) * $sc0[1] + $tr0[1]
            $sy = -([BitConverter]::ToSingle($bin, $off + $i*12 + 8) * $sc0[2] + $tr0[2])
            if ($sx -lt $minX) { $minX = $sx }; if ($sx -gt $maxX) { $maxX = $sx }
            if ($sy -lt $minY) { $minY = $sy }; if ($sy -gt $maxY) { $maxY = $sy }
            if ($sz -lt $minZ) { $minZ = $sz }; if ($sz -gt $maxZ) { $maxZ = $sz }
        }
    }

    $cx = ($minX + $maxX) * 0.5
    $cy = ($minY + $maxY) * 0.5
    $cz = ($minZ + $maxZ) * 0.5
    $halfH = ($maxY - $minY) * 0.5

    # Normalize to halfH = 1.80, with authentic 33:35 DS aspect (X * 0.945) & tactile thickness (Z * 1.28)
    $normScale = 1.80 / $halfH
    $scaleX = $normScale * 0.945
    $scaleY = $normScale
    $scaleZ = $normScale * 1.28

    Write-Host ("Centered bounds: center=({0:F3},{1:F3},{2:F3}) halfH={3:F3} -> final half=(W={4:F3}, H={5:F3}, T={6:F3})" -f `
        $cx, $cy, $cz, $halfH, (($maxX-$minX)*0.5*$scaleX), (($maxY-$minY)*0.5*$scaleY), (($maxZ-$minZ)*0.5*$scaleZ))

    $outPrims = New-Object System.Collections.ArrayList

    # Helper: convert Node 0 primitives (0=front shell/sides, 1=back shell/fins, 2=metallic gold pins, 3=clearcoat header)
    foreach ($pi in 0..3) {
        $p = $gltf.meshes[0].primitives[$pi]
        $accP = $gltf.accessors[$p.attributes.POSITION]
        $accN = $gltf.accessors[$p.attributes.NORMAL]
        $accU = $gltf.accessors[$p.attributes.TEXCOORD_0]
        $accI = $gltf.accessors[$p.indices]

        $offP = $gltf.bufferViews[$accP.bufferView].byteOffset
        $offN = $gltf.bufferViews[$accN.bufferView].byteOffset
        $offU = $gltf.bufferViews[$accU.bufferView].byteOffset
        $offI = $gltf.bufferViews[$accI.bufferView].byteOffset

        $vCount = [int]$accP.count
        $iCount = [int]$accI.count
        $verts = New-Object float[] ($vCount * 8)
        $indices = New-Object uint16[] $iCount

        # Effective linear scale along local axes (X->sx, Y->sz, Z->-sy):
        $effSx = $sc0[0] * $scaleX
        $effSy = $sc0[1] * $scaleZ   # local Y becomes upright Z (thickness)
        $effSz = $sc0[2] * $scaleY   # local Z becomes upright -Y

        for ($i = 0; $i -lt $vCount; $i++) {
            $lx = [BitConverter]::ToSingle($bin, $offP + $i*12)
            $ly = [BitConverter]::ToSingle($bin, $offP + $i*12 + 4)
            $lz = [BitConverter]::ToSingle($bin, $offP + $i*12 + 8)

            $sx = (($lx * $sc0[0] + $tr0[0]) - $cx) * $scaleX
            $sy = ((-($lz * $sc0[2] + $tr0[2])) - $cy) * $scaleY
            $sz = (($ly * $sc0[1] + $tr0[1]) - $cz) * $scaleZ

            # Inverse-transpose normal transform for non-uniform scale!
            $lnx = [BitConverter]::ToSingle($bin, $offN + $i*12)
            $lny = [BitConverter]::ToSingle($bin, $offN + $i*12 + 4)
            $lnz = [BitConverter]::ToSingle($bin, $offN + $i*12 + 8)

            $nx = $lnx / $effSx
            $ny = -$lnz / $effSz
            $nz = $lny / $effSy
            $nlen = [math]::Sqrt($nx*$nx + $ny*$ny + $nz*$nz)
            if ($nlen -gt 1e-6) {
                $nx /= $nlen; $ny /= $nlen; $nz /= $nlen
            } else {
                $nx = 0; $ny = 0; $nz = 1
            }

            $u = [BitConverter]::ToSingle($bin, $offU + $i*8)
            $v = [BitConverter]::ToSingle($bin, $offU + $i*8 + 4)

            $b = $i * 8
            $verts[$b + 0] = [float]$sx
            $verts[$b + 1] = [float]$sy
            $verts[$b + 2] = [float]$sz
            $verts[$b + 3] = [float]$nx
            $verts[$b + 4] = [float]$ny
            $verts[$b + 5] = [float]$nz
            $verts[$b + 6] = [float]$u
            $verts[$b + 7] = [float]$v
        }

        $fixedWind = 0
        for ($k = 0; $k -lt $iCount; $k += 3) {
            $a = [BitConverter]::ToUInt16($bin, $offI + $k*2)
            $bIdx = [BitConverter]::ToUInt16($bin, $offI + ($k+1)*2)
            $cIdx = [BitConverter]::ToUInt16($bin, $offI + ($k+2)*2)

            $ax = $verts[$a*8];    $ay = $verts[$a*8+1];    $az = $verts[$a*8+2]
            $bx = $verts[$bIdx*8]; $by = $verts[$bIdx*8+1]; $bz = $verts[$bIdx*8+2]
            $cx0 = $verts[$cIdx*8]; $cy0 = $verts[$cIdx*8+1]; $cz0 = $verts[$cIdx*8+2]

            $e1x=$bx-$ax; $e1y=$by-$ay; $e1z=$bz-$az
            $e2x=$cx0-$ax; $e2y=$cy0-$ay; $e2z=$cz0-$az
            $fnx = $e1y*$e2z - $e1z*$e2y
            $fny = $e1z*$e2x - $e1x*$e2z
            $fnz = $e1x*$e2y - $e1y*$e2x

            $vnx = $verts[$a*8+3] + $verts[$bIdx*8+3] + $verts[$cIdx*8+3]
            $vny = $verts[$a*8+4] + $verts[$bIdx*8+4] + $verts[$cIdx*8+4]
            $vnz = $verts[$a*8+5] + $verts[$bIdx*8+5] + $verts[$cIdx*8+5]

            if (($fnx*$vnx + $fny*$vny + $fnz*$vnz) -lt 0.0) {
                $tmp = $bIdx; $bIdx = $cIdx; $cIdx = $tmp
                $fixedWind++
            }
            $indices[$k]     = [uint16]$a
            $indices[$k + 1] = [uint16]$bIdx
            $indices[$k + 2] = [uint16]$cIdx
        }

        [void]$outPrims.Add([PSCustomObject]@{
            materialType = [uint32]$pi
            vertexCount  = [uint32]$vCount
            indexCount   = [uint32]$iCount
            verts        = $verts
            indices      = $indices
        })
        Write-Host ("  Baked Prim {0}: verts={1}, tris={2}, windingFixed={3}" -f $pi, $vCount, ($iCount/3), $fixedWind)
    }

    # Primitive 4: Precision-fitted recessed game sticker quad tucked cleanly behind the 3D bezel & Nintendo DS header!
    # Visible cutout in uncentered upright world coords: X=[-1.622..+1.656], Y=[-1.457..+1.270], bezel lip Z=5.955, Prim3 Z=5.917.
    # Tuck slightly outside visible opening so the 3D plastic bezel physically frames the exact rounded + bottom-left chamfered sticker!
    $lx0 = (-1.638 - $cx) * $scaleX
    $rx0 = ( 1.672 - $cx) * $scaleX
    $by0 = (-1.474 - $cy) * $scaleY
    $ty0 = ( 1.288 - $cy) * $scaleY
    $fz0 = ( 5.902 - $cz) * $scaleZ

    # 4 vertices (front-facing normal +Z, UV v=0 at TOP, v=1 at BOTTOM for Android Bitmap!)
    $labelVerts = [float[]]@(
        [float]$lx0, [float]$ty0, [float]$fz0,  0.0, 0.0, 1.0,  0.0, 0.0,
        [float]$lx0, [float]$by0, [float]$fz0,  0.0, 0.0, 1.0,  0.0, 1.0,
        [float]$rx0, [float]$by0, [float]$fz0,  0.0, 0.0, 1.0,  1.0, 1.0,
        [float]$rx0, [float]$ty0, [float]$fz0,  0.0, 0.0, 1.0,  1.0, 0.0
    )
    $labelIdx = [uint16[]]@(0, 1, 2, 0, 2, 3)

    [void]$outPrims.Add([PSCustomObject]@{
        materialType = [uint32]4
        vertexCount  = [uint32]4
        indexCount   = [uint32]6
        verts        = $labelVerts
        indices      = $labelIdx
    })
    Write-Host ("  Baked Prim 4 (Game Sticker): X=[{0:F3}..{1:F3}] Y=[{2:F3}..{3:F3}] Z={4:F3}" -f $lx0, $rx0, $by0, $ty0, $fz0)

    # Write cart_model.bin (little-endian FNC2 binary)
    $outBinPath = Join-Path $outDir 'cart_model.bin'
    $fs = [System.IO.File]::Create($outBinPath)
    $bw = New-Object System.IO.BinaryWriter($fs)
    try {
        $bw.Write([byte[]][System.Text.Encoding]::ASCII.GetBytes('FNC2'))
        $bw.Write([uint32]2)
        $bw.Write([uint32]$outPrims.Count)
        foreach ($pr in $outPrims) {
            $bw.Write([uint32]$pr.materialType)
            $bw.Write([uint32]$pr.vertexCount)
            $bw.Write([uint32]$pr.indexCount)
            foreach ($f in $pr.verts) { $bw.Write([float]$f) }
            foreach ($idx in $pr.indices) { $bw.Write([uint16]$idx) }
        }
    } finally {
        $bw.Close()
        $fs.Close()
    }
    $fi = Get-Item $outBinPath
    Write-Host ("Wrote {0} ({1:N0} bytes, {2} primitives)" -f $outBinPath, $fi.Length, $outPrims.Count)
} finally {
    $zip.Dispose()
}
