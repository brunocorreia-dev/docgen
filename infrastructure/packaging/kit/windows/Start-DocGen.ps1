<#
.SYNOPSIS
O menu do kit: verificar, preparar, diagnosticar, servir e conhecer o DocGen.

.DESCRIPTION
Cada opção roda um comando do DocGen ou outro script desta pasta, e diz qual, para você poder rodar
sozinho depois. Nada é instalado, e nenhuma configuração do Windows muda.

.PARAMETER InstallDir
A pasta do DocGen, se não for a que o instalador registrou.

.PARAMETER DataDir
A pasta de dados, se não for a padrão nem a de DOCGEN_DATA_DIR.

.PARAMETER Option
Roda só esta opção e sai.

.EXAMPLE
.\Start-DocGen.ps1

.EXAMPLE
.\Start-DocGen.ps1 -Option 3
#>
[CmdletBinding()]
param(
    [string] $InstallDir,
    [string] $DataDir,
    [ValidateSet('1', '2', '3', '4', '5', '6', '7', '8', 'S', 'T')] [string] $Option
)

. (Join-Path $PSScriptRoot 'DocGen.Common.ps1')

$docgen = Find-DocGen -InstallDir $InstallDir
# The other scripts of this folder get the same folders.
$folders = @{ InstallDir = $docgen.Folder }
if ($DataDir) {
    $folders.DataDir = $DataDir
}

function Invoke-ShownCommand {
    param([Parameter(Mandatory)] [string[]] $Arguments)
    Write-Host "> docgen $($Arguments -join ' ')" -ForegroundColor Yellow
    Invoke-DocGen -DocGen $docgen -DataDir $DataDir -Arguments $Arguments
}

function Open-Documentation {
    $kit = Split-Path -Parent $PSScriptRoot
    foreach ($place in 'documentation\primeiros-passos.md', 'documentation', 'README-FIRST.md') {
        $path = [IO.Path]::Combine($kit, $place)
        if (Test-Path -LiteralPath $path) {
            Write-Host "A documentação está em $([IO.Path]::Combine($kit, 'documentation'))"
            # Notepad reads any text; .md files may have no program of their own.
            if (Test-Path -LiteralPath $path -PathType Leaf) {
                $notepad = [IO.Path]::Combine($env:SystemRoot, 'System32', 'notepad.exe')
                Start-Process -FilePath $notepad -ArgumentList (ConvertTo-NativeArgument $path)
            } else {
                Invoke-Item -LiteralPath $path
            }
            return
        }
    }
    Write-Host 'A documentação não veio com esta cópia. Ela está em:'
    Write-Host '  https://github.com/brunocorreia-dev/docgen/tree/main/docs/usuario'
}

function Start-Server {
    $arguments = @(
        '-NoLogo', '-NoProfile', '-ExecutionPolicy', 'Bypass',
        '-File', (Join-Path $PSScriptRoot 'Start-DocGenServer.ps1'),
        '-InstallDir', $docgen.Folder, '-WaitAtEnd'
    )
    if ($DataDir) {
        $arguments += '-DataDir', $DataDir
    }
    Start-PowerShellWindow -Arguments $arguments
    Write-Host 'O servidor abriu em outra janela, que mostra o endereço quando ele estiver pronto.'
    Write-Host 'Para parar: Ctrl+C naquela janela, ou S aqui.'
}

function Invoke-Option {
    param([string] $Choice)
    switch ($Choice) {
        '1' { & (Join-Path $PSScriptRoot 'Check-DocGen.ps1') @folders }
        '2' { Invoke-ShownCommand 'init', '--guided' }
        '3' { Invoke-ShownCommand 'doctor' }
        '4' { Start-Server }
        '5' { Invoke-ShownCommand 'project', 'recent' }
        '6' { Open-Documentation }
        '7' { & (Join-Path $PSScriptRoot 'Start-DocGenDemo.ps1') -InstallDir $docgen.Folder }
        'S' { & (Join-Path $PSScriptRoot 'Stop-DocGenServer.ps1') @folders }
        'T' { & (Join-Path $PSScriptRoot 'Open-DocGenTerminal.ps1') @folders }
        default { Write-Host "Não conheço a opção '$Choice'." }
    }
}

# The next answer, or $null when there will be no more. Without a keyboard, Read-Host would answer
# with an empty text for ever once the input ends.
function Read-Choice {
    if ([Console]::IsInputRedirected) {
        Write-Host 'Opção: ' -NoNewline
        return [Console]::In.ReadLine()
    }
    return [string] (Read-Host 'Opção')
}

if ($Option) {
    $global:LASTEXITCODE = 0
    if ($Option -ne '8') {
        Invoke-Option $Option
    }
    exit $LASTEXITCODE
}

while ($true) {
    Write-Host ''
    Write-Host 'DocGen' -ForegroundColor Cyan
    Write-Host '  1. Verificar a instalação'
    Write-Host '  2. Preparar o DocGen (primeiro uso)'
    Write-Host '  3. Fazer o diagnóstico completo'
    Write-Host '  4. Iniciar o servidor local'
    Write-Host '  5. Mostrar os projetos'
    Write-Host '  6. Abrir a documentação'
    Write-Host '  7. Ver a demonstração, com um projeto de exemplo'
    Write-Host '  8. Sair'
    Write-Host '  S. Parar o servidor local'
    Write-Host '  T. Abrir um terminal com o comando docgen'
    $choice = Read-Choice
    if ($null -eq $choice -or $choice.Trim() -eq '8') {
        break
    }
    if ($choice.Trim()) {
        Write-Host ''
        Invoke-Option $choice.Trim().ToUpperInvariant()
    }
}
exit 0
