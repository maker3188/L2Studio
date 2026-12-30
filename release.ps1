# Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
# SPDX-License-Identifier: GPL-3.0-or-later
# L2 Studio release: build + tests, then a ready-to-run folder and zip in release\ with its own Java inside.
# Usage: .\release.ps1            (build, self test, package)
#        .\release.ps1 -SkipBuild (package what is already built)
param([switch]$SkipBuild)
$ErrorActionPreference = 'Stop'
$Root = $PSScriptRoot
$Jdk = if ($env:L2STUDIO_JDK) { $env:L2STUDIO_JDK } else { Join-Path $Root 'tools\jdk-27.0.1.1+4' }
$Engine = if ($env:L2STUDIO_ENGINE) { $env:L2STUDIO_ENGINE } else { Join-Path $Root 'tools\L2ClientDat' }
$EngineSrc = Join-Path $Root 'third-party\L2ClientDat'   # patched source of the engine, travels with both archives (GPL)

$ver = (Select-String -LiteralPath (Join-Path $Root 'backend\src\l2studio\Main.java') -Pattern 'VERSION = "([^"]+)"').Matches[0].Groups[1].Value
$name = "L2Studio-$ver"
$out = Join-Path $Root "release\$name"
Write-Host "== $name" -ForegroundColor Yellow

if (-not $SkipBuild) {
    & (Join-Path $Root 'build.ps1') -Test
    if ($LASTEXITCODE -ne 0) { throw 'build failed' }
}
foreach ($f in 'backend\studio.jar', 'web\dist\index.html', 'dat-bridge\dat-bridge.jar') {
    if (-not (Test-Path -LiteralPath (Join-Path $Root $f))) { throw "$f is missing: build first (build.ps1)" }
}

if (Test-Path -LiteralPath $out) { Remove-Item -LiteralPath $out -Recurse -Force }
New-Item -ItemType Directory -Force -Path $out | Out-Null
function Copy-Into([string]$from, [string]$to) {
    $dst = Join-Path $out $to
    New-Item -ItemType Directory -Force -Path (Split-Path $dst) | Out-Null
    Copy-Item -LiteralPath $from -Destination $dst -Recurse -Force
}

# --- program
Copy-Into (Join-Path $Root 'backend\studio.jar') 'backend\studio.jar'
Copy-Into (Join-Path $Root 'backend\lib') 'backend\lib'
Copy-Into (Join-Path $Root 'web\dist') 'web\dist'
Copy-Into (Join-Path $Root 'dat-bridge\dat-bridge.jar') 'dat-bridge\dat-bridge.jar'
Copy-Into (Join-Path $Root 'dat-bridge\README.md') 'dat-bridge\README.md'
Copy-Into (Join-Path $Root 'dat-bridge\l2clientdat-fixes.patch') 'dat-bridge\l2clientdat-fixes.patch'
Copy-Into (Join-Path $Root 'dat-bridge\src') 'dat-bridge\src'
Copy-Into (Join-Path $Root 'assets\l2studio.ico') 'assets\l2studio.ico'

# --- L2ClientDat engine (GPL-3.0), patched build; its own window settings are not needed
$dist = Join-Path $Engine 'dist'
if (-not (Test-Path -LiteralPath (Join-Path $dist 'libs\L2ClientDat.jar'))) { throw "L2ClientDat engine is missing: $dist" }
Copy-Into $dist 'engine\L2ClientDat'
Remove-Item -LiteralPath (Join-Path $out 'engine\L2ClientDat\config\config_window.ini') -ErrorAction SilentlyContinue
Copy-Into (Join-Path $EngineSrc 'LICENSE.txt') 'engine\L2ClientDat\LICENSE.txt'
# GPL: source of the patched engine travels with the binary
foreach ($p in 'java', 'build.xml', 'LICENSE.txt') { Copy-Into (Join-Path $EngineSrc $p) "engine\L2ClientDat-src\$p" }
Copy-Into (Join-Path $Root 'LICENSE') 'LICENSE'

# --- Java runtime (jlink from the JDK: the studio and the game server both run on it)
Write-Host '== runtime (jlink)' -ForegroundColor Yellow
$mods = 'java.se,jdk.httpserver,jdk.attach,jdk.zipfs,jdk.charsets,jdk.localedata,jdk.management,jdk.unsupported,jdk.naming.dns,jdk.crypto.ec,jdk.compiler,jdk.jartool'
& "$Jdk\bin\jlink.exe" --add-modules $mods --strip-debug --no-header-files --no-man-pages --output (Join-Path $out 'runtime')
if ($LASTEXITCODE -ne 0) { throw 'jlink failed' }

# --- docs and licenses
foreach ($f in 'NOTICE.txt', 'AUTHORS.txt') { Copy-Into (Join-Path $Root $f) $f }
foreach ($f in 'README', 'CHANGELOG', 'BUILDING', 'CONTRIBUTING') { foreach ($l in '', '.ru', '.pt-BR') { Copy-Into (Join-Path $Root "$f$l.md") "$f$l.md" } }
New-Item -ItemType Directory -Force -Path (Join-Path $out 'docs') | Out-Null
foreach ($l in 'en', 'pt-BR', 'ru') {
    Copy-Into (Join-Path $Root "docs\$l") "docs\$l"
    Copy-Into (Join-Path $Root "docs\L2Studio-docs-$l.html") "docs\L2Studio-docs-$l.html"
}
$lic = Join-Path $out 'LICENSES'
New-Item -ItemType Directory -Force -Path $lic | Out-Null
Copy-Item -LiteralPath (Join-Path $Root 'LICENSE') -Destination (Join-Path $lic 'GPL-3.0 (L2 Studio).txt')
Copy-Item -LiteralPath (Join-Path $Root 'docs\en\08-third-party.md') -Destination (Join-Path $lic 'THIRD-PARTY.md')
Copy-Item -LiteralPath (Join-Path $EngineSrc 'LICENSE.txt') -Destination (Join-Path $lic 'GPL-3.0 (dat-bridge, L2ClientDat).txt')
Get-ChildItem -LiteralPath (Join-Path $Root 'LICENSES') -File | ForEach-Object { Copy-Item -LiteralPath $_.FullName -Destination $lic }
foreach ($m in 'react', 'react-dom', 'lucide-react', 'tailwindcss') {
    $f = Join-Path $Root "web\node_modules\$m\LICENSE"
    if (Test-Path -LiteralPath $f) { Copy-Item -LiteralPath $f -Destination (Join-Path $lic "$m.txt") }
}
"Java runtime (OpenJDK, Eclipse Adoptium build, GPL-2.0 with Classpath Exception): licenses in runtime\legal; source code: https://github.com/adoptium/jdk and https://openjdk.org" | Set-Content -LiteralPath (Join-Path $lic 'OpenJDK.txt') -Encoding utf8

# --- launchers (CRLF, OEM-safe ASCII names inside)
$bat = @'
@echo off
rem L2 Studio: starts the studio with the Java inside this folder and opens its window.
start "" "%~dp0runtime\bin\javaw.exe" -jar "%~dp0backend\studio.jar" --open --log
'@
[IO.File]::WriteAllText((Join-Path $out 'L2Studio.bat'), ($bat -replace "`r?`n", "`r`n"), [Text.Encoding]::ASCII)

$lnk = @'
@echo off
rem Creates a desktop shortcut "L2 Studio" for this folder.
powershell -NoProfile -ExecutionPolicy Bypass -Command "$d=[Environment]::GetFolderPath('Desktop'); $s=(New-Object -ComObject WScript.Shell).CreateShortcut((Join-Path $d 'L2 Studio.lnk')); $s.TargetPath='%~dp0runtime\bin\javaw.exe'; $s.Arguments='-jar \"%~dp0backend\studio.jar\" --open --log'; $s.WorkingDirectory='%~dp0'; $s.IconLocation='%~dp0assets\l2studio.ico'; $s.Description='L2 Studio'; $s.Save()"
if errorlevel 1 (echo Could not create the shortcut & pause & exit /b 1)
echo The "L2 Studio" shortcut is on the desktop.
pause
'@
[IO.File]::WriteAllText((Join-Path $out 'CreateShortcut.bat'), ("chcp 65001 >nul`r`n" + ($lnk -replace "`r?`n", "`r`n")), (New-Object Text.UTF8Encoding $false))

# --- installer / uninstaller (see installer\)
foreach ($f in 'Install.bat', 'Install.ps1', 'Uninstall.bat', 'Uninstall.ps1') {
    $srcf = Join-Path $Root "installer\$f"
    if (-not (Test-Path -LiteralPath $srcf)) { throw "installer\$f is missing" }
    Copy-Item -LiteralPath $srcf -Destination (Join-Path $out $f) -Force
    if ($f -like '*.ps1') {
        $b = [IO.File]::ReadAllBytes((Join-Path $out $f))
        if ($b.Length -lt 3 -or $b[0] -ne 0xEF -or $b[1] -ne 0xBB -or $b[2] -ne 0xBF) { throw "$f must be UTF-8 with BOM (PowerShell 5.1 breaks other letters without it)" }
    }
}
[IO.File]::WriteAllText((Join-Path $out 'VERSION.txt'), $ver, [Text.Encoding]::ASCII)

$readme = [IO.File]::ReadAllText((Join-Path $Root 'installer\INSTALL.txt'), [Text.Encoding]::UTF8).Replace('{VERSION}', $ver)
[IO.File]::WriteAllText((Join-Path $out 'INSTALL.txt'), ($readme -replace "`r?`n", "`r`n"), (New-Object Text.UTF8Encoding $true))

# --- zips (written by hand: entry names with "/", hidden files included)
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
function New-ZipFromFolder([string]$dir, [string]$zipPath, [string]$prefix) {
    if (Test-Path -LiteralPath $zipPath) { Remove-Item -LiteralPath $zipPath -Force }
    $base = (Get-Item -LiteralPath $dir).FullName.TrimEnd('\')
    $fs = [IO.File]::Open($zipPath, 'Create')
    $za = New-Object IO.Compression.ZipArchive($fs, [IO.Compression.ZipArchiveMode]::Create)
    try {
        foreach ($f in Get-ChildItem -LiteralPath $base -Recurse -File -Force) {
            $rel = $f.FullName.Substring($base.Length + 1).Replace('\', '/')
            [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($za, $f.FullName, "$prefix/$rel", [IO.Compression.CompressionLevel]::Optimal)
        }
    } finally { $za.Dispose(); $fs.Dispose() }
}
$zip = Join-Path $Root "release\$name.zip"
New-ZipFromFolder $out $zip $name
$mb = [math]::Round((Get-Item -LiteralPath $zip).Length / 1MB, 1)
Write-Host "OK: release\$name.zip ($mb MB)" -ForegroundColor Green

# --- source archive: everything tracked in git, the patched engine source included (third-party\L2ClientDat)
$srcName = "$name-src"
$stage = Join-Path $Root "release\$srcName"
if (Test-Path -LiteralPath $stage) { Remove-Item -LiteralPath $stage -Recurse -Force }
New-Item -ItemType Directory -Force -Path $stage | Out-Null
$tar = Join-Path $Root "release\$srcName.tar"
& git -C $Root archive --format=tar -o $tar HEAD
if ($LASTEXITCODE -ne 0) { throw 'git archive failed' }
& "$env:SystemRoot\System32\tar.exe" -xf $tar -C $stage
if ($LASTEXITCODE -ne 0) { throw 'tar failed' }
Remove-Item -LiteralPath $tar -Force
$dirty = (& git -C $Root status --porcelain) -join "`n"
if ($dirty) { Write-Host "Warning: uncommitted changes in git are NOT in the source archive:`n$dirty" -ForegroundColor Red }
$szip = Join-Path $Root "release\$srcName.zip"
New-ZipFromFolder $stage $szip $srcName
Remove-Item -LiteralPath $stage -Recurse -Force
$smb = [math]::Round((Get-Item -LiteralPath $szip).Length / 1MB, 1)
Write-Host "OK: release\$srcName.zip ($smb MB)" -ForegroundColor Green
