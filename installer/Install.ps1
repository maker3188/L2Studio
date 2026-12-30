# Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
# SPDX-License-Identifier: GPL-3.0-or-later
# L2 Studio installer. Run Install.bat from the unpacked archive.
# Installs the studio (with its own Java and DAT engine) into a folder of its own, makes shortcuts, registers it in
# "Apps & features" and checks that it starts. It never touches a game server, a client or a database.
#   -Target <folder>   install here (default: %LOCALAPPDATA%\L2Studio)
#   -Silent            no questions (defaults), for scripts
#   -NoShortcuts  -NoSmoke  -NoLaunch
#   -Lang ru|en|pt-BR  language (default: the one saved by the studio, else the language of Windows)
param(
    [string]$Target = '',
    [switch]$Silent,
    [switch]$NoShortcuts,
    [switch]$NoSmoke,
    [switch]$NoLaunch,
    [ValidateSet('', 'ru', 'en', 'pt-BR')][string]$Lang = ''
)
$ErrorActionPreference = 'Stop'
try { [Console]::OutputEncoding = [Text.Encoding]::UTF8 } catch { }
$Src = $PSScriptRoot.TrimEnd('\')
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
# the uninstall shortcut is named in the language of the installation; all names are known so that an update can rename it
$UnNames = @{ 'ru' = "Удалить $Name"; 'en' = "Uninstall $Name"; 'pt-BR' = "Desinstalar $Name" }
$UnName = $UnNames[$script:L]

function Say([string]$t, [string]$c = 'Gray') { Write-Host $t -ForegroundColor $c }
function Fail([string]$t) { Say (Tr "Ошибка: $t" "Error: $t" "Erro: $t") 'Red'; if (-not $Silent) { Read-Host (Tr 'Нажмите Enter, чтобы закрыть' 'Press Enter to close' 'Pressione Enter para fechar') | Out-Null }; exit 1 }
function Ask([string]$q, [bool]$defInteractive, [bool]$defSilent) {
    if ($Silent) { return $defSilent }
    $hint = if ($defInteractive) { Tr 'Д/н' 'Y/n' 'S/n' } else { Tr 'д/Н' 'y/N' 's/N' }
    $a = (Read-Host "$q [$hint]").Trim().ToLowerInvariant()
    if ($a -eq '') { return $defInteractive }
    return @('д', 'да', 'y', 'yes', 's', 'sim') -contains $a
}
function Full([string]$p) { return [IO.Path]::GetFullPath($p).TrimEnd('\') }
function Inside([string]$child, [string]$parent) { return $child.Equals($parent, 'OrdinalIgnoreCase') -or $child.StartsWith($parent + '\', 'OrdinalIgnoreCase') }

# ---------------------------------------------------------------- what we are installing
foreach ($f in 'runtime\bin\javaw.exe', 'backend\studio.jar', 'web\dist\index.html', 'dat-bridge\dat-bridge.jar', 'engine\L2ClientDat\libs\L2ClientDat.jar') {
    if (-not (Test-Path -LiteralPath (Join-Path $Src $f))) { Fail (Tr "В архиве нет $f. Распакуйте архив целиком и запустите Install.bat из распакованной папки." "The archive has no $f. Unpack the whole archive and run Install.bat from the unpacked folder." "Falta $f no pacote. Extraia o arquivo inteiro e execute o Install.bat na pasta extraída.") }
}
$Version = if (Test-Path -LiteralPath (Join-Path $Src 'VERSION.txt')) { (Get-Content -LiteralPath (Join-Path $Src 'VERSION.txt') -Raw).Trim() } else { '?' }
Say ''
Say (Tr "$Name $Version — установка" "$Name $Version — installation" "$Name $Version — instalação") 'Yellow'
Say ''

# ---------------------------------------------------------------- where
$default = Join-Path $env:LOCALAPPDATA 'L2Studio'
if (-not $Target) {
    if ($Silent) { $Target = $default }
    else {
        Say (Tr 'Студия ставится в отдельную папку и несёт с собой Java и движок для .dat.' 'The studio is installed in its own folder and brings its own Java and .dat engine.' 'O estúdio é instalado em uma pasta própria e já traz o Java e o motor de .dat.')
        Say (Tr 'Сервер и клиент игры она не копирует и не меняет: они остаются там, где лежат.' 'It does not copy or change the server and the game client: they stay where they are.' 'Ele não copia nem altera o servidor e o cliente do jogo: eles ficam onde estão.')
        $in = (Read-Host (Tr "Папка установки [$default]" "Installation folder [$default]" "Pasta de instalação [$default]")).Trim().Trim('"')
        $Target = if ($in) { $in } else { $default }
    }
}
try { $T = Full $Target } catch { Fail (Tr "Неверный путь: $Target" "Invalid path: $Target" "Caminho inválido: $Target") }
if (-not [IO.Path]::IsPathRooted($T)) { Fail (Tr 'Нужен полный путь, например C:\L2Studio' 'A full path is needed, for example C:\L2Studio' 'É preciso um caminho completo, por exemplo C:\L2Studio') }
if ([IO.Path]::GetPathRoot($T).TrimEnd('\').Equals($T, 'OrdinalIgnoreCase')) { Fail (Tr 'Корень диска нельзя: выберите папку.' 'The root of a drive cannot be used: choose a folder.' 'A raiz do disco não pode ser usada: escolha uma pasta.') }
if ((Inside $T $Src) -or (Inside $Src $T)) { Fail (Tr "Папка установки и папка с архивом не должны лежать одна внутри другой ($T)." "The installation folder and the unpacked archive must not be inside one another ($T)." "A pasta de instalação e a pasta extraída não podem ficar uma dentro da outra ($T).") }

$script:L = Pick-Lang $T
$UnName = $UnNames[$script:L]
$isUpgrade = Test-Path -LiteralPath (Join-Path $T '.l2studio-install')
if (Test-Path -LiteralPath $T) {
    if ((Test-Path -LiteralPath (Join-Path $T '.git')) -or (Test-Path -LiteralPath (Join-Path $T 'backend\src'))) {
        Fail (Tr "$T — это папка с исходниками студии. Туда ставить нельзя, выберите другую." "$T is a folder with the studio source code. It cannot be used, choose another one." "$T é uma pasta com o código-fonte do estúdio. Não é possível instalar nela, escolha outra.")
    }
    $items = @(Get-ChildItem -LiteralPath $T -Force)
    $leftover = ($items.Count -gt 0) -and (@($items | Where-Object { $_.Name -ne 'data' }).Count -eq 0)   # data of a removed installation
    if ($items.Count -gt 0 -and -not $isUpgrade -and -not $leftover) {
        Fail (Tr "Папка $T не пуста и это не установка L2 Studio. Выберите пустую или новую папку." "The folder $T is not empty and is not an L2 Studio installation. Choose an empty or new folder." "A pasta $T não está vazia e não é uma instalação do L2 Studio. Escolha uma pasta vazia ou nova.")
    }
    if ($isUpgrade) { Say (Tr "Найдена установка в ${T}: программа будет обновлена, ваши данные (data) сохранятся." "Found an installation in ${T}: the program will be updated, your data (data) is kept." "Instalação encontrada em ${T}: o programa será atualizado, seus dados (data) serão mantidos.") 'Cyan' }
    elseif ($leftover) { Say (Tr "В $T остались данные прежней установки (data): студия подхватит их." "$T holds the data of a previous installation (data): the studio will pick it up." "Em $T há dados de uma instalação anterior (data): o estúdio vai aproveitá-los.") 'Cyan' }
}
$hadData = Test-Path -LiteralPath (Join-Path $T 'data')

# ---------------------------------------------------------------- a studio of this folder must not be running
$jar = Join-Path $T 'backend\studio.jar'
$running = @(Get-CimInstance Win32_Process | Where-Object { $_.CommandLine -and $_.CommandLine.Contains($T) -and $_.Name -notin 'powershell.exe', 'cmd.exe', 'conhost.exe' })
$others = @($running | Where-Object { $_.CommandLine -notmatch 'studio\.jar|dat-bridge|L2ClientDat|chrome-profile|edge-profile' })
if ($others.Count -gt 0) {
    Fail ((Tr "Из папки $T запущено: " "Running from ${T}: " "Em execução a partir de ${T}: ") + (($others | ForEach-Object { $_.Name }) -join ', ') + (Tr '. Остановите сервер в студии («Остановить всё») и повторите.' '. Stop the server in the studio (“Stop all”) and try again.' '. Pare o servidor no estúdio (“Parar tudo”) e tente de novo.'))
}
if ($running.Count -gt 0) {
    if (-not (Ask (Tr 'Студия из этой папки запущена. Закрыть её и продолжить?' 'The studio of this folder is running. Close it and continue?' 'O estúdio desta pasta está aberto. Fechar e continuar?') $true $true)) { Fail (Tr 'Установка отменена.' 'Installation cancelled.' 'Instalação cancelada.') }
    $running | ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
    Start-Sleep -Seconds 2
}

# ---------------------------------------------------------------- copy
Say (Tr "Копирую файлы в $T …" "Copying files to $T …" "Copiando arquivos para $T …")
New-Item -ItemType Directory -Force -Path $T | Out-Null
foreach ($d in 'backend', 'web', 'runtime', 'engine', 'dat-bridge', 'docs', 'LICENSES', 'assets') {
    $from = Join-Path $Src $d
    if (-not (Test-Path -LiteralPath $from)) { continue }
    $to = Join-Path $T $d
    if (Test-Path -LiteralPath $to) { Remove-Item -LiteralPath $to -Recurse -Force }
    robocopy $from $to /E /NFL /NDL /NJH /NJS /NP /R:2 /W:1 | Out-Null
    if ($LASTEXITCODE -ge 8) { Fail (Tr "Не удалось скопировать $d (код $LASTEXITCODE)." "Could not copy $d (code $LASTEXITCODE)." "Não foi possível copiar $d (código $LASTEXITCODE).") }
}
Get-ChildItem -LiteralPath $Src -File | ForEach-Object { Copy-Item -LiteralPath $_.FullName -Destination $T -Force }
$global:LASTEXITCODE = 0

# ---------------------------------------------------------------- checks
Say (Tr 'Проверяю, что всё необходимое на месте …' 'Checking that everything needed is in place …' 'Verificando se está tudo no lugar …')
$problems = @()
$java = Join-Path $T 'runtime\bin\java.exe'
$vout = & cmd.exe /c "`"$java`" -version 2>&1"
if ($LASTEXITCODE -eq 0) { Say ((Tr '  Java (внутри студии): ' '  Java (inside the studio): ' '  Java (dentro do estúdio): ') + (($vout | Select-Object -First 1) -replace '\s+$', '')) 'Green' } else { $problems += (Tr 'Java внутри студии не запускается' 'The Java inside the studio does not start' 'O Java do estúdio não inicia') }
if (Test-Path -LiteralPath (Join-Path $T 'engine\L2ClientDat\libs\L2ClientDat.jar')) { Say (Tr '  Движок для .dat клиента: на месте' '  Engine for the client .dat files: in place' '  Motor dos .dat do cliente: no lugar') 'Green' } else { $problems += (Tr 'Нет движка L2ClientDat' 'The L2ClientDat engine is missing' 'Falta o motor L2ClientDat') }
$browsers = @("$env:ProgramFiles\Google\Chrome\Application\chrome.exe", "${env:ProgramFiles(x86)}\Google\Chrome\Application\chrome.exe", "$env:LOCALAPPDATA\Google\Chrome\Application\chrome.exe",
    "${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe", "$env:ProgramFiles\Microsoft\Edge\Application\msedge.exe")
$browser = $browsers | Where-Object { $_ -and (Test-Path -LiteralPath $_) } | Select-Object -First 1
if ($browser) { Say (Tr "  Браузер для окна студии: $(Split-Path $browser -Leaf)" "  Browser for the studio window: $(Split-Path $browser -Leaf)" "  Navegador para a janela do estúdio: $(Split-Path $browser -Leaf)") 'Green' }
else { Say (Tr '  Не найден Google Chrome или Microsoft Edge — в нём открывается окно студии. Установите любой из них.' '  Google Chrome or Microsoft Edge was not found — the studio window opens in it. Install either one.' '  Google Chrome ou Microsoft Edge não encontrado — a janela do estúdio abre nele. Instale um dos dois.') 'Yellow' }

if (-not $NoSmoke -and $problems.Count -eq 0) {
    Say (Tr '  Пробный запуск студии …' '  Test start of the studio …' '  Teste de inicialização do estúdio …')
    $port = 7788
    $p = Start-Process -FilePath (Join-Path $T 'runtime\bin\javaw.exe') -ArgumentList '-jar', "`"$jar`"", '--log' -PassThru -WindowStyle Hidden
    $ok = $false
    for ($i = 0; $i -lt 40 -and -not $ok; $i++) {
        Start-Sleep -Milliseconds 700
        if ($p.HasExited) { break }
        try {
            $cfg = Invoke-RestMethod "http://127.0.0.1:$port/api/config" -Headers @{ 'X-L2Studio' = '1' } -TimeoutSec 3
            if ($cfg.home -and (Full $cfg.home).Equals($T, 'OrdinalIgnoreCase')) { $ok = $true }
        } catch { }
    }
    if ($ok) { Say (Tr '  Студия запускается и отвечает.' '  The studio starts and responds.' '  O estúdio inicia e responde.') 'Green' }
    elseif ($p.HasExited) { Say (Tr '  Пробный запуск пропущен: на порту 7788 уже работает другая копия студии. Закройте её и запустите ярлык.' '  Test start skipped: another copy of the studio is already running on port 7788. Close it and use the shortcut.' '  Teste ignorado: outra cópia do estúdio já está em execução na porta 7788. Feche-a e use o atalho.') 'Yellow' }
    else { $problems += (Tr 'Студия не ответила за 28 секунд (смотрите data\studio.log)' 'The studio did not respond within 28 seconds (see data\studio.log)' 'O estúdio não respondeu em 28 segundos (veja data\studio.log)') }
    if (-not $p.HasExited) { Stop-Process -Id $p.Id -Force -ErrorAction SilentlyContinue }
    $p.WaitForExit(8000) | Out-Null
    Start-Sleep -Seconds 1
    if (-not $hadData) {
        # the test run was the first run: leave the installation exactly as fresh as it was unpacked
        foreach ($d in 'data', 'cache') { $x = Join-Path $T $d; if (Test-Path -LiteralPath $x) { Remove-Item -LiteralPath $x -Recurse -Force -ErrorAction SilentlyContinue } }
    }
}
if ($problems.Count -gt 0) { Fail ((Tr 'Установка не прошла проверку: ' 'The installation did not pass the check: ' 'A instalação não passou na verificação: ') + ($problems -join '; ')) }

# the studio opens in the language of the installer; a choice made in the studio is kept unless -Lang is given
$lf = Join-Path $T 'data\language.txt'
if ($Lang -or -not (Test-Path -LiteralPath $lf)) {
    New-Item -ItemType Directory -Force -Path (Split-Path $lf) | Out-Null
    [IO.File]::WriteAllText($lf, $script:L, [Text.Encoding]::ASCII)
}

# ---------------------------------------------------------------- marker, shortcuts, "Apps & features"
@{ name = 'L2Studio'; version = $Version; installed = (Get-Date -Format 's'); target = $T } | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $T '.l2studio-install') -Encoding UTF8

function New-Lnk([string]$path, [string]$what, [string]$args2, [string]$desc) {
    New-Item -ItemType Directory -Force -Path (Split-Path $path) | Out-Null
    $s = (New-Object -ComObject WScript.Shell).CreateShortcut($path)
    $s.TargetPath = $what; $s.Arguments = $args2; $s.WorkingDirectory = $T
    $s.IconLocation = (Join-Path $T 'assets\l2studio.ico') + ',0'; $s.Description = $desc
    $s.Save()
}
if (-not $NoShortcuts) {
    $desktop = Join-Path ([Environment]::GetFolderPath('Desktop')) "$Name.lnk"
    $doDesktop = $true
    if (Test-Path -LiteralPath $desktop) {
        $old = (New-Object -ComObject WScript.Shell).CreateShortcut($desktop)
        if (-not (Inside ([string]$old.TargetPath) $T) -and -not ([string]$old.Arguments).Contains($T)) {
            $doDesktop = Ask (Tr "Ярлык «$Name» на рабочем столе уже есть и ведёт в другое место ($($old.TargetPath) $($old.Arguments)). Заменить?" "A '$Name' shortcut is already on the desktop and leads elsewhere ($($old.TargetPath) $($old.Arguments)). Replace it?" "Já existe um atalho '$Name' na área de trabalho que aponta para outro lugar ($($old.TargetPath) $($old.Arguments)). Substituir?") $true $false
        }
    }
    $launch = Join-Path $T 'runtime\bin\javaw.exe'
    $largs = "-jar `"$jar`" --open --log"
    if ($doDesktop) { New-Lnk $desktop $launch $largs $Name; Say (Tr "  Ярлык на рабочем столе: $desktop" "  Desktop shortcut: $desktop" "  Atalho na área de trabalho: $desktop") 'Green' } else { Say (Tr '  Ярлык на рабочем столе оставлен прежним.' '  The desktop shortcut was left as it was.' '  O atalho da área de trabalho foi mantido como estava.') 'Yellow' }
    $menu = Join-Path ([Environment]::GetFolderPath('Programs')) $Name
    New-Lnk (Join-Path $menu "$Name.lnk") $launch $largs $Name
    foreach ($n in $UnNames.Values) { $old = Join-Path $menu "$n.lnk"; if ($n -ne $UnName -and (Test-Path -LiteralPath $old)) { Remove-Item -LiteralPath $old -Force } }
    New-Lnk (Join-Path $menu "$UnName.lnk") (Join-Path $T 'Uninstall.bat') '' $UnName
    Say (Tr "  Меню «Пуск»: $Name" "  Start menu: $Name" "  Menu Iniciar: $Name") 'Green'
}

New-Item -Force -Path $RegKey | Out-Null
$size = [int]((Get-ChildItem -LiteralPath $T -Recurse -File -ErrorAction SilentlyContinue | Measure-Object Length -Sum).Sum / 1KB)
$vals = @{
    DisplayName = $Name; DisplayVersion = $Version; Publisher = 'MakerKlaus'; InstallLocation = $T
    DisplayIcon = (Join-Path $T 'assets\l2studio.ico'); UninstallString = "`"$(Join-Path $T 'Uninstall.bat')`""
}
foreach ($k in $vals.Keys) { Set-ItemProperty -LiteralPath $RegKey -Name $k -Value $vals[$k] }
Set-ItemProperty -LiteralPath $RegKey -Name NoModify -Value 1 -Type DWord
Set-ItemProperty -LiteralPath $RegKey -Name NoRepair -Value 1 -Type DWord
Set-ItemProperty -LiteralPath $RegKey -Name EstimatedSize -Value $size -Type DWord

# ---------------------------------------------------------------- done
Say ''
Say (Tr "Готово: $Name $Version установлен в $T" "Done: $Name $Version is installed in $T" "Pronto: $Name $Version instalado em $T") 'Green'
Say (Tr 'При первом запуске откроются «Настройки»: «Найти автоматически», проверьте папки сервера и клиента, «Сохранить».' 'On the first start “Settings” opens: “Find automatically”, check the server and client folders, “Save”.' 'Na primeira execução abrem as “Configurações”: “Encontrar automaticamente”, confira as pastas do servidor e do cliente, “Salvar”.')
Say (Tr 'В студию не входят сервер, клиент игры и MariaDB: это ваши файлы. MariaDB нужна только вкладкам «Сервер» и «База».' 'The server, the game client and MariaDB are not included: those are your files. MariaDB is needed only by “Server” and “Database”.' 'O servidor, o cliente do jogo e o MariaDB não estão incluídos: são arquivos seus. O MariaDB só é necessário para “Servidor” e “Banco de dados”.')
Say (Tr "Удаление: Uninstall.bat в папке установки, ярлык «Удалить $Name» в меню «Пуск» или «Приложения» Windows." "To uninstall: Uninstall.bat in the installation folder, '$UnName' in the Start menu, or Windows 'Apps'." "Para desinstalar: Uninstall.bat na pasta de instalação, '$UnName' no menu Iniciar ou 'Aplicativos' do Windows.")
if (-not $NoLaunch) {
    Start-Process -FilePath (Join-Path $T 'runtime\bin\javaw.exe') -ArgumentList '-jar', "`"$jar`"", '--open', '--log' -WorkingDirectory $T
}
if (-not $Silent) { Read-Host (Tr 'Нажмите Enter, чтобы закрыть' 'Press Enter to close' 'Pressione Enter para fechar') | Out-Null }
