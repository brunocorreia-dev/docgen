<#
.SYNOPSIS
Confere a instalação do DocGen: onde está, a versão e se algum arquivo falta ou mudou.

.DESCRIPTION
Não muda nada. Para examinar também os dados, a engine, o Ollama e a máquina, use docgen doctor.
Sai com 0 quando está tudo certo e com 1 quando há algo a resolver.

.PARAMETER InstallDir
A pasta do DocGen, se não for a que o instalador registrou.

.PARAMETER DataDir
A pasta de dados, se não for a padrão nem a de DOCGEN_DATA_DIR.

.EXAMPLE
.\Check-DocGen.ps1
#>
[CmdletBinding()]
param([string] $InstallDir, [string] $DataDir)

. (Join-Path $PSScriptRoot 'DocGen.Common.ps1')

$docgen = Find-DocGen -InstallDir $InstallDir
Write-Host "Pasta:    $($docgen.Folder)"
Write-Host "Comando:  $($docgen.Command)"
Write-Host 'Conferindo os arquivos; leva alguns segundos.'

$answer = Get-DocGenAnswer -DocGen $docgen -DataDir $DataDir -Arguments 'doctor'
if (-not $answer) {
    Stop-WithMessage @"
O DocGen está na pasta, mas não respondeu. Rode este comando para ver o motivo:
  & "$($docgen.Command)" --version
Se ele não abrir, instale o DocGen de novo. Os seus dados ficam em outra pasta e não são apagados.
"@
}

# The version and the files are the installation; the other two only inform.
$labels = [ordered]@{
    docgen = 'Versão'; installation = 'Arquivos'; command = 'Comando docgen'; dataDirectory = 'Dados'
}
$broken = $false
foreach ($id in $labels.Keys) {
    $check = $answer.checks | Where-Object { $_.id -eq $id }
    if (-not $check) {
        continue
    }
    if ($id -in 'docgen', 'installation' -and $check.state -ne 'OK') {
        $broken = $true
    }
    Write-Host ''
    Write-Host "$($labels[$id]): $($check.state)"
    Write-Host "  $($check.detail)"
    if ($check.action) {
        Write-Host "  $($check.action)"
    }
}

Write-Host ''
if ($broken) {
    Stop-WithMessage 'A instalação precisa de atenção: veja a versão e os arquivos acima.'
}
Write-Host 'A instalação está em ordem.'
