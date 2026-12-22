# Instala o BruninhaAI com um comando so. Leia antes de rodar:
#   irm https://raw.githubusercontent.com/gustavomorozi/BruninhaAI/main/instalar-web.ps1 | iex
# Baixa o projeto para %LOCALAPPDATA%\BruninhaAI e chama o install.ps1, que faz as perguntas.
# Sem acentos de proposito: o PowerShell 5.1 le este texto direto da rede.
& {
    $ErrorActionPreference = 'Stop'
    $repo = 'https://github.com/gustavomorozi/BruninhaAI.git'
    $dir = Join-Path $env:LOCALAPPDATA 'BruninhaAI'
    if ([Environment]::OSVersion.Version.Major -lt 10) { throw 'E preciso Windows 10 ou 11.' }

    function Find-Git {
        $g = (Get-Command git.exe -ErrorAction SilentlyContinue).Source
        $p = Join-Path $env:ProgramFiles 'Git\cmd\git.exe'
        if ($g) { $g } elseif (Test-Path -LiteralPath $p) { $p }
    }
    $git = Find-Git
    if (-not $git) {
        if (-not (Get-Command winget -ErrorAction SilentlyContinue)) { throw 'Falta o Git. Instale por https://git-scm.com e rode de novo.' }
        if ((Read-Host 'Falta o Git. Instalar agora pelo winget? (s/n)') -notmatch '^\s*s') { Write-Host 'Nada foi instalado.'; return }
        & winget install --id Git.Git -e --accept-source-agreements --accept-package-agreements
        $git = Find-Git
        if (-not $git) { throw 'O Git nao foi instalado. Tente de novo ou instale por https://git-scm.com.' }
        $env:Path = (Split-Path $git) + ';' + $env:Path
    }
    if (Test-Path -LiteralPath (Join-Path $dir '.git')) {
        Write-Host "==> Atualizando $dir" -ForegroundColor Cyan
        & $git -C $dir pull --ff-only
    } elseif (Test-Path -LiteralPath $dir) {
        throw "A pasta $dir ja existe e nao e uma copia do projeto. Mude o nome dela e rode de novo."
    } else {
        Write-Host "==> Baixando para $dir" -ForegroundColor Cyan
        & $git clone --depth 1 $repo $dir
    }
    if ($LASTEXITCODE -ne 0) { throw 'O Git nao conseguiu baixar o projeto.' }
    & powershell.exe -NoProfile -ExecutionPolicy Bypass -File (Join-Path $dir 'install.ps1')
}
