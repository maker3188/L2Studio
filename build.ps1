# Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
# SPDX-License-Identifier: GPL-3.0-or-later
# L2 Studio build: web (tsc + vite) + backend (javac -> studio.jar). Optional: -Test runs SelfTest on copies.
param([switch]$Test, [switch]$SkipWeb)
$ErrorActionPreference = 'Stop'
$Root = $PSScriptRoot
$Jdk = if ($env:L2STUDIO_JDK) { Join-Path $env:L2STUDIO_JDK 'bin' } else { Join-Path $Root 'tools\jdk-27.0.1.1+4\bin' }
$Lib = Join-Path $Root 'backend\lib'
$CP = "$Lib\l2tool.jar;$Lib\l2io-2.2.5.jar;$Lib\jsquish-1.0.jar"

if (-not $SkipWeb) {
    Write-Host '== web' -ForegroundColor Yellow
    Push-Location (Join-Path $Root 'web')
    try {
        if (-not (Test-Path node_modules)) { npm ci; if ($LASTEXITCODE -ne 0) { throw 'npm ci failed' } }
        npm run build
        if ($LASTEXITCODE -ne 0) { throw 'web build failed' }
    } finally { Pop-Location }
}

Write-Host '== backend' -ForegroundColor Yellow
$out = Join-Path $Root 'backend\out'
if (Test-Path $out) { Remove-Item -LiteralPath $out -Recurse -Force }
New-Item -ItemType Directory -Force -Path $out | Out-Null
$src = @(Get-ChildItem -LiteralPath (Join-Path $Root 'backend\src') -Recurse -Filter '*.java' | ForEach-Object { $_.FullName })
& "$Jdk\javac.exe" -encoding UTF-8 -Xlint:all,-serial -Werror -cp $CP -d $out @src
if ($LASTEXITCODE -ne 0) { throw 'javac failed' }

Copy-Item -Path (Join-Path $Root 'backend\src\l2studio\core\*.json') -Destination (Join-Path $out 'l2studio\core')   # dictionaries of the service

$manifest = Join-Path $Root 'backend\manifest.txt'
"Main-Class: l2studio.Main`r`nClass-Path: lib/l2tool.jar lib/l2io-2.2.5.jar lib/jsquish-1.0.jar`r`nEnable-Native-Access: ALL-UNNAMED`r`nImplementation-Title: L2 Studio`r`nImplementation-Vendor: MakerKlaus`r`n" | Set-Content -LiteralPath $manifest -Encoding ascii
& "$Jdk\jar.exe" cfm (Join-Path $Root 'backend\studio.jar') $manifest -C $out .
if ($LASTEXITCODE -ne 0) { throw 'jar failed' }
Write-Host 'OK: backend\studio.jar' -ForegroundColor Green

# DAT bridge: separate GPL-3.0 process, compiled against the (patched) L2ClientDat engine
Write-Host '== dat-bridge' -ForegroundColor Yellow
$Engine = if ($env:L2STUDIO_ENGINE) { Join-Path $env:L2STUDIO_ENGINE 'dist\libs\L2ClientDat.jar' } else { Join-Path $Root 'tools\L2ClientDat\dist\libs\L2ClientDat.jar' }
if (-not (Test-Path -LiteralPath $Engine)) { throw "L2ClientDat engine is missing: $Engine (see dat-bridge\README.md)" }
$bout = Join-Path $Root 'dat-bridge\out'
if (Test-Path $bout) { Remove-Item -LiteralPath $bout -Recurse -Force }
New-Item -ItemType Directory -Force -Path $bout | Out-Null
& "$Jdk\javac.exe" -encoding UTF-8 -cp $Engine -d $bout @(Get-ChildItem -LiteralPath (Join-Path $Root 'dat-bridge\src') -Recurse -Filter '*.java' | ForEach-Object { $_.FullName })
if ($LASTEXITCODE -ne 0) { throw 'dat-bridge javac failed' }
& "$Jdk\jar.exe" cf (Join-Path $Root 'dat-bridge\dat-bridge.jar') -C $bout .
if ($LASTEXITCODE -ne 0) { throw 'dat-bridge jar failed' }
Write-Host 'OK: dat-bridge\dat-bridge.jar' -ForegroundColor Green

if ($Test) {
    Write-Host '== self test (copies of client files)' -ForegroundColor Yellow
    $tout = Join-Path $Root 'backend\out-test'
    if (Test-Path $tout) { Remove-Item -LiteralPath $tout -Recurse -Force }
    New-Item -ItemType Directory -Force -Path $tout | Out-Null
    $tsrc = @(Get-ChildItem -LiteralPath (Join-Path $Root 'backend\test') -Recurse -Filter '*.java' | ForEach-Object { $_.FullName })
    & "$Jdk\javac.exe" -encoding UTF-8 -cp "$out;$CP" -d $tout @tsrc
    if ($LASTEXITCODE -ne 0) { throw 'test javac failed' }
    $cfg = Get-Content (Join-Path $Root 'data\config.json') -Raw | ConvertFrom-Json
    $work = Join-Path $env:TEMP 'l2studio-selftest'
    & "$Jdk\java.exe" --enable-native-access=ALL-UNNAMED -cp "$tout;$out;$CP" l2studio.SelfTest $cfg.clientDir $work $Root $cfg.serverDir
    if ($LASTEXITCODE -ne 0) { throw 'SELF TEST FAILED' }
}
