<#
.SYNOPSIS
Abre uma janela do PowerShell em que o comando docgen funciona.

.DESCRIPTION
Vale só para a janela aberta: o PATH do Windows não muda. Para ter o comando em todas as janelas, veja
Set-DocGenPath.ps1.

.PARAMETER InstallDir
A pasta do DocGen, se não for a que o instalador registrou.

.PARAMETER DataDir
A pasta de dados que os comandos da janela vão usar, se não for a padrão.

.PARAMETER Folder
A pasta em que a janela abre, por exemplo a de um projeto. O padrão é a sua pasta de usuário.

.PARAMETER Command
O que a janela roda ao abrir. O padrão mostra a versão do DocGen.

.EXAMPLE
.\Open-DocGenTerminal.ps1 -Folder C:\projetos\minha-api
#>
[CmdletBinding()]
param(
    [string] $InstallDir,
    [string] $DataDir,
    [string] $Folder = $HOME,
    [string] $Command = 'docgen --version'
)

. (Join-Path $PSScriptRoot 'DocGen.Common.ps1')

$docgen = Find-DocGen -InstallDir $InstallDir
if (-not $docgen.Bin) {
    Stop-WithMessage "Esta versão do DocGen não tem a pasta bin. Instale a versão que vem neste kit."
}
if (-not (Test-Path -LiteralPath $Folder -PathType Container)) {
    Stop-WithMessage "A pasta não existe: $Folder"
}

# The new window inherits these two; this session gets its own values back.
$before = @{ Path = $env:Path; DOCGEN_DATA_DIR = $env:DOCGEN_DATA_DIR }
try {
    $env:Path = "$($docgen.Bin);$env:Path"
    if ($DataDir) {
        $env:DOCGEN_DATA_DIR = $DataDir
    }
    Start-PowerShellWindow -Folder $Folder -Arguments '-NoLogo', '-NoExit', '-Command', $Command
} finally {
    $env:Path = $before.Path
    $env:DOCGEN_DATA_DIR = $before.DOCGEN_DATA_DIR
}
Write-Host 'Abri uma janela com o comando docgen. Para começar: docgen --help'
