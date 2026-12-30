# Compilar o L2 Studio a partir do código-fonte

O estúdio é distribuído sob a GPL-3.0-or-later (`LICENSE`) e o código é totalmente
aberto. Não é obrigatório compilar: o pacote pronto é publicado ao lado do
código-fonte. Este arquivo é para quem quer compilar por conta própria ou melhorar o
estúdio.

## O que é preciso

| O quê | Versão | Para quê |
|---|---|---|
| JDK | 27 (testado com Temurin 27.0.1) | backend, dat-bridge, runtime do pacote (`jlink`) |
| Node.js + npm | 20+ | interface (React, TypeScript, Vite) |
| Apache Ant | 1.10+ | compilar o motor L2ClientDat |
| Windows 10/11, PowerShell 5.1 | | `build.ps1`, `release.ps1`, instalador |

Coloque o JDK em `tools\jdk-27.0.1.1+4\` (ou defina `L2STUDIO_JDK`).
Coloque o motor em `tools\L2ClientDat\` (ou defina `L2STUDIO_ENGINE`).

## O motor L2ClientDat (GPL-3.0)

O código com as correções de gravação está aqui: `third-party\L2ClientDat\`.

1. Execute o `ant` nessa pasta (JAVA_HOME = JDK 27).
2. Extraia o `third-party\build\L2ClientDat.zip` gerado em
   `tools\L2ClientDat\dist\`.

O resultado: `tools\L2ClientDat\dist\libs\L2ClientDat.jar`, com as pastas `config`,
`data` e `images` ao lado de `libs`.

O original é https://github.com/MobiusDevelopment/L2ClientDat no commit `fa94655`; a
diferença está em `dat-bridge\l2clientdat-fixes.patch`.

## Compilação

```
powershell -ExecutionPolicy Bypass -File .\build.ps1
```

`tsc` (strict) + Vite → `web\dist`; `javac -Werror` → `backend\studio.jar`;
dat-bridge → `dat-bridge\dat-bridge.jar`. As bibliotecas l2io, l2tool e jsquish (MIT)
ficam em `backend\lib`.

Os testes (`-Test`) trabalham com cópias de arquivos e precisam de um
`data\config.json` configurado com os caminhos de um cliente e de um servidor High Five:
primeiro abra o estúdio e informe os caminhos em Configurações.

## Traduções

O idioma de origem é o russo: o texto russo no código é a chave. Os dicionários são
`web\src\i18n\*.json` (interface) e `backend\src\l2studio\core\*.json` (serviço). A
compilação verifica se todos os textos estão traduzidos e se os marcadores `{0}`
coincidem; para rodar só essa verificação: `node web\scripts\i18n-check.mjs`. Os textos
do instalador estão em `installer\*.ps1` e `installer\INSTALL.txt`. Depois de editar
`docs\`, execute `python docs\build-docs.py`.

## Pacote de distribuição

```
powershell -ExecutionPolicy Bypass -File .\release.ps1
```

Compila (com testes) a pasta `release\L2Studio-<versão>\` com Java próprio (`jlink`),
instalador e licenças, compacta em `L2Studio-<versão>.zip` e gera o pacote de
código-fonte `L2Studio-<versão>-src.zip` (código do estúdio e do motor corrigido). O
pacote de código-fonte precisa do git.

O `build.ps1` não sobrescreve um `studio.jar` em execução: feche o estúdio antes de
compilar. Para executar sem empacotar, use o `Start.bat`.
