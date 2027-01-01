<#
.SYNOPSIS
Põe o comando docgen no PATH do seu usuário, para ele funcionar em qualquer terminal, ou o tira de lá.

.DESCRIPTION
Muda só a variável Path do seu usuário. Não mexe na da máquina e não pede administrador. O que já
estava nela fica como está, e rodar de novo não repete a pasta. Com -Remove, o valor volta a ser o que
era. Com -WhatIf, mostra o que faria e não muda nada.

.PARAMETER InstallDir
A pasta do DocGen, se não for a que o instalador registrou.

.PARAMETER Remove
Tira a pasta do DocGen do PATH. Faça isso antes de desinstalar.

.PARAMETER EnvironmentKey
Para os testes: outra chave do registro no lugar da que guarda as variáveis do usuário.

.EXAMPLE
.\Set-DocGenPath.ps1

.EXAMPLE
.\Set-DocGenPath.ps1 -Remove
#>
[CmdletBinding(SupportsShouldProcess)]
param(
    [string] $InstallDir,
    [switch] $Remove,
    [string] $EnvironmentKey = 'HKCU:\Environment'
)

. (Join-Path $PSScriptRoot 'DocGen.Common.ps1')

$docgen = Find-DocGen -InstallDir $InstallDir
$bin = $docgen.Bin
if (-not $bin) {
    Stop-WithMessage "Esta versão do DocGen não tem a pasta bin. Instale a versão que vem neste kit."
}
if ($bin -match '[;%]') {
    Stop-WithMessage "O PATH não aceita uma pasta com ; ou % no nome: $bin"
}

# The value as it is stored: %SystemRoot% and the like stay as they were written.
$key = Get-Item -LiteralPath $EnvironmentKey
$asStored = [Microsoft.Win32.RegistryValueOptions]::DoNotExpandEnvironmentNames
$value = [string] $key.GetValue('Path', '', $asStored)
$kind = if ($key.GetValueNames() -contains 'Path') { $key.GetValueKind('Path') } else { 'ExpandString' }

if ($Remove) {
    $changed = Remove-PathEntry -Value $value -Entry $bin
    $action = "Tirar do PATH do usuário: $bin"
} else {
    $changed = Add-PathEntry -Value $value -Entry $bin
    $action = "Pôr no PATH do usuário: $bin"
}
if ($changed -ceq $value) {
    if ($Remove) {
        Write-Host "A pasta não está no PATH do seu usuário: $bin"
    } else {
        Write-Host "O comando docgen já está no PATH do seu usuário: $bin"
    }
    exit 0
}
if (-not $PSCmdlet.ShouldProcess($EnvironmentKey, $action)) {
    exit 0
}

if ($changed) {
    Set-ItemProperty -LiteralPath $EnvironmentKey -Name 'Path' -Value $changed -Type $kind
} else {
    Remove-ItemProperty -LiteralPath $EnvironmentKey -Name 'Path'
}
if ($EnvironmentKey -eq 'HKCU:\Environment') {
    # Tells the programs that are open that the variables changed: .NET does it when it sets one.
    # This one does not exist, so nothing else changes.
    [Environment]::SetEnvironmentVariable('DOCGEN_PATH_CHANGED', $null, 'User')
}

if ($Remove) {
    Write-Host "Tirei do PATH do seu usuário: $bin"
} else {
    Write-Host "Pus no PATH do seu usuário: $bin"
    Write-Host 'Abra um terminal novo e rode: docgen --version'
    Write-Host 'Para desfazer: .\Set-DocGenPath.ps1 -Remove'
}
