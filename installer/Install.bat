@echo off
rem Copyright (C) 2026 MakerKlaus, MakerKlausDev@proton.me
rem SPDX-License-Identifier: GPL-3.0-or-later
rem L2 Studio installer: run from the unpacked archive. Options are passed on (-Target <folder>, -Silent ...).
chcp 65001 >nul
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0Install.ps1" %*
