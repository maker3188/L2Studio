@echo off
rem Copyright (C) 2026 MakerKlaus, MakerKlausDev@proton.me
rem SPDX-License-Identifier: GPL-3.0-or-later
rem L2 Studio uninstaller: run from the installation folder. It works from a copy in %TEMP%, because it deletes this folder.
chcp 65001 >nul
set "HERE=%~dp0"
set "COPY_PS=%TEMP%\l2studio-uninstall.ps1"
copy /y "%HERE%Uninstall.ps1" "%COPY_PS%" >nul
if errorlevel 1 (
  echo Could not prepare the uninstall. Check that Uninstall.ps1 is next to this file.
  pause
  exit /b 1
)
powershell -NoProfile -ExecutionPolicy Bypass -File "%COPY_PS%" -Target "%HERE:~0,-1%" %* & exit /b
