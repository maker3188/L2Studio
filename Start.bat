@echo off
rem Copyright (C) 2026 MakerKlaus, MakerKlausDev@proton.me
rem SPDX-License-Identifier: GPL-3.0-or-later
rem L2 Studio (start from the source folder): local service on 127.0.0.1 + app window.
rem Uses the JDK bundled in tools\ (the system Java is not touched). Log: data\studio.log
set "HERE=%~dp0"
start "" "%HERE%tools\jdk-27.0.1.1+4\bin\javaw.exe" -jar "%HERE%backend\studio.jar" --open --log
