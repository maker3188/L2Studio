# Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
# SPDX-License-Identifier: GPL-3.0-or-later
# L2 Studio uninstaller. Run Uninstall.bat from the installation folder (it runs a copy of this script from %TEMP%).
# Removes what the installer put there: the program folder, the shortcuts and the "Apps & features" entry.
# The data of the studio (journal of changes, file backups, database copies, projects) is kept unless you say otherwise.
# It never touches a game server, a client, MariaDB or the game database.
#   -Target <folder>     the installation to remove (Uninstall.bat passes it)
#   -Data keep|delete    what to do with the data without asking (default when -Silent: keep)
#   -Silent              no questions
#   -Lang ru|en|pt-BR    language (default: the one saved by the studio, else the language of Windows)
param(
    [string]$Target = '',
    [ValidateSet('', 'keep', 'delete')][string]$Data = '',
    [switch]$Silent,
    [ValidateSet('', 'ru', 'en', 'pt-BR')][string]$Lang = ''
)
$ErrorActionPreference = 'Stop'
try { [Console]::OutputEncoding = [Text.Encoding]::UTF8 } catch { }
$Name = 'L2 Studio'
$RegKey = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\L2Studio'

# ---------------------------------------------------------------- language: -Lang, then the choice saved by the studio, then Windows
function Pick-Lang([string]$folder) {
    if ($Lang) { return $Lang }
    $f = if ($folder) { Join-Path $folder 'data\language.txt' } else { '' }
    if ($f -and (Test-Path -LiteralPath $f)) {
        $l = ([string](Get-Content -LiteralPath $f -Raw)).Trim()
        if (@('ru', 'en', 'pt-BR') -contains $l) { return $l }
    }
    switch ([Globalization.CultureInfo]::CurrentUICulture.TwoLetterISOLanguageName) {
        { $_ -in 'ru', 'uk', 'be', 'kk' } { return 'ru' }
        'pt' { return 'pt-BR' }
        default { return 'en' }
    }
}
function Tr([string]$ru, [string]$en, [string]$pt) { if ($script:L -eq 'ru') { return $ru } elseif ($script:L -eq 'pt-BR') { return $pt } else { return $en } }
$script:L = Pick-Lang $Target

function Say([string]$t, [string]$c = 'Gray') { Write-Host $t -ForegroundColor $c }
function Fail([string]$t) { Say (Tr "Не удалил: $t" "Not uninstalled: $t" "Não desinstalado: $t") 'Red'; if (-not $Silent) { Read-Host (Tr 'Нажмите Enter, чтобы закрыть' 'Press Enter to close' 'Pressione Enter para fechar') | Out-Null }; exit 1 }
function Full([string]$p) { return [IO.Path]::GetFullPath($p).TrimEnd('\') }
function Inside([string]$child, [string]$parent) { return $child.Equals($parent, 'OrdinalIgnoreCase') -or $child.StartsWith($parent + '\', 'OrdinalIgnoreCase') }
function Size-Of([string]$p) { return (Get-ChildItem -LiteralPath $p -Recurse -File -Force -ErrorAction SilentlyContinue | Measure-Object Length -Sum).Sum }
function Mb($b) { return [math]::Round(([double]$b) / 1MB, 1) }

Say ''
Say (Tr "$Name — удаление" "$Name — uninstall" "$Name — desinstalação") 'Yellow'
Say ''
if (-not $Target) { Fail (Tr 'Запустите Uninstall.bat из папки, куда студия установлена.' 'Run Uninstall.bat from the folder where the studio is installed.' 'Execute o Uninstall.bat na pasta onde o estúdio está instalado.') }
try { $T = Full $Target } catch { Fail (Tr "Неверный путь: $Target" "Invalid path: $Target" "Caminho inválido: $Target") }
Set-Location -LiteralPath $env:TEMP

# ---------------------------------------------------------------- is this really an installation of the studio?
if (-not (Test-Path -LiteralPath (Join-Path $T '.l2studio-install'))) {
    Fail (Tr "В $T нет метки установки L2 Studio. Это не установленная студия (например, распакованный архив) — удалять там нечего. Запустите Uninstall.bat из папки установки." "$T has no L2 Studio installation mark. It is not an installed studio (for example, an unpacked archive), so there is nothing to uninstall. Run Uninstall.bat from the installation folder." "$T não tem a marca de instalação do L2 Studio. Não é um estúdio instalado (por exemplo, é um pacote extraído), então não há o que desinstalar. Execute o Uninstall.bat na pasta de instalação.")
}
if ((Test-Path -LiteralPath (Join-Path $T '.git')) -or (Test-Path -LiteralPath (Join-Path $T 'backend\src'))) {
    Fail (Tr "$T — папка с исходниками студии. Её я не удаляю." "$T is a folder with the studio source code. It will not be deleted." "$T é uma pasta com o código-fonte do estúdio. Ela não será apagada.")
}
if ([IO.Path]::GetPathRoot($T).TrimEnd('\').Equals($T, 'OrdinalIgnoreCase')) { Fail (Tr 'Корень диска не удаляется.' 'The root of a drive cannot be deleted.' 'A raiz do disco não pode ser apagada.') }

# ---------------------------------------------------------------- what the studio knows about (read-only): projects and their folders
$dataDir = Join-Path $T 'data'
$projectDirs = @($dataDir)
$pj = Join-Path $dataDir 'projects.json'
if (Test-Path -LiteralPath $pj) {
    try {
        foreach ($p in (Get-Content -LiteralPath $pj -Raw -Encoding UTF8 | ConvertFrom-Json).projects) {
            if ($p.dir -and $p.dir -match '^projects/p[a-z0-9]+$') { $projectDirs += (Join-Path $dataDir ($p.dir -replace '/', '\')) }
        }
    } catch { }
}
$protected = @(); $sandboxes = @()
foreach ($pd in $projectDirs) {
    $cf = Join-Path $pd 'config.json'
    if (-not (Test-Path -LiteralPath $cf)) { continue }
    try { $c = Get-Content -LiteralPath $cf -Raw -Encoding UTF8 | ConvertFrom-Json } catch { continue }
    foreach ($k in 'serverDir', 'clientDir', 'mariadbDir', 'myIni', 'secretsFile', 'mobiusDistDir') {
        $v = [string]$c.$k
        if ($v -and (Inside (Full $v) $T)) { $protected += "$k = $v" }
    }
    $sb = [string]$c.sandboxDir
    if ($sb -and -not (Inside (Full $sb) $T) -and ((Test-Path -LiteralPath (Join-Path $sb 'sandbox.json')) -or (Test-Path -LiteralPath (Join-Path $sb '.l2studio-sandbox')))) { $sandboxes += (Full $sb) }
}
if ($protected.Count -gt 0) {
    Fail ((Tr "Внутри папки студии лежит то, что студии не принадлежит:`n  " "The studio folder contains things that do not belong to the studio:`n  " "Dentro da pasta do estúdio há coisas que não pertencem a ele:`n  ") + ($protected -join "`n  ") + (Tr "`nПеренесите это в другое место (в «Настройках» укажите новые пути) и повторите. Ничего не удалено." "`nMove them elsewhere (set the new paths in Settings) and try again. Nothing was deleted." "`nMova para outro lugar (informe os novos caminhos em Configurações) e tente de novo. Nada foi apagado."))
}
$sandboxes = @($sandboxes | Select-Object -Unique)

# ---------------------------------------------------------------- is something of this folder still running?
$running = @(Get-CimInstance Win32_Process | Where-Object { $_.CommandLine -and $_.CommandLine.Contains($T) -and $_.Name -notin 'powershell.exe', 'cmd.exe', 'conhost.exe' })
$others = @($running | Where-Object { $_.CommandLine -notmatch 'studio\.jar|dat-bridge|L2ClientDat|chrome-profile|edge-profile' })
if ($others.Count -gt 0) {
    Fail ((Tr 'Из папки студии запущено: ' 'Running from the studio folder: ' 'Em execução a partir da pasta do estúdio: ') + (($others | ForEach-Object { $_.Name }) -join ', ') + (Tr ". Скорее всего, это игровой сервер или база, запущенные из студии на её Java. Остановите их (Shutdown в окне гейма или «Остановить всё» в студии) и повторите: иначе сервер выключится без сохранения." ". Most likely it is the game server or the database, started from the studio on its Java. Stop them (Shutdown in the game server window or 'Stop all' in the studio) and try again: otherwise the server would be killed without saving." ". Provavelmente é o game server ou o banco, iniciados pelo estúdio com o Java dele. Pare-os (Shutdown na janela do game server ou 'Parar tudo' no estúdio) e tente de novo: senão o servidor seria encerrado sem salvar."))
}

# ---------------------------------------------------------------- what will happen
$dataSize = if (Test-Path -LiteralPath $dataDir) { Size-Of $dataDir } else { 0 }
$progSize = (Size-Of $T) - $dataSize
Say (Tr "Установка: $T" "Installation: $T" "Instalação: $T")
Say ((Tr "  программа: {0} МБ; данные студии (журнал правок, бэкапы файлов, копии базы, проекты): {1} МБ" "  program: {0} MB; studio data (journal of changes, file backups, database copies, projects): {1} MB" "  programa: {0} MB; dados do estúdio (histórico, backups de arquivos, cópias do banco, projetos): {1} MB") -f (Mb $progSize), (Mb $dataSize))
Say ''
Say (Tr 'Будет удалено: программа студии (с её Java и движком .dat), ярлыки, запись в «Приложениях».' 'Will be removed: the studio program (with its Java and .dat engine), the shortcuts, the entry in Windows “Apps”.' 'Será removido: o programa do estúdio (com o Java e o motor de .dat), os atalhos e o registro em “Aplicativos” do Windows.')
Say (Tr 'НЕ будет тронуто: сервер, клиент игры, MariaDB и база игры, ваши файлы.' 'Will NOT be touched: the server, the game client, MariaDB and the game database, your files.' 'NÃO será tocado: o servidor, o cliente do jogo, o MariaDB e o banco do jogo, seus arquivos.') 'Green'
if ($sandboxes.Count -gt 0) { Say ((Tr 'Песочницы студии вне её папки: ' 'Sandboxes of the studio outside its folder: ' 'Sandboxes do estúdio fora da pasta dele: ') + ($sandboxes -join '; ')) }

$mode = $Data
if (-not $mode) {
    if ($Silent -or $dataSize -eq 0) { $mode = 'keep' }
    else {
        Say ''
        Say (Tr 'Что сделать с данными студии?' 'What should be done with the studio data?' 'O que fazer com os dados do estúdio?')
        Say (Tr '  1) Оставить (по умолчанию). Новая установка в эту же папку подхватит журнал, бэкапы и проекты.' '  1) Keep (default). A new installation in the same folder picks up the journal, backups and projects.' '  1) Manter (padrão). Uma nova instalação na mesma pasta aproveita o histórico, os backups e os projetos.')
        Say (Tr '  2) Удалить всё, включая бэкапы правок и копии базы. Отменить правки потом будет нельзя.' '  2) Delete everything, including file backups and database copies. Changes can no longer be undone after that.' '  2) Apagar tudo, inclusive os backups e as cópias do banco. Depois não será possível desfazer as alterações.')
        $a = (Read-Host (Tr 'Выбор [1]' 'Choice [1]' 'Opção [1]')).Trim()
        $mode = if ($a -eq '2') { 'delete' } else { 'keep' }
    }
}
if (-not $Silent) {
    Say ''
    $q = if ($mode -eq 'delete') { if ($sandboxes.Count) { Tr 'Удалить студию, ВСЕ её данные и песочницы?' 'Uninstall the studio and delete ALL its data and the sandboxes?' 'Desinstalar o estúdio e apagar TODOS os dados e os sandboxes?' } else { Tr 'Удалить студию и ВСЕ её данные?' 'Uninstall the studio and delete ALL its data?' 'Desinstalar o estúdio e apagar TODOS os dados?' } } else { (Tr 'Удалить студию (данные останутся)?' 'Uninstall the studio (the data stays)?' 'Desinstalar o estúdio (os dados ficam)?') }
    $a = (Read-Host "$q [$(Tr 'д/Н' 'y/N' 's/N')]").Trim().ToLowerInvariant()
    if (@('д', 'да', 'y', 'yes', 's', 'sim') -notcontains $a) { Say (Tr 'Отменено, ничего не удалено.' 'Cancelled, nothing was deleted.' 'Cancelado, nada foi apagado.') 'Yellow'; exit 0 }
}

# ---------------------------------------------------------------- remove
if ($running.Count -gt 0) {
    Say (Tr 'Закрываю окно и сервис студии …' 'Closing the studio window and service …' 'Fechando a janela e o serviço do estúdio …')
    $running | ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
    Start-Sleep -Seconds 2
}

function Remove-Lnk([string]$path) {
    if (-not (Test-Path -LiteralPath $path)) { return }
    try {
        $s = (New-Object -ComObject WScript.Shell).CreateShortcut($path)
        if ((Inside ([string]$s.TargetPath) $T) -or ([string]$s.Arguments).Contains($T)) { Remove-Item -LiteralPath $path -Force; Say (Tr "  ярлык удалён: $path" "  shortcut removed: $path" "  atalho removido: $path") }
    } catch { }
}
Remove-Lnk (Join-Path ([Environment]::GetFolderPath('Desktop')) "$Name.lnk")
$menu = Join-Path ([Environment]::GetFolderPath('Programs')) $Name
Remove-Lnk (Join-Path $menu "$Name.lnk")
foreach ($n in "Удалить $Name", "Uninstall $Name", "Desinstalar $Name") { Remove-Lnk (Join-Path $menu "$n.lnk") }
if ((Test-Path -LiteralPath $menu) -and @(Get-ChildItem -LiteralPath $menu -Force).Count -eq 0) { Remove-Item -LiteralPath $menu -Force }
if (Test-Path $RegKey) {
    $loc = [string](Get-ItemProperty -LiteralPath $RegKey -ErrorAction SilentlyContinue).InstallLocation
    if ($loc -and (Full $loc).Equals($T, 'OrdinalIgnoreCase')) { Remove-Item -LiteralPath $RegKey -Recurse -Force; Say (Tr '  запись в «Приложениях» удалена' '  entry in Windows “Apps” removed' '  registro em “Aplicativos” removido') }
}

if ($mode -eq 'delete') {
    foreach ($sb in $sandboxes) { if (Test-Path -LiteralPath $sb) { Remove-Item -LiteralPath $sb -Recurse -Force -ErrorAction SilentlyContinue; Say (Tr "  песочница удалена: $sb" "  sandbox deleted: $sb" "  sandbox apagado: $sb") } }
    Remove-Item -LiteralPath $T -Recurse -Force -ErrorAction SilentlyContinue
    if (Test-Path -LiteralPath $T) { Say (Tr "  Не всё удалилось в $T (файлы заняты). Закройте программы и удалите папку вручную." "  Not everything in $T could be deleted (files in use). Close the programs and delete the folder by hand." "  Nem tudo em $T pôde ser apagado (arquivos em uso). Feche os programas e apague a pasta manualmente.") 'Yellow' } else { Say (Tr "  папка удалена: $T" "  folder deleted: $T" "  pasta apagada: $T") }
} else {
    # keep data\: remove the program and what can be rebuilt (caches, window profile, logs)
    Get-ChildItem -LiteralPath $T -Force | Where-Object { $_.Name -ne 'data' } | ForEach-Object { Remove-Item -LiteralPath $_.FullName -Recurse -Force -ErrorAction SilentlyContinue }
    foreach ($x in 'chrome-profile', 'edge-profile', 'logs', 'studio.log') {
        $f = Join-Path $dataDir $x
        if (Test-Path -LiteralPath $f) { Remove-Item -LiteralPath $f -Recurse -Force -ErrorAction SilentlyContinue }
    }
    Say (Tr "  программа удалена, данные оставлены: $dataDir" "  program removed, data kept: $dataDir" "  programa removido, dados mantidos: $dataDir")
}

Say ''
Say (Tr 'Готово. Сервер, клиент и база не тронуты.' 'Done. The server, the client and the database were not touched.' 'Pronto. O servidor, o cliente e o banco não foram tocados.') 'Green'
if ($mode -eq 'keep' -and $dataSize -gt 0) { Say (Tr "Чтобы вернуть студию вместе с журналом и бэкапами: установите её в ту же папку ($T)." "To bring the studio back with its journal and backups: install it in the same folder ($T)." "Para ter o estúdio de volta com histórico e backups: instale-o na mesma pasta ($T).") }
try { Remove-Item -LiteralPath $PSCommandPath -Force -ErrorAction SilentlyContinue } catch { }
if (-not $Silent) { Read-Host (Tr 'Нажмите Enter, чтобы закрыть' 'Press Enter to close' 'Pressione Enter para fechar') | Out-Null }
