<#
.SYNOPSIS
Para o servidor local do DocGen.

.DESCRIPTION
Quem para é o próprio servidor: este script pede, com docgen serve --stop, ao servidor da sua pasta de
dados, e só depois que ele prova que é ele. Nenhum processo é encerrado pelo nome. Se houver uma
tarefa em andamento, o DocGen pergunta antes.

.PARAMETER InstallDir
A pasta do DocGen, se não for a que o instalador registrou.

.PARAMETER DataDir
A pasta de dados, se não for a padrão nem a de DOCGEN_DATA_DIR.

.EXAMPLE
.\Stop-DocGenServer.ps1
#>
[CmdletBinding()]
param([string] $InstallDir, [string] $DataDir)

. (Join-Path $PSScriptRoot 'DocGen.Common.ps1')

$docgen = Find-DocGen -InstallDir $InstallDir
Invoke-DocGen -DocGen $docgen -DataDir $DataDir -Arguments 'serve', '--stop'
exit $LASTEXITCODE
