# Сборка L2 Studio из исходников

Студия распространяется под GPL-3.0-or-later (`LICENSE`), исходный код открыт целиком.
Готовый архив собирать не обязательно — он лежит рядом с исходниками; этот файл
для тех, кто хочет собрать сам или доработать студию.

## Что нужно

| Что | Версия | Зачем |
|---|---|---|
| JDK | 27 (проверено на Temurin 27.0.1) | backend, dat-bridge, runtime для архива (`jlink`) |
| Node.js + npm | 20+ | интерфейс (React, TypeScript, Vite) |
| Apache Ant | 1.10+ | сборка движка L2ClientDat |
| Windows 10/11, PowerShell 5.1 | | скрипты `build.ps1`, `release.ps1`, установщик |

JDK положите в `tools\jdk-27.0.1.1+4\` (или задайте `L2STUDIO_JDK`).
Движок — в `tools\L2ClientDat\` (или `L2STUDIO_ENGINE`).

## Движок L2ClientDat (GPL-3.0)

Исходник с исправлениями записи лежит здесь: `third-party\L2ClientDat\`.

1. Запустите в этой папке `ant` (JAVA_HOME = JDK 27).
2. Распакуйте полученный `third-party\build\L2ClientDat.zip` в
   `tools\L2ClientDat\dist\`.

Итог: `tools\L2ClientDat\dist\libs\L2ClientDat.jar`, рядом с `libs` папки `config`,
`data` и `images`.

Оригинал — https://github.com/MobiusDevelopment/L2ClientDat, коммит `fa94655`;
отличия — в `dat-bridge\l2clientdat-fixes.patch`.

## Сборка

```
powershell -ExecutionPolicy Bypass -File .\build.ps1
```

`tsc` (strict) + Vite → `web\dist`; `javac -Werror` → `backend\studio.jar`;
dat-bridge → `dat-bridge\dat-bridge.jar`. Библиотеки l2io, l2tool, jsquish (MIT) лежат
в `backend\lib`.

Тесты (`-Test`) работают на копиях файлов и требуют настроенный `data\config.json` с путями к клиенту и серверу
High Five: сначала запустите студию и задайте пути в «Настройках».

## Релиз-архив

```
powershell -ExecutionPolicy Bypass -File .\release.ps1
```

Собирает (с тестами) папку `release\L2Studio-<версия>\` с собственной Java
(`jlink`), установщиком и лицензиями, пакует её в `L2Studio-<версия>.zip`
и делает архив исходников `L2Studio-<версия>-src.zip` (исходники
студии и пропатченного движка). Упаковка исходников требует git.

`build.ps1` не перезапишет запущенный `studio.jar`: перед сборкой закройте
студию. Запуск собранного без упаковки — `Start.bat`.
