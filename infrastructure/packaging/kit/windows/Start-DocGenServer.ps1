<#
.SYNOPSIS
Inicia o servidor local do DocGen nesta janela, só para este computador (127.0.0.1).

.DESCRIPTION
Enquanto ele roda, os outros comandos docgen respondem mais rápido, porque mandam o trabalho para ele.
Para parar: Ctrl+C aqui ou Stop-DocGenServer.ps1 em outra janela.

.PARAMETER InstallDir
A pasta do DocGen, se não for a que o instalador registrou.

.PARAMETER DataDir
A pasta de dados, se não for a padrão nem a de DOCGEN_DATA_DIR.

.PARAMETER Port
A porta, se a padrão estiver ocupada. Com 0, o sistema escolhe uma livre.

.PARAMETER WaitAtEnd
Espera um Enter no fim. É para a janela que o menu abre, que fecharia antes de você ler a mensagem.

.EXAMPLE
.\Start-DocGenServer.ps1
#>
[CmdletBinding()]
param(
    [string] $InstallDir,
    [string] $DataDir,
    [ValidateRange(0, 65535)] [Nullable[int]] $Port,
    [switch] $WaitAtEnd
)

. (Join-Path $PSScriptRoot 'DocGen.Common.ps1')

$docgen = Find-DocGen -InstallDir $InstallDir
$arguments = @('serve')
if ($null -ne $Port) {
    $arguments += "--port=$Port"
}
Invoke-DocGen -DocGen $docgen -DataDir $DataDir -Arguments $arguments
$status = $LASTEXITCODE
if ($WaitAtEnd) {
    [void] (Read-Host 'O servidor terminou. Enter fecha esta janela')
}
exit $status
