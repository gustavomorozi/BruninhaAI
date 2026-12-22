<#
.SYNOPSIS
    Remove só o que o install.ps1 desta pasta criou.

.DESCRIPTION
    Remove: .venv, frontend\node_modules, satellite\.venv, o atalho, a partida
    com o Windows e as variáveis que o instalador acrescentou ao cloud-keys.env
    (o token do Home Assistant entre elas).

    Pergunta à parte se deve apagar o perfil de navegador da assistente
    (ultron\chrome-hud na pasta do usuário), que guarda conversas da tela.

    Mantém: esta pasta, variáveis que já existiam antes, perfil de voz,
    conversas e lembretes da pasta de dados, e os programas compartilhados
    (Python, git, uv, Node.js, Ollama e seus modelos).

    Uma pasta só é apagada se estiver dentro desta, não passar por atalhos do
    sistema de arquivos (junções) e tiver a marca deixada pelo instalador.

.PARAMETER Yes
    Não pede confirmação. O perfil de navegador é mantido.
.PARAMETER DryRun
    Só mostra o que faria.
#>
[CmdletBinding()]
param([switch] $Yes, [switch] $DryRun)

$ErrorActionPreference = 'Stop'
$Root = $PSScriptRoot
$RunKey = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Run'
$RunName = 'Ultron'
$ConfigDir = if ($env:OPENJARVIS_HOME) { $env:OPENJARVIS_HOME }
             elseif ($env:XDG_DATA_HOME) { Join-Path $env:XDG_DATA_HOME 'openjarvis' }
             else { Join-Path $env:USERPROFILE '.openjarvis' }
$KeysFile = Join-Path $ConfigDir 'cloud-keys.env'
$ManifestFile = Join-Path $ConfigDir 'bruninhaai-install.json'
$Utf8 = New-Object Text.UTF8Encoding $false
$MarkerName = '.bruninhaai-instalado'
$BrowserProfile = Join-Path $env:USERPROFILE 'ultron\chrome-hud'

function Test-Link ([string] $Path) {
    # Pastas do OneDrive também têm o atributo ReparsePoint; só junção e link simbólico contam.
    $a = [IO.File]::GetAttributes($Path)
    ($a -band [IO.FileAttributes]::ReparsePoint) -and (Get-Item -LiteralPath $Path -Force).LinkType
}

# Motivo para NÃO apagar $Path, ou $null se for seguro. $Base é a pasta que tem de contê-lo.
function Get-UnsafeReason ([string] $Path, [string] $Base) {
    $full = [IO.Path]::GetFullPath($Path).TrimEnd('\')
    $baseFull = [IO.Path]::GetFullPath($Base).TrimEnd('\')
    if ($full -ne $Path) { return 'o caminho não é direto' }
    if (-not $full.StartsWith($baseFull + '\', [StringComparison]::OrdinalIgnoreCase)) { return "está fora de $baseFull" }
    # Nunca a raiz do disco, o perfil, uma pasta do usuário ou do Windows, nem algo que as contenha.
    $protected = @($env:USERPROFILE, $env:PUBLIC, $env:SystemRoot, $env:SystemDrive, $ConfigDir, $Root) +
        @([Enum]::GetValues([Environment+SpecialFolder]) | ForEach-Object { [Environment]::GetFolderPath($_) })
    foreach ($p in $protected) {
        if ($p -and ("$p".TrimEnd('\') + '\').StartsWith($full + '\', [StringComparison]::OrdinalIgnoreCase)) { return 'é uma pasta protegida' }
    }
    for ($p = $full; $p.Length -gt $baseFull.Length; $p = [IO.Path]::GetDirectoryName($p)) {
        if (Test-Link $p) { return "passa por uma junção ou link: $p" }
    }
    return $null
}

# Apaga a árvore sem usar o cmd e sem entrar em junções: delas, só o próprio link sai.
function Remove-Tree ([string] $Path) {
    foreach ($d in [IO.Directory]::GetDirectories($Path)) {
        if (Test-Link $d) { [IO.Directory]::Delete($d, $false) } else { Remove-Tree $d }
    }
    foreach ($f in [IO.Directory]::GetFiles($Path)) {
        if ([IO.File]::GetAttributes($f) -band [IO.FileAttributes]::ReadOnly) { [IO.File]::SetAttributes($f, 'Normal') }
        [IO.File]::Delete($f)
    }
    [IO.File]::SetAttributes($Path, 'Directory')
    [IO.Directory]::Delete($Path, $false)
}

if (-not (Test-Path -LiteralPath $ManifestFile)) { Write-Host 'Nenhuma instalação encontrada. Nada a remover.'; return }
$m = [IO.File]::ReadAllText($ManifestFile, $Utf8) | ConvertFrom-Json
if ($m.root -ne $Root) { throw "A instalação registrada é de outra pasta: $($m.root). Rode o uninstall.ps1 de lá." }

# O manifesto fica numa pasta editável: só aceita as pastas que o instalador cria.
$allowed = @('.venv', 'frontend\node_modules', 'satellite\.venv') | ForEach-Object { Join-Path $Root $_ }
$folders = @()
foreach ($f in @($m.folders | Where-Object { $_ -in $allowed -and (Test-Path -LiteralPath $_) })) {
    $why = Get-UnsafeReason $f $Root
    if (-not $why) {
        $mark = Join-Path $f $MarkerName
        if (-not $m.id -or -not (Test-Path -LiteralPath $mark) -or [IO.File]::ReadAllText($mark).Trim() -ne $m.id) {
            $why = 'não tem a marca do instalador'
        }
    }
    if ($why) { Write-Host "Mantida (${why}): $f" -ForegroundColor Yellow } else { $folders += $f }
}
$programs = [Environment]::GetFolderPath('Programs')
$shortcuts = @($m.shortcuts | Where-Object {
    $_ -and $_ -like '*.lnk' -and [IO.Path]::GetDirectoryName($_) -eq $programs -and (Test-Path -LiteralPath $_) })
$run = (Get-ItemProperty -Path $RunKey -Name $RunName -ErrorAction SilentlyContinue).$RunName
$runIsOurs = $run -and $run.IndexOf($Root + '\', [StringComparison]::OrdinalIgnoreCase) -ge 0

Write-Host 'Será removido:'
foreach ($x in @($folders + $shortcuts)) { Write-Host "  $x" }
if ($runIsOurs) { Write-Host '  a partida junto com o Windows' }
if ($m.keys) { Write-Host "  de $($KeysFile): $(@($m.keys) -join ', ')" }
if ($DryRun) { Write-Host 'Simulação: nada foi removido.'; return }

$running = @(Get-Process | Where-Object { $_.Path -and $_.Path.StartsWith((Join-Path $Root '.venv') + '\', [StringComparison]::OrdinalIgnoreCase) })
if ($running) { throw 'A assistente está aberta. Feche-a pelo ícone perto do relógio e rode de novo.' }
if (-not $Yes -and (Read-Host 'Continuar? (s/n)') -notmatch '^(s|sim)$') { Write-Host 'Cancelado.'; return }

if ($runIsOurs) { Remove-ItemProperty -Path $RunKey -Name $RunName }
foreach ($s in $shortcuts) { Remove-Item -LiteralPath $s }
if ((Test-Path -LiteralPath $KeysFile) -and $m.keys) {
    $keep = @([IO.File]::ReadAllLines($KeysFile, $Utf8) | Where-Object {
        -not ($_ -match '^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=' -and @($m.keys) -contains $Matches[1]) })
    if ($m.keysFile -and -not ($keep | Where-Object { $_.Trim() })) { Remove-Item -LiteralPath $KeysFile }
    else { [IO.File]::WriteAllLines($KeysFile, [string[]] $keep, $Utf8) }
}
foreach ($f in $folders) {
    try { Remove-Tree $f }
    catch {
        # a marca pode já ter saído: repõe, para a próxima tentativa continuar daqui
        if (Test-Path -LiteralPath $f) { [IO.File]::WriteAllText((Join-Path $f $MarkerName), $m.id) }
        throw "Não consegui remover $f ($($_.Exception.Message)). Feche o que estiver usando a pasta e rode de novo."
    }
}
Remove-Item -LiteralPath $ManifestFile

if (Test-Path -LiteralPath $BrowserProfile) {
    $why = Get-UnsafeReason $BrowserProfile $env:USERPROFILE
    if (-not $why -and -not (Test-Path -LiteralPath (Join-Path $BrowserProfile 'Local State'))) { $why = 'não parece um perfil do navegador' }
    if (-not $why -and -not $Yes) {
        Write-Host "O perfil de navegador da assistente guarda conversas e a permissão do microfone: $BrowserProfile"
        Write-Host 'Uma instalação do OpenUltron original neste PC usa o mesmo perfil. Apagar não tem volta.'
        if ((Read-Host 'Apagar esse perfil? (s/n)') -match '^(s|sim)$') {
            try { Remove-Tree $BrowserProfile; Write-Host 'Perfil apagado.' }
            catch { Write-Host "Não consegui apagar tudo: $($_.Exception.Message) Feche a janela da assistente e apague a pasta à mão." -ForegroundColor Yellow }
        }
    }
    if (Test-Path -LiteralPath $BrowserProfile) { Write-Host "Mantido o perfil de navegador, com conversas: $BrowserProfile" }
}
Write-Host "Pronto. Os dados da assistente continuam em $ConfigDir; apague essa pasta à mão se não quiser mais."
