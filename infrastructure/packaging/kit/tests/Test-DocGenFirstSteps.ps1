<#
Test of the guide of the first steps on a machine of the CI, in an account that is not an
administrator:

    powershell -NoProfile -ExecutionPolicy Bypass -File Test-DocGenFirstSteps.ps1 -Kit <the folder of the kit>

It creates the account and starts two sessions of it. The first one has the kit in its Downloads,
installs DocGen and types the commands for Windows of documentation/primeiros-passos.md, as they are
written and in their order. What the guide says in words, such as opening the installer, is done here
in the same place. The second one finds docgen on the PATH that the script of the kit changed, finds
what the first one left, and uninstalls.

It creates an account and changes a policy of the machine, so it only runs where CI is set. It undoes
both at the end.
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory)] [string] $Kit,
    # Which session of the account this is. The test starts them itself.
    [ValidateSet('first', 'second')] [string] $Session,
    [string] $Log
)

$Kit = (Resolve-Path -LiteralPath $Kit).ProviderPath
. ([IO.Path]::Combine($Kit, 'windows', 'DocGen.Common.ps1'))
$shell = (Get-Process -Id $PID).Path
$script:failures = 0

# --- What a session writes. The test shows all of it, and then the lines of the results again.

function Add-Text {
    param([AllowEmptyString()] [string] $Text)
    [IO.File]::AppendAllText($Log, "$Text`r`n")
}

function Add-Result {
    param([Parameter(Mandatory)] [bool] $Right, [Parameter(Mandatory)] [string] $What)
    if ($Right) {
        Add-Text "ok      $What"
    } else {
        $script:failures++
        Add-Text "FAILED  $What"
    }
}

# Types a command in this session, as it is in the guide, and gives back what it showed.
function Invoke-Typed {
    param([Parameter(Mandatory)] [string] $Command, [int] $Status = 0)
    # A person goes on after an error, and Windows PowerShell turns redirected error output into one.
    # The redirection is part of the command: outside it, what a program says there is not seen here.
    $ErrorActionPreference = 'Continue'
    Add-Text ''
    Add-Text "PS $((Get-Location).ProviderPath)> $Command"
    $wrong = New-Object Collections.ArrayList
    $global:LASTEXITCODE = $Status
    $clock = [Diagnostics.Stopwatch]::StartNew()
    $shown = @(try {
            Invoke-Expression "$Command 2>&1" | ForEach-Object {
                if ($_ -isnot [Management.Automation.ErrorRecord]) {
                    $_
                } else {
                    if ($_.FullyQualifiedErrorId -notlike 'NativeCommandError*') {
                        [void] $wrong.Add('an error of PowerShell')
                    }
                    [string] $_
                }
            } | Out-String -Stream -Width 160
        } catch {
            [void] $wrong.Add('it did not run')
            $_.Exception.Message
        })
    $seconds = $clock.Elapsed.TotalSeconds
    if ($global:LASTEXITCODE -ne $Status) {
        [void] $wrong.Add("exit status $global:LASTEXITCODE")
    }
    foreach ($line in $shown) {
        Add-Text $line
    }
    $why = if ($wrong.Count) { ": $($wrong -join ', ')" } else { '' }
    Add-Result ($wrong.Count -eq 0) ('{0} ({1:n1} s){2}' -f $Command, $seconds, $why)
    return $shown -join "`n"
}

# --- What the guide tells in words.

# Opens the installer of the kit, or removes what it installed, without its windows.
function Invoke-Installer {
    param([Parameter(Mandatory)] [string] $Action, [Parameter(Mandatory)] [string] $What)
    $installer = @(Get-ChildItem -Path ([IO.Path]::Combine($here, 'installer', '*.msi')))[0].FullName
    $record = [IO.Path]::Combine([IO.Path]::GetTempPath(), 'docgen-msi.log')
    $clock = [Diagnostics.Stopwatch]::StartNew()
    $process = Start-Process -FilePath 'msiexec.exe' -Wait -PassThru -ArgumentList (
        "$Action `"$installer`" /qn /norestart /l*v `"$record`"")
    Add-Text ''
    Add-Result ($process.ExitCode -eq 0) (
        '{0} ({1:n1} s, status {2})' -f $What, $clock.Elapsed.TotalSeconds, $process.ExitCode)
    if ($process.ExitCode -ne 0 -and (Test-Path -LiteralPath $record)) {
        Get-Content -LiteralPath $record -Tail 60 | ForEach-Object { Add-Text $_ }
    }
}

# Where Windows lists the DocGen of this user among the programs: its settings show both lists.
function Get-ProgramList {
    foreach ($hive in 'HKCU:', 'HKLM:') {
        $root = "$hive\Software\Microsoft\Windows\CurrentVersion\Uninstall"
        foreach ($entry in Get-ChildItem -Path $root -ErrorAction SilentlyContinue) {
            if ($entry.GetValue('DisplayName') -eq 'DocGen' -and
                ([string] $entry.GetValue('InstallLocation')).TrimEnd('\') -eq $program) {
                $hive
            }
        }
    }
}

# The commands of a guide for Windows, each one with the number of its section: the blocks under the
# name of this system, and the ones that are under none.
function Get-GuideCommand {
    param([Parameter(Mandatory)] [string] $Guide)
    $section = 0
    $system = 'Windows'
    $inside = $false
    foreach ($line in [IO.File]::ReadAllLines($Guide)) {
        if ($line.StartsWith('```')) {
            $inside = -not $inside
            if (-not $inside) {
                $system = 'Windows'
            }
        } elseif ($inside) {
            if ($system -eq 'Windows') {
                [pscustomobject]@{ Section = $section; Text = $line }
            }
        } elseif ($line -match '^## (\d+)\. ') {
            $section = [int] $Matches[1]
        } elseif ($line -match '^\*\*(Windows|Linux|macOS)\b') {
            $system = $Matches[1]
        }
    }
}

# The name and the SHA-256 of every file of the project, to compare.
function Get-ProjectText {
    $files = Get-ChildItem -LiteralPath $project -Recurse -File -Force | Sort-Object FullName
    return @($files | ForEach-Object {
            $_.FullName.Substring($project.Length) + ' ' + (Get-FileHash -LiteralPath $_.FullName).Hash
        }) -join "`n"
}

# This machine has Java and Python, and the one of a person may have neither: DocGen brings its own.
function Hide-JavaAndPython {
    Remove-Item -Path 'Env:JAVA_HOME*', 'Env:PYTHON*' -ErrorAction SilentlyContinue
    $env:Path = @($env:Path.Split(';') | Where-Object {
            -not [IO.File]::Exists("$_\java.exe") -and -not [IO.File]::Exists("$_\python.exe")
        }) -join ';'
    $left = @(Get-Command 'java.exe', 'python.exe' -CommandType Application -ErrorAction SilentlyContinue)
    Add-Result ($left.Count -eq 0) 'this session has no Java and no Python'
}

# --- The two sessions.

function Invoke-FirstSession {
    $principal = New-Object Security.Principal.WindowsPrincipal (
        [Security.Principal.WindowsIdentity]::GetCurrent())
    $administrator = $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
    Add-Result (-not $administrator) "this account is not an administrator: $($principal.Identity.Name)"
    Add-Result ($env:LOCALAPPDATA -eq [IO.Path]::Combine($env:USERPROFILE, 'AppData', 'Local')) (
        "its programs go to its own folder: $env:LOCALAPPDATA")
    Hide-JavaAndPython

    # Section 1: the .zip, extracted.
    [void] [IO.Directory]::CreateDirectory((Split-Path -Parent $here))
    Copy-Item -LiteralPath $Kit -Destination $here -Recurse
    Set-Location -LiteralPath $here
    $commands = @(Get-GuideCommand ([IO.Path]::Combine($here, 'documentation', 'primeiros-passos.md')))
    Add-Result ($commands.Count -ge 15) "the guide has $($commands.Count) commands for Windows"

    $shown = @{}
    $before = $null
    foreach ($section in 2..11) {
        if ($section -eq 3) {
            # The option 1 of the menu, by somebody in a hurry. The DocGen of another account of the
            # machine, which Windows may list for everybody, is not the one of this user.
            $check = 'powershell -ExecutionPolicy Bypass -File .\windows\Check-DocGen.ps1'
            $early = Invoke-Typed $check -Status 1
            Add-Result ($early -match 'encontrei o DocGen instalado') (
                'section 3: before the installer, the kit says what is missing')
            Invoke-Installer '/i' 'section 3: the installer of the kit'
            $lists = @(Get-ProgramList)
            Add-Result ($lists.Count -eq 1) "section 3: Windows lists the program ($($lists -join ', '))"
            [void] (Invoke-Typed $check)
        } elseif ($section -eq 8) {
            [void] [IO.Directory]::CreateDirectory((Split-Path -Parent $project))
            $example = [IO.Path]::Combine($here, 'examples', 'sample-project')
            Copy-Item -LiteralPath $example -Destination $project -Recurse
            $before = Get-ProjectText
        } elseif ($section -eq 9) {
            Set-Location -LiteralPath $project
        }
        $shown[$section] = @(foreach ($command in $commands | Where-Object { $_.Section -eq $section }) {
                $text = $command.Text.Replace('caminho/do/projeto', $project)
                $text = $text.Replace('o que procurar', 'chuva rega')
                if ($text -eq 'docgen serve') {
                    Start-Server
                    Invoke-Typed 'docgen status'
                } else {
                    Invoke-Typed $text
                }
            }) -join "`n"
    }

    $hash = $shown[2].Split("`n")[0].Trim()
    $times = [regex]::Matches($shown[2], "\b$hash\b", 'IgnoreCase').Count
    Add-Result ($hash.Length -eq 64 -and $times -eq 2) 'section 2: the hash of the installer is the one of the list'
    Add-Result ($shown[5] -match '^docgen \d') 'section 5: it shows the version'
    # The name of this account has an accent, and here it went through a pipe.
    Add-Result ($shown[8].IndexOf($project) -ge 0) 'section 8: the folder of the project is shown as it is'
    Add-Result ($shown[9] -match 'RF-03') 'section 9: the search finds the rule'
    Add-Result ($shown[10] -match 'Datas em UTC') 'section 10: the note is found'
    Add-Result ($server.WaitForExit(60000)) 'section 11: the server ended when it was asked to'
    Add-Result ($before -and $before -eq (Get-ProjectText)) 'no file of the project changed'
}

# docgen serve keeps its terminal busy, so it has one of its own.
function Start-Server {
    Add-Text ''
    Add-Text 'In another window: docgen serve'
    $script:server = Start-Process -FilePath $shell -PassThru -WindowStyle Hidden -ArgumentList (
        '-NoLogo', '-NoProfile', '-Command', '"docgen serve"')
    $file = [IO.Path]::Combine($data, 'runtime', 'server.json')
    $clock = [Diagnostics.Stopwatch]::StartNew()
    while (-not (Test-Path -LiteralPath $file) -and $clock.Elapsed.TotalSeconds -lt 90) {
        Start-Sleep -Milliseconds 300
    }
    Add-Result (Test-Path -LiteralPath $file) (
        'docgen serve, in another window ({0:n1} s)' -f $clock.Elapsed.TotalSeconds)
}

function Invoke-SecondSession {
    # Nobody told this session where DocGen is.
    Hide-JavaAndPython
    Set-Location -LiteralPath $project
    Add-Result ((Invoke-Typed 'docgen --version') -match '^docgen \d') 'a new terminal finds docgen by itself'
    Add-Result ((Invoke-Typed 'docgen project list') -match '\bhorta\b') 'the project is still there'
    Add-Result ((Invoke-Typed 'docgen memory search "datas"') -match 'Datas em UTC') 'the note is still there'
    Add-Result ((Invoke-Typed 'docgen workspace') -match '\bhorta\b') 'the summary of everything shows the project'
    [void] (Invoke-Typed 'docgen backup create')
    [void] (Invoke-Typed 'docgen backup verify')
    Set-Location -LiteralPath $here
    [void] (Invoke-Typed 'docgen doctor --export=diagnostico.md')
    $report = [IO.File]::ReadAllText([IO.Path]::Combine($here, 'diagnostico.md'))
    $private = @($env:USERNAME, '\Users\' | Where-Object {
            $report.IndexOf($_, [StringComparison]::OrdinalIgnoreCase) -ge 0
        })
    Add-Result ($report.Length -gt 500 -and $private.Count -eq 0) 'the report to share does not say who the user is'

    # docs/usuario/instalacao.md, section 8.
    [void] (Invoke-Typed 'powershell -ExecutionPolicy Bypass -File .\windows\Set-DocGenPath.ps1 -Remove')
    $path = [string] (Get-Item -LiteralPath 'HKCU:\Environment').GetValue('Path', '')
    Add-Result ($path.IndexOf('DocGen', [StringComparison]::OrdinalIgnoreCase) -lt 0) (
        'the PATH of the user has no DocGen')
    Invoke-Installer '/x' 'the removal'
    Add-Result (@(Get-ProgramList).Count -eq 0) 'Windows does not list it any more'
    Add-Result (-not (Test-Path -LiteralPath $program)) 'the program is gone'
    Add-Result (Test-Path -LiteralPath ([IO.Path]::Combine($data, 'database', 'docgen.mv.db'))) 'the data stays'
}

if ($Session) {
    $here = [IO.Path]::Combine($env:USERPROFILE, 'Downloads', 'docgen-Windows-kit')
    $project = [IO.Path]::Combine($env:USERPROFILE, 'Projetos', 'horta')
    $program = [IO.Path]::Combine($env:LOCALAPPDATA, 'DocGen-App')
    $data = [IO.Path]::Combine($env:LOCALAPPDATA, 'DocGen')
    $script:server = $null
    $clock = [Diagnostics.Stopwatch]::StartNew()
    try {
        if ($Session -eq 'first') { Invoke-FirstSession } else { Invoke-SecondSession }
    } catch {
        Add-Result $false "the session stopped: $($_.Exception.Message)"
        Add-Text $_.InvocationInfo.PositionMessage
    } finally {
        if ($script:server -and -not $script:server.HasExited) {
            & taskkill.exe /PID $script:server.Id /T /F | Out-Null
        }
    }
    Add-Text ''
    Add-Result ($script:failures -eq 0) ('the {0} session, in {1:n0} s' -f $Session, $clock.Elapsed.TotalSeconds)
    exit [int] ($script:failures -gt 0)
}

# --- The test.

if (-not $env:CI) {
    Stop-WithMessage 'This test creates an account and changes a policy of the machine. It only runs on the CI.'
}
# A name as people have, with a space and an accent; this file is ASCII only.
$account = "Ana J$([char] 0xFA)lia"
$password = ConvertTo-SecureString ('aA1!' + [guid]::NewGuid().ToString('N')) -AsPlainText -Force
# Windows Server refuses by itself what Windows 10 and 11 allow: an installation by somebody who is not
# an administrator. 0 is how they have it.
$policy = 'HKLM:\SOFTWARE\Policies\Microsoft\Windows\Installer'
$shared = [IO.Path]::Combine($env:PUBLIC, 'docgen-first-steps')

# Starts a session of the account, as if it had signed in, and shows what it wrote.
function Invoke-Account {
    param([Parameter(Mandatory)] [string] $Name)
    $file = [IO.Path]::Combine($shared, "$Name.log")
    $arguments = '-NoLogo', '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File',
        [IO.Path]::Combine($shared, 'session.ps1'), '-Kit', [IO.Path]::Combine($shared, 'kit'),
        '-Session', $Name, '-Log', $file
    $start = New-Object Diagnostics.ProcessStartInfo
    $start.FileName = $shell
    $start.Arguments = ($arguments | ForEach-Object { ConvertTo-NativeArgument $_ }) -join ' '
    $start.UserName = $account
    $start.Domain = $env:COMPUTERNAME
    $start.Password = $password
    $start.LoadUserProfile = $true
    $start.UseShellExecute = $false
    $start.WorkingDirectory = $shared
    $process = [Diagnostics.Process]::Start($start)
    $ended = $process.WaitForExit(15 * 60 * 1000)
    if (-not $ended) {
        & taskkill.exe /PID $process.Id /T /F | Out-Null
    }
    $text = if (Test-Path -LiteralPath $file) { [IO.File]::ReadAllText($file) } else { '' }
    Write-Host "::group::What the $Name session of the account shows"
    Write-Host $text
    Write-Host '::endgroup::'
    $results = @($text -split "`r?`n" | Where-Object { $_ -match '^(ok|FAILED) {2,}' })
    $results | ForEach-Object { Write-Host $_ }
    if (-not $ended) {
        Write-Host "FAILED  the $Name session did not end"
    } elseif (-not $results.Count) {
        Write-Host "FAILED  the $Name session wrote nothing and ended with $($process.ExitCode)"
    }
    return $ended -and $process.ExitCode -eq 0 -and $results.Count -gt 0
}

$newPolicy = -not (Test-Path -Path $policy)
$oldValue = if ($newPolicy) { $null } else { (Get-Item -Path $policy).GetValue('DisableMSI') }
$right = $false
try {
    if ($newPolicy) {
        [void] (New-Item -Path $policy -Force)
    }
    Set-ItemProperty -Path $policy -Name 'DisableMSI' -Value 0 -Type DWord

    $user = New-LocalUser -Name $account -Password $password -AccountNeverExpires
    # The group of everybody that can sign in, by the number that it has in every language.
    Add-LocalGroupMember -SID 'S-1-5-32-545' -Member $user

    [void] [IO.Directory]::CreateDirectory($shared)
    & icacls.exe $shared /grant "*$($user.SID):(OI)(CI)M" /Q | Out-Null
    Copy-Item -LiteralPath $Kit -Destination ([IO.Path]::Combine($shared, 'kit')) -Recurse
    Copy-Item -LiteralPath $PSCommandPath -Destination ([IO.Path]::Combine($shared, 'session.ps1'))

    $first = Invoke-Account 'first'
    $second = Invoke-Account 'second'
    $right = $first -and $second
} finally {
    if ($null -ne $oldValue) {
        Set-ItemProperty -Path $policy -Name 'DisableMSI' -Value $oldValue -Type DWord
    } else {
        Remove-ItemProperty -Path $policy -Name 'DisableMSI' -ErrorAction SilentlyContinue
    }
    if ($newPolicy) {
        Remove-Item -Path $policy -ErrorAction SilentlyContinue
    }
    Remove-LocalUser -Name $account -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $shared -Recurse -Force -ErrorAction SilentlyContinue
}
if (-not $right) {
    exit 1
}
Write-Host 'The guide works as it is written, in an account that is not an administrator.'
exit 0
