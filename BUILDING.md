# Building L2 Studio from source

The studio is licensed under GPL-3.0-or-later (`LICENSE`) and its source code is
fully open. You do not have to build it: a ready archive is published next to the
source. This file is for those who want to build it themselves or extend it.

## What you need

| What | Version | Why |
|---|---|---|
| JDK | 27 (tested with Temurin 27.0.1) | backend, dat-bridge, runtime for the archive (`jlink`) |
| Node.js + npm | 20+ | interface (React, TypeScript, Vite) |
| Apache Ant | 1.10+ | building the L2ClientDat engine |
| Windows 10/11, PowerShell 5.1 | | `build.ps1`, `release.ps1`, the installer |

Put the JDK in `tools\jdk-27.0.1.1+4\` (or set `L2STUDIO_JDK`).
Put the engine in `tools\L2ClientDat\` (or set `L2STUDIO_ENGINE`).

## The L2ClientDat engine (GPL-3.0)

The source with the write fixes is here: `third-party\L2ClientDat\`.

1. Run `ant` in that folder (JAVA_HOME = JDK 27).
2. Unpack the resulting `third-party\build\L2ClientDat.zip` into
   `tools\L2ClientDat\dist\`.

The result: `tools\L2ClientDat\dist\libs\L2ClientDat.jar` with the `config`, `data`
and `images` folders beside `libs`.

The original is https://github.com/MobiusDevelopment/L2ClientDat at commit
`fa94655`; the difference is `dat-bridge\l2clientdat-fixes.patch`.

## Build

```
powershell -ExecutionPolicy Bypass -File .\build.ps1
```

`tsc` (strict) + Vite → `web\dist`; `javac -Werror` → `backend\studio.jar`;
dat-bridge → `dat-bridge\dat-bridge.jar`. The libraries l2io, l2tool and jsquish
(MIT) are in `backend\lib`.

The tests (`-Test`) work on copies of files and need a configured
`data\config.json` with paths to a High Five client and server: start the studio
first and set the paths in Settings.

## Translations

The source language is Russian: the Russian text in the code is the key. The
dictionaries are `web\src\i18n\*.json` (interface) and
`backend\src\l2studio\core\*.json` (service). The build checks that every text is
translated and that the `{0}` placeholders match; run the check alone with
`node web\scripts\i18n-check.mjs`. The installer texts are in
`installer\*.ps1` and `installer\INSTALL.txt`. After editing `docs\`, run
`python docs\build-docs.py`.

## Release archive

```
powershell -ExecutionPolicy Bypass -File .\release.ps1
```

Builds (with tests) the folder `release\L2Studio-<version>\` with its own Java
(`jlink`), installer and licenses, packs it into `L2Studio-<version>.zip`, and
makes the source archive `L2Studio-<version>-src.zip` (source of the studio and
of the patched engine). Packing the source needs git.

`build.ps1` does not overwrite a running `studio.jar`: close the studio before
building. To run a build without packaging, use `Start.bat`.
