# What the scripts of the kit share: finding the installed DocGen, running it, and changing the
# text of a PATH. Each script dot-sources this file; it does nothing by itself.
#
# Everything here has to work in Windows PowerShell 5.1, which every Windows has, and in PowerShell 7.

Set-StrictMode -Version 3.0
$ErrorActionPreference = 'Stop'
# PowerShell 7 can turn an exit status into an exception; the scripts read the status themselves.
$PSNativeCommandUseErrorActionPreference = $false

# Ends the script with a message for the user, without the trace of a PowerShell error.
function Stop-WithMessage {
    param([Parameter(Mandatory)] [string] $Message, [int] $ExitCode = 1)
    $Host.UI.WriteErrorLine($Message)
    exit $ExitCode
}

# What a folder with DocGen in it has: the command to run, and the folder that goes on the PATH.
# $null when the command is not there, or when it belongs to another user and this one cannot see it.
function Get-DocGenIn {
    param([Parameter(Mandatory)] [string] $Folder)
    $command = [IO.Path]::Combine($Folder, 'docgen-cli.exe')
    if (-not (Test-Path -LiteralPath $command -PathType Leaf -ErrorAction SilentlyContinue)) {
        return $null
    }
    $bin = [IO.Path]::Combine($Folder, 'bin')
    $short = [IO.Path]::Combine($bin, 'docgen.exe')
    if (Test-Path -LiteralPath $short -PathType Leaf) {
        return [pscustomobject]@{ Folder = $Folder; Command = $short; Bin = $bin }
    }
    # A package from before the bin folder existed.
    return [pscustomobject]@{ Folder = $Folder; Command = $command; Bin = $null }
}

# Where the installer says it put DocGen. Windows lists the programs of this user and, apart, the
# ones of the machine, where a program is also listed when an administrator installs it.
function Get-RegisteredFolder {
    foreach ($hive in 'HKCU:', 'HKLM:') {
        $root = "$hive\Software\Microsoft\Windows\CurrentVersion\Uninstall"
        if (-not (Test-Path -Path $root -ErrorAction SilentlyContinue)) {
            continue
        }
        foreach ($entry in Get-ChildItem -Path $root) {
            if ($entry.GetValue('DisplayName') -eq 'DocGen') {
                $folder = [string] $entry.GetValue('InstallLocation')
                if ($folder) {
                    $folder.TrimEnd('\')
                }
            }
        }
    }
}

# The installed DocGen: in the folder the user names or, without one, where the installer put it.
function Find-DocGen {
    param([string] $InstallDir)
    if ($InstallDir) {
        $resolved = Resolve-Path -LiteralPath $InstallDir -ErrorAction SilentlyContinue
        $folders = @(if ($resolved) { $resolved.ProviderPath } else { $InstallDir })
    } else {
        $folders = @(Get-RegisteredFolder)
        if ($env:LOCALAPPDATA) {
            $folders += [IO.Path]::Combine($env:LOCALAPPDATA, 'DocGen-App')
        }
    }
    foreach ($folder in $folders) {
        $found = Get-DocGenIn -Folder $folder
        if ($found) {
            return $found
        }
    }
    $looked = @($folders | Select-Object -Unique) -join "`n  "
    Stop-WithMessage @"
Não encontrei o DocGen instalado. Procurei o docgen-cli.exe em:
  $looked
Instale o DocGen com o arquivo .msi da pasta installer. Se ele estiver em outra pasta, diga qual:
  -InstallDir "D:\Programas\DocGen-App"
"@
}

# Runs a command of DocGen in this window; the caller reads $LASTEXITCODE.
function Invoke-DocGen {
    param(
        [Parameter(Mandatory)] $DocGen,
        [Parameter(Mandatory)] [string[]] $Arguments,
        [string] $DataDir
    )
    $all = @($Arguments) + @(Get-DataDirArgument $DataDir)
    & $DocGen.Command @all
}

# The answer of a command as an object. JSON from DocGen is ASCII when the output cannot carry all
# of Unicode, so the encoding of the console does not matter here.
function Get-DocGenAnswer {
    param(
        [Parameter(Mandatory)] $DocGen,
        [Parameter(Mandatory)] [string[]] $Arguments,
        [string] $DataDir
    )
    # Windows PowerShell turns redirected error output into errors.
    $ErrorActionPreference = 'Continue'
    $all = @($Arguments) + @('--output=json') + @(Get-DataDirArgument $DataDir)
    $text = (& $DocGen.Command @all 2>$null) -join "`n"
    if (-not $text) {
        return $null
    }
    return $text | ConvertFrom-Json
}

function Get-DataDirArgument {
    param([string] $DataDir)
    if ($DataDir) {
        # Windows PowerShell quotes an argument with spaces, and a backslash before the closing
        # quote would escape it.
        '--data-dir=' + $DataDir.TrimEnd('\')
    }
}

# One argument of a command line, quoted as Windows programs read it back: Start-Process joins its
# arguments without quoting them.
function ConvertTo-NativeArgument {
    param([Parameter(Mandatory)] [AllowEmptyString()] [string] $Argument)
    if ($Argument -and $Argument -notmatch '[\s"]') {
        return $Argument
    }
    $escaped = [regex]::Replace($Argument, '(\\*)"', '$1$1\"')
    $escaped = [regex]::Replace($escaped, '(\\+)$', '$1$1')
    return '"' + $escaped + '"'
}

# Opens another PowerShell window, of the same version as this one.
function Start-PowerShellWindow {
    param([Parameter(Mandatory)] [string[]] $Arguments, [string] $Folder = $HOME)
    $shell = (Get-Process -Id $PID).Path
    $line = ($Arguments | ForEach-Object { ConvertTo-NativeArgument $_ }) -join ' '
    Start-Process -FilePath $shell -ArgumentList $line -WorkingDirectory $Folder
}

# --- The text of a PATH. An entry is compared as Windows compares folders: without case, and
# with or without a backslash at the end. Every other entry stays as it is, empty ones included.

function Test-PathEntry {
    param([AllowEmptyString()] [string] $Value, [Parameter(Mandatory)] [string] $Entry)
    foreach ($current in $Value.Split(';')) {
        if ($current.TrimEnd('\') -eq $Entry.TrimEnd('\')) {
            return $true
        }
    }
    return $false
}

function Add-PathEntry {
    param([AllowEmptyString()] [string] $Value, [Parameter(Mandatory)] [string] $Entry)
    if (Test-PathEntry -Value $Value -Entry $Entry) {
        return $Value
    }
    if (-not $Value) {
        return $Entry
    }
    # With a semicolon at the end, another one goes after the entry: taking the entry out then
    # gives the first text back.
    if ($Value.EndsWith(';')) {
        return "$Value$Entry;"
    }
    return "$Value;$Entry"
}

function Remove-PathEntry {
    param([AllowEmptyString()] [string] $Value, [Parameter(Mandatory)] [string] $Entry)
    $kept = @($Value.Split(';') | Where-Object { $_.TrimEnd('\') -ne $Entry.TrimEnd('\') })
    return $kept -join ';'
}
