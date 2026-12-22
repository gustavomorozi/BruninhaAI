<#
.SYNOPSIS
    Instala o BruninhaAI no Windows, a partir desta pasta.

.DESCRIPTION
    Pergunta o nome da assistente, o endereço e o token do Home Assistant, o
    idioma e se ela liga junto com o Windows. As respostas ficam no arquivo
    cloud-keys.env do seu usuário, fora do repositório; o resto se ajusta
    sozinho. A preparação do Python é feita por deploy\windows\install.ps1.

    O token nunca é aceito por parâmetro: digite quando for pedido ou defina
    a variável de ambiente HOME_ASSISTANT_TOKEN.

.PARAMETER ProductName
    Nome do produto, usado em títulos e atalhos. Padrão: o nome da assistente + "AI" (Luna -> LunaAI).
.PARAMETER AssistantName
    Nome chamado por voz. Padrão: Bruninha.
.PARAMETER WakeAliases
    Outras grafias aceitas do nome, separadas por vírgula.
.PARAMETER HomeAssistantUrl
    Ex.: http://homeassistant.local:8123
.PARAMETER Language
    pt-BR (padrão) ou en.
.PARAMETER StartWithWindows
    sim ou nao.
.PARAMETER WithLocalModel
    Instala também o Ollama e baixa um modelo local (cerca de 1,5 GB).
.PARAMETER WithSatellite
    Prepara também o satélite do Home Assistant (pasta satellite). EXPERIMENTAL:
    não testado em instalação limpa.
.PARAMETER NonInteractive
    Não pergunta nada: usa os parâmetros, o que já estava gravado e os padrões.
.PARAMETER DryRun
    Só mostra o que faria. Não grava nem instala nada.

.EXAMPLE
    .\install.ps1
.EXAMPLE
    .\install.ps1 -DryRun -NonInteractive -AssistantName "Zé Maria"
#>
[CmdletBinding()]
param(
    [string] $ProductName,
    [string] $AssistantName,
    [string] $WakeAliases,
    [string] $HomeAssistantUrl,
    [ValidateSet('pt-BR', 'en')]
    [string] $Language,
    [ValidateSet('sim', 'nao')]
    [string] $StartWithWindows,
    [switch] $WithLocalModel,
    [switch] $WithSatellite,
    [switch] $NonInteractive,
    [switch] $DryRun
)

$ErrorActionPreference = 'Stop'
$Root = $PSScriptRoot
$RunKey = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Run'
$RunName = 'Ultron'   # o mesmo valor que o menu do ícone liga e desliga

function Write-Step ($t) { Write-Host "==> $t" -ForegroundColor Cyan }
function Write-Note ($t) { Write-Host "    $t" }
function Write-Aviso ($t) { Write-Host "    Atenção: $t" -ForegroundColor Yellow }

# --- validação -------------------------------------------------------------

function Get-NameError ([string] $Name) {
    if ($Name.Length -lt 2 -or $Name.Length -gt 24) { return 'use de 2 a 24 caracteres' }
    if ($Name -notmatch '^[\p{L}\p{Nd}]+( [\p{L}\p{Nd}]+)*$') { return 'use só letras, números e espaços' }
    if ($Name -notmatch '\p{L}') { return 'use pelo menos uma letra' }
    return $null
}

function Get-UrlError ([string] $Url) {
    $u = $null
    if (-not [Uri]::TryCreate($Url, [UriKind]::Absolute, [ref] $u)) { return 'endereço inválido' }
    if ($u.Scheme -notin @('http', 'https')) { return 'comece com http:// ou https://' }
    if ($u.UserInfo) { return 'não coloque usuário nem senha no endereço' }
    if ($u.AbsolutePath -ne '/' -or $u.Query -or $u.Fragment) { return 'use só o endereço e a porta, sem caminho' }
    return $null
}

# A mesma máquina: esquema, host e porta iguais. A chave salva só vale para ela.
function Test-SameServer ([string] $A, [string] $B) {
    $x = $null; $y = $null
    if (-not [Uri]::TryCreate($A, [UriKind]::Absolute, [ref] $x)) { return $false }
    if (-not [Uri]::TryCreate($B, [UriKind]::Absolute, [ref] $y)) { return $false }
    # Ordinal: o -eq acha iguais nomes diferentes ("ß" e "ss", hífen invisível).
    $o = [StringComparison]::OrdinalIgnoreCase
    return $x.Scheme.Equals($y.Scheme, $o) -and $x.Host.Equals($y.Host, $o) -and $x.Port -eq $y.Port
}

# O que gravar no lugar da chave: a nova; $null mantém a salva; '' apaga a salva.
function Select-Token ([string] $Url, [string] $SavedUrl, [string] $SavedToken, [string] $NewToken) {
    $same = Test-SameServer $Url $SavedUrl
    if ($NewToken -and ($same -or $NewToken -cne $SavedToken)) { return $NewToken }
    if ($SavedToken -and -not $same) { return '' }
    return $null
}

function ConvertTo-CleanName ([string] $Name) {
    ($Name.Trim() -replace '\s+', ' ').Normalize([Text.NormalizationForm]::FormC)
}

# --- arquivo de chaves -----------------------------------------------------

$ConfigDir = if ($env:OPENJARVIS_HOME) { $env:OPENJARVIS_HOME }
             elseif ($env:XDG_DATA_HOME) { Join-Path $env:XDG_DATA_HOME 'openjarvis' }
             else { Join-Path $env:USERPROFILE '.openjarvis' }
$KeysFile = Join-Path $ConfigDir 'cloud-keys.env'
$ManifestFile = Join-Path $ConfigDir 'bruninhaai-install.json'
$Utf8 = New-Object Text.UTF8Encoding $false
$MarkerName = '.bruninhaai-instalado'

function Read-Keys {
    $found = @{}
    if (Test-Path -LiteralPath $KeysFile) {
        foreach ($line in [IO.File]::ReadAllLines($KeysFile, $Utf8)) {
            if ($line -match '^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=(.*)$') { $found[$Matches[1]] = $Matches[2].Trim() }
        }
    }
    return $found
}

# Troca só as linhas destas variáveis; todo o resto do arquivo fica como está.
function Write-Keys ([Collections.IDictionary] $Values) {
    $lines = New-Object Collections.Generic.List[string]
    $done = @{}
    if (Test-Path -LiteralPath $KeysFile) {
        foreach ($line in [IO.File]::ReadAllLines($KeysFile, $Utf8)) {
            if ($line -match '^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=' -and $Values.Contains($Matches[1])) {
                $k = $Matches[1]
                if (-not $done[$k]) { $lines.Add("$k=$($Values[$k])"); $done[$k] = $true }
            } else { $lines.Add($line) }
        }
    }
    foreach ($k in $Values.Keys) { if (-not $done[$k]) { $lines.Add("$k=$($Values[$k])") } }
    $tmp = "$KeysFile.tmp"
    [IO.File]::WriteAllLines($tmp, $lines, $Utf8)
    Move-Item -LiteralPath $tmp -Destination $KeysFile -Force
}

# --- perguntas -------------------------------------------------------------

function Read-Answer ([string] $Question, [string] $Default, [scriptblock] $Check) {
    while ($true) {
        $hint = if ($Default) { " [$Default]" } else { ' [Enter para pular]' }
        $answer = (Read-Host "$Question$hint").Trim()
        if (-not $answer) { $answer = $Default }
        if (-not $answer) { return '' }
        $err = & $Check $answer
        if (-not $err) { return $answer }
        Write-Aviso $err
    }
}

function ConvertFrom-Secure ([Security.SecureString] $Secure) {
    $ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($Secure)
    try { [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr) }
    finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr) }
}

function Select-First { foreach ($v in $args) { if ($v) { return $v } }; return '' }

$saved = Read-Keys
$ask = -not $NonInteractive
$nameCheck = { param($v) Get-NameError (ConvertTo-CleanName $v) }
$urlCheck = { param($v) Get-UrlError $v }

$oldName = Select-First $saved['ASSISTANT_NAME'] 'Bruninha'
$name = Select-First $AssistantName $oldName
if ($ask -and -not $AssistantName) { $name = Read-Answer 'Nome para chamar por voz' $name $nameCheck }
# O nome do programa acompanha o dela (Luna -> LunaAI), a não ser que a pessoa tenha escolhido outro.
$product = Select-First $ProductName $saved['ASSISTANT_PRODUCT_NAME']
if (-not $product -or (-not $ProductName -and $product -in @('BruninhaAI', (($oldName -replace ' ', '') + 'AI')))) {
    $product = ((ConvertTo-CleanName $name) -replace ' ', '') + 'AI'
}
if ($ask -and -not $ProductName) { $product = Read-Answer 'Nome do programa (títulos e atalho)' $product $nameCheck }
$product = ConvertTo-CleanName $product
$name = ConvertTo-CleanName $name
foreach ($n in @($product, $name)) {
    $err = Get-NameError $n
    if ($err) { throw "Nome inválido ('$n'): $err." }
}

$aliasText = if ($PSBoundParameters.ContainsKey('WakeAliases')) { $WakeAliases }
             elseif ($saved['ASSISTANT_NAME'] -eq $name) { $saved['ASSISTANT_WAKE_ALIASES'] } else { '' }
$aliases = @("$aliasText" -split ',' | ForEach-Object { ConvertTo-CleanName $_ } | Where-Object { $_ })
foreach ($a in $aliases) {
    $err = Get-NameError $a
    if ($err) { throw "Grafia inválida ('$a'): $err." }
}

$url = Select-First $HomeAssistantUrl $saved['HOME_ASSISTANT_URL'] ''
if ($ask -and -not $HomeAssistantUrl) {
    $url = Read-Answer 'Endereço do Home Assistant (ex.: http://homeassistant.local:8123)' $url $urlCheck
}
$url = $url.TrimEnd('/')
if ($url) {
    $err = Get-UrlError $url
    if ($err) { throw "Endereço do Home Assistant: $err." }
}

$token = ''
$hasToken = [bool] $saved['HOME_ASSISTANT_TOKEN']
if ($url) {
    if ($env:HOME_ASSISTANT_TOKEN) { $token = $env:HOME_ASSISTANT_TOKEN.Trim() }
    elseif ($ask) {
        $keep = if (-not $hasToken) { '' }
                elseif (Test-SameServer $url $saved['HOME_ASSISTANT_URL']) { ' [Enter mantém o atual]' }
                else { ' (o endereço mudou: crie uma chave nova nele) [Enter fica sem chave]' }
        $token = (ConvertFrom-Secure (Read-Host "Token de longa duração do Home Assistant$keep" -AsSecureString)).Trim()
    }
    if ($token -match '\s') { throw 'O token não pode ter espaços nem quebras de linha.' }
    $token = Select-Token $url $saved['HOME_ASSISTANT_URL'] $saved['HOME_ASSISTANT_TOKEN'] $token
}
$dropToken = $null -ne $token -and $token -eq '' -and $hasToken -and $url

$savedLang = if ($saved['HOME_ASSISTANT_LANGUAGE'] -in @('pt-BR', 'en')) { $saved['HOME_ASSISTANT_LANGUAGE'] }
             elseif ($saved['ULTRON_REPLY_LANGUAGE'] -or -not $saved['ASSISTANT_NAME']) { 'pt-BR' } else { 'en' }
$lang = Select-First $Language $savedLang
if ($ask -and -not $Language) {
    $lang = Read-Answer 'Idioma (pt-BR ou en)' $lang { param($v) if ($v -notin @('pt-BR', 'en')) { 'responda pt-BR ou en' } }
}
$runNow = (Get-ItemProperty -Path $RunKey -Name $RunName -ErrorAction SilentlyContinue).$RunName
$runIsOurs = $runNow -and $runNow.IndexOf($Root + '\', [StringComparison]::OrdinalIgnoreCase) -ge 0
$autostart = if ($StartWithWindows) { $StartWithWindows -eq 'sim' } else { [bool] $runIsOurs }
if ($ask -and -not $StartWithWindows) {
    $r = Read-Answer 'Ligar junto com o Windows? (s/n)' $(if ($autostart) { 's' } else { 'n' }) { param($v) if ($v -notmatch '^(s|sim|n|nao|não)$') { 'responda s ou n' } }
    $autostart = $r -match '^s'
}

# --- o que será gravado ----------------------------------------------------

$values = [ordered] @{
    ASSISTANT_PRODUCT_NAME = $product
    ASSISTANT_NAME         = $name
    ASSISTANT_WAKE_ALIASES = ($aliases -join ',')
}
if ($url) { $values['HOME_ASSISTANT_URL'] = $url }
if ($token -or $dropToken) { $values['HOME_ASSISTANT_TOKEN'] = $token }
if (-not $saved['HOME_ASSISTANT_AGENT']) { $values['HOME_ASSISTANT_AGENT'] = 'auto' }
$values['HOME_ASSISTANT_LANGUAGE'] = $lang
if ($lang -eq 'pt-BR') {
    $values['ULTRON_REPLY_LANGUAGE'] = 'Brazilian Portuguese'
    $values['ULTRON_STT_LANGUAGE'] = 'pt'
} else {
    $values['ULTRON_REPLY_LANGUAGE'] = ''
    $values['ULTRON_STT_LANGUAGE'] = 'en'
}

$venv = Join-Path $Root '.venv'
$modules = Join-Path $Root 'frontend\node_modules'
$satVenv = Join-Path $Root 'satellite\.venv'
$pythonw = Join-Path $venv 'Scripts\pythonw.exe'
$shortcut = Join-Path ([Environment]::GetFolderPath('Programs')) "$product.lnk"
$runCommand = "`"$pythonw`" -m ultron.ultron_desktop"

Write-Step "Resumo"
Write-Note "Produto: $product | chame por: $name | idioma: $lang"
Write-Note "Arquivo de configuração: $KeysFile"
foreach ($k in $values.Keys) {
    $shown = if ($k -eq 'HOME_ASSISTANT_TOKEN' -and $dropToken) { '(apagado)' }
             elseif ($k -eq 'HOME_ASSISTANT_TOKEN') { '(gravado, não mostrado)' } elseif ($values[$k]) { $values[$k] } else { '(vazio)' }
    Write-Note "  $k = $shown"
}
if (-not $url) { Write-Aviso 'sem o endereço do Home Assistant, a casa não será controlada. Rode de novo quando tiver.' }
elseif ($dropToken) { Write-Aviso 'o endereço do Home Assistant mudou, então a chave antiga será apagada: ela não vai ao endereço novo. Informe a chave nova em Configurações > Casa ou rode de novo.' }
elseif (-not $token -and -not $hasToken) { Write-Aviso 'sem token, o Home Assistant não responderá.' }
if ($url -like 'http://*' -and ([Uri] $url).Host -match '\.' -and ([Uri] $url).Host -notmatch '(\.local|\.lan|\.home|\.internal|\.home\.arpa)$|^(10|127|172|192|100)\.') {
    Write-Aviso 'este endereço usa http fora da rede local: o token iria sem proteção. Prefira https.'
}

if ($DryRun) {
    Write-Step 'Simulação: nada foi gravado nem instalado. Seria feito:'
    Write-Note "1. gravar as variáveis acima, sem mexer nas outras linhas do arquivo"
    Write-Note "2. deploy\windows\install.ps1: conferir Python 3.11 a 3.13, git, uv e MSVC, e criar $venv"
    if ($WithLocalModel) { Write-Note '   e instalar o Ollama com o modelo qwen3.5:2b' }
    Write-Note "3. npm ci em frontend"
    if ($WithSatellite) { Write-Note "4. criar $satVenv com satellite\requirements.txt (experimental)" }
    Write-Note "5. criar o atalho $shortcut"
    if ($autostart) { Write-Note "6. ligar com o Windows: $runCommand" } else { Write-Note '6. não ligar com o Windows' }
    if ($autostart -and $runNow -and -not $runIsOurs) { Write-Aviso 'outra instalação do Ultron já liga com o Windows; ela seria mantida.' }
    return
}

# --- instalação ------------------------------------------------------------

New-Item -ItemType Directory -Path $ConfigDir -Force | Out-Null

# O manifesto diz ao uninstall.ps1 o que foi criado aqui. Nunca guarda valores.
$old = $null
if (Test-Path -LiteralPath $ManifestFile) {
    $old = [IO.File]::ReadAllText($ManifestFile, $Utf8) | ConvertFrom-Json
    if ($old.root -ne $Root) { throw "Já existe uma instalação em $($old.root). Rode o uninstall.ps1 dela antes." }
}
$manifest = [ordered] @{
    root      = $Root
    id        = $(if ($old.id) { $old.id } else { [guid]::NewGuid().ToString('N') })
    keysFile  = [bool] $(if ($old) { $old.keysFile } else { -not (Test-Path -LiteralPath $KeysFile) })
    keys      = @(@($old.keys) + @($values.Keys | Where-Object { -not $saved.ContainsKey($_) }) | Where-Object { $_ } | Select-Object -Unique)
    folders   = @(@($old.folders) | Where-Object { $_ })
    shortcuts = @(@($old.shortcuts) | Where-Object { $_ })
    autostart = [bool] $old.autostart
}
function Save-Manifest { [IO.File]::WriteAllText($ManifestFile, ($manifest | ConvertTo-Json), $Utf8) }
function Add-Folder ([string] $Path) {
    if (-not (Test-Path -LiteralPath $Path) -and $manifest.folders -notcontains $Path) {
        $manifest.folders = @($manifest.folders) + $Path
        Save-Manifest
    }
}
# Marca a pasta como criada aqui; o uninstall.ps1 não apaga nenhuma sem esta marca.
function Set-Marker ([string] $Path) {
    if ($manifest.folders -contains $Path -and (Test-Path -LiteralPath $Path)) {
        [IO.File]::WriteAllText((Join-Path $Path $MarkerName), $manifest.id)
    }
}
Save-Manifest

Write-Step 'Gravando a configuração'
Write-Keys $values
$token = $null
$values.Remove('HOME_ASSISTANT_TOKEN')

Write-Step 'Preparando o servidor (pode levar vários minutos)'
Add-Folder $venv
$before = @{ Source = $env:OPENJARVIS_SOURCE_DIR; Ollama = $env:OPENJARVIS_WITH_OLLAMA }
try {
    $env:OPENJARVIS_SOURCE_DIR = $Root
    $env:OPENJARVIS_WITH_OLLAMA = $(if ($WithLocalModel) { '1' } else { $null })
    & (Join-Path $Root 'deploy\windows\install.ps1') -SkipService
} finally {
    $env:OPENJARVIS_SOURCE_DIR = $before.Source
    $env:OPENJARVIS_WITH_OLLAMA = $before.Ollama
    Set-Marker $venv
}
if (-not (Test-Path -LiteralPath $pythonw)) { throw "O ambiente não foi criado: $pythonw" }

Write-Step 'Preparando a tela'
$npm = (Get-Command npm.cmd -ErrorAction SilentlyContinue).Source
if (-not $npm) { throw 'Node.js 22 ou mais novo não encontrado. Instale com: winget install OpenJS.NodeJS.LTS  e rode este script de novo.' }
$nodeVersion = "$(& node.exe --version)".TrimStart('v') -replace '-.*$'
if (-not $nodeVersion -or [version] $nodeVersion -lt [version] '22.22.0') { throw "Node.js $nodeVersion é antigo; é preciso o 22.22 ou mais novo. Atualize com: winget install OpenJS.NodeJS.LTS  e rode este script de novo." }
Add-Folder $modules
Push-Location -LiteralPath (Join-Path $Root 'frontend')
# O package.json pede npm 11; com o 12 a mesma trava de versões instala igual, então só avisa.
try { & $npm ci --no-audit --no-fund --engine-strict=false; if ($LASTEXITCODE -ne 0) { throw "npm ci falhou (código $LASTEXITCODE)." } }
finally { Pop-Location; Set-Marker $modules }

if ($WithSatellite) {
    Write-Step 'Preparando o satélite (experimental)'
    Write-Aviso 'não exponha portões, portas e fechaduras ao Assist. Leia satellite\README.md.'
    Add-Folder $satVenv
    & uv venv --python 3.12 --allow-existing $satVenv
    Set-Marker $satVenv
    if ($LASTEXITCODE -ne 0) { throw 'uv venv falhou no satélite.' }
    & uv pip install --python (Join-Path $satVenv 'Scripts\python.exe') -r (Join-Path $Root 'satellite\requirements.txt')
    if ($LASTEXITCODE -ne 0) { throw 'A instalação das dependências do satélite falhou.' }
}

Write-Step 'Criando o atalho'
foreach ($s in @($manifest.shortcuts)) {   # nome antigo, se ele mudou
    if ($s -ne $shortcut -and (Test-Path -LiteralPath $s)) { Remove-Item -LiteralPath $s }
}
if ((Test-Path -LiteralPath $shortcut) -and $manifest.shortcuts -notcontains $shortcut) {
    Write-Aviso "já existe um atalho chamado $product que não é desta instalação; ele foi mantido."
    $manifest.shortcuts = @()
} else {
    $manifest.shortcuts = @($shortcut)
    Save-Manifest
    $link = (New-Object -ComObject WScript.Shell).CreateShortcut($shortcut)
    $link.TargetPath = $pythonw
    $link.Arguments = '-m ultron.ultron_desktop --open'
    $link.WorkingDirectory = $Root
    $link.IconLocation = (Join-Path $Root 'frontend\src-tauri\icons\icon.ico')
    $link.Save()
}

if ($autostart) {
    if ($runNow -and -not $runIsOurs) { Write-Aviso 'outra instalação do Ultron já liga com o Windows; ela foi mantida.' }
    else {
        if (-not (Test-Path $RunKey)) { New-Item -Path $RunKey | Out-Null }
        Set-ItemProperty -Path $RunKey -Name $RunName -Value $runCommand
        $manifest.autostart = $true
    }
} elseif ($runIsOurs) {
    Remove-ItemProperty -Path $RunKey -Name $RunName
    $manifest.autostart = $false
}
Save-Manifest

Write-Step "Pronto. Abra '$product' no menu Iniciar e diga: $name, que horas são?"
