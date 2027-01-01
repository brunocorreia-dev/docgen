<#
Tests of the scripts of the kit, on Windows, with DocGen installed by its .msi:

    powershell -NoProfile -ExecutionPolicy Bypass -File Test-DocGenKit.ps1 -Kit <the folder of the kit>

They run each script as the user does and look at what it prints, its exit status and what it leaves
behind. Everything goes to a temporary folder and to a registry key of its own; the last test proves
that the PATH of the user and of the machine did not change. The scripts write in Portuguese, and the
code page of a console may have no letter with an accent, so only words without one are compared.

-WithoutProduct leaves out the tests that start DocGen.
#>
[CmdletBinding()]
param([Parameter(Mandatory)] [string] $Kit, [switch] $WithoutProduct)

$Kit = (Resolve-Path -LiteralPath $Kit).ProviderPath
$scripts = Join-Path $Kit 'windows'
. (Join-Path $scripts 'DocGen.Common.ps1')

# This file is ASCII only: Windows PowerShell 5.1 reads the others in the encoding of the system.
$accent = [string] [char] 0xE9
$japanese = -join [char[]] (0x65E5, 0x672C)
$shell = (Get-Process -Id $PID).Path
$run = [guid]::NewGuid().ToString('N').Substring(0, 8)
$work = [IO.Path]::Combine([IO.Path]::GetTempPath(), "DocGen kit $accent $run")
$registry = 'HKCU:\Software\DocGenKitTest'
$script:passed = 0
$script:failed = @()

function Test-Case {
    param([Parameter(Mandatory)] [string] $Name, [Parameter(Mandatory)] [scriptblock] $Body)
    $clock = [Diagnostics.Stopwatch]::StartNew()
    try {
        & $Body
        $script:passed++
        Write-Host ('ok      {0} ({1:n1} s)' -f $Name, $clock.Elapsed.TotalSeconds)
    } catch {
        $script:failed += $Name
        Write-Host ('FAILED  {0} ({1:n1} s)' -f $Name, $clock.Elapsed.TotalSeconds)
        Write-Host "        $($_.Exception.Message)"
        Write-Host "        $($_.InvocationInfo.PositionMessage)"
    }
}

function Assert-Equal {
    param($Expected, $Actual, [string] $What = 'value')
    if ($Expected -cne $Actual) {
        throw "$What is <$Actual>, not <$Expected>"
    }
}

function Assert-Contains {
    param([string] $Text, [string] $Part)
    if ($Text.IndexOf($Part, [StringComparison]::Ordinal) -lt 0) {
        throw "<$Part> is not in this output:`n$Text"
    }
}

# What a person would have read, folded in the log: the tests compare only a few words of it.
function Show-Text {
    param([Parameter(Mandatory)] [string] $Title, [Parameter(Mandatory)] [AllowEmptyString()] [string] $Text)
    Write-Host "::group::$Title"
    Write-Host $Text
    Write-Host '::endgroup::'
}

# Runs a script of the kit in a PowerShell of its own, like the user, and gives back all it wrote.
function Invoke-KitScript {
    param([Parameter(Mandatory)] [string] $Name, [string[]] $Arguments = @())
    # Windows PowerShell turns redirected error output into errors.
    $ErrorActionPreference = 'Continue'
    $output = & $shell -NoLogo -NoProfile -ExecutionPolicy Bypass -File (Join-Path $scripts $Name) @Arguments 2>&1
    $status = $LASTEXITCODE
    return [pscustomobject]@{ Status = $status; Text = ($output | ForEach-Object { [string] $_ }) -join "`n" }
}

# Runs DocGen.cmd, answers the menu and gives back all it wrote.
function Invoke-Menu {
    param([Parameter(Mandatory)] [string[]] $Arguments, [Parameter(Mandatory)] [AllowEmptyString()] [string[]] $Typed)
    $ErrorActionPreference = 'Continue'
    $output = $Typed | & ([IO.Path]::Combine($Kit, 'DocGen.cmd')) @Arguments 2>&1
    $status = $LASTEXITCODE
    return [pscustomobject]@{ Status = $status; Text = ($output | ForEach-Object { [string] $_ }) -join "`n" }
}

# Runs Set-DocGenPath.ps1 for the stand-in, on the key of the tests, and expects it to work.
function Set-TestPath {
    param([Parameter(Mandatory)] [string] $When, [string[]] $Options = @())
    $result = Invoke-KitScript 'Set-DocGenPath.ps1' (@('-InstallDir', $standIn, '-EnvironmentKey', $key) + $Options)
    Assert-Equal 0 $result.Status "exit status of Set-DocGenPath $When"
}

function New-Folder {
    param([Parameter(Mandatory)] [string] $Name)
    $folder = [IO.Path]::Combine($work, $Name)
    [void] [IO.Directory]::CreateDirectory($folder)
    return $folder
}

# A folder that looks like an installation; nothing in it can run.
function New-StandIn {
    param([Parameter(Mandatory)] [string] $Name, [switch] $WithoutBin)
    $folder = New-Folder $Name
    [IO.File]::WriteAllText([IO.Path]::Combine($folder, 'docgen-cli.exe'), '')
    if (-not $WithoutBin) {
        [void] (New-Folder ([IO.Path]::Combine($Name, 'bin')))
        [IO.File]::WriteAllText([IO.Path]::Combine($folder, 'bin', 'docgen.exe'), '')
    }
    return $folder
}

function Wait-Until {
    param([Parameter(Mandatory)] [string] $What, [Parameter(Mandatory)] [scriptblock] $Condition)
    $clock = [Diagnostics.Stopwatch]::StartNew()
    while (-not (& $Condition)) {
        if ($clock.Elapsed.TotalSeconds -gt 90) {
            throw "waited 90 seconds for $What"
        }
        Start-Sleep -Milliseconds 300
    }
}

$machineKey = 'HKLM:\SYSTEM\CurrentControlSet\Control\Session Manager\Environment'

function Get-StoredPath {
    param([Parameter(Mandatory)] [string] $Key)
    $asStored = [Microsoft.Win32.RegistryValueOptions]::DoNotExpandEnvironmentNames
    return [string] (Get-Item -LiteralPath $Key).GetValue('Path', '', $asStored)
}

$userPath = Get-StoredPath 'HKCU:\Environment'
$machinePath = Get-StoredPath $machineKey

try {
    # --- The text of a PATH and of a command line.

    Test-Case 'an entry goes into a PATH once, and taking it out gives the first text back' {
        $entry = 'C:\Users\Ana Luiza\AppData\Local\DocGen-App\bin'
        $values = '', 'C:\a', 'C:\a;C:\b;', ';C:\a;;C:\b', '%USERPROFILE%\bin;C:\B\', "C:\$accent $japanese;D:\x"
        foreach ($value in $values) {
            $changed = Add-PathEntry -Value $value -Entry $entry
            Assert-Equal $true (Test-PathEntry -Value $changed -Entry $entry) "the entry in <$changed>"
            Assert-Equal $true $changed.StartsWith($value, [StringComparison]::Ordinal) "<$value> kept"
            Assert-Equal $changed (Add-PathEntry -Value $changed -Entry $entry) 'the second time'
            Assert-Equal $value (Remove-PathEntry -Value $changed -Entry $entry) 'without the entry'
        }
    }

    Test-Case 'the same folder with other case or with a backslash at the end is the same entry' {
        $value = 'C:\Apps\DOCGEN\bin\;C:\b'
        Assert-Equal $value (Add-PathEntry -Value $value -Entry 'c:\apps\docgen\bin') 'with the entry'
        Assert-Equal 'C:\b' (Remove-PathEntry -Value $value -Entry 'c:\apps\docgen\bin') 'without the entry'
        Assert-Equal $false (Test-PathEntry -Value 'C:\Apps\DocGen\bin2;C:\Apps' -Entry 'C:\Apps\DocGen\bin')
    }

    Test-Case 'a new window receives each argument as it was' {
        [void] (New-Folder 'echo')
        $echo = [IO.Path]::Combine($work, 'echo', 'echo.ps1')
        $received = [IO.Path]::Combine($work, 'echo', 'received.txt')
        [IO.File]::WriteAllText($echo, '[IO.File]::WriteAllLines($args[0], [string[]] $args)')
        $arguments = $received, 'plain', 'with space', 'a "quote"', 'C:\ends with\', 'C:\no-space\',
            'a\"b', '\\', "$accent $japanese", 'R&D 50% ^ <a|b>'
        $line = (@('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', $echo) + $arguments |
            ForEach-Object { ConvertTo-NativeArgument $_ }) -join ' '
        Start-Process -FilePath $shell -ArgumentList $line -Wait -WindowStyle Hidden
        Assert-Equal ($arguments -join "`n") ([IO.File]::ReadAllLines($received) -join "`n") 'what arrived'
    }

    # --- Without DocGen.

    Test-Case 'without DocGen in the folder, every script says where it looked and starts nothing' {
        $empty = New-Folder 'sem nada'
        $runs = [ordered]@{
            'Check-DocGen.ps1' = @()
            'Start-DocGen.ps1' = @('-Option', '3')
            'Start-DocGenServer.ps1' = @()
            'Stop-DocGenServer.ps1' = @()
            'Start-DocGenDemo.ps1' = @('-NoPause')
            'Open-DocGenTerminal.ps1' = @()
            'Set-DocGenPath.ps1' = @('-EnvironmentKey', 'HKCU:\Software\DocGenKitTest\none')
        }
        foreach ($name in $runs.Keys) {
            $result = Invoke-KitScript $name (@('-InstallDir', $empty) + $runs[$name])
            Assert-Equal 1 $result.Status "$name, exit status"
            Assert-Contains $result.Text 'docgen-cli.exe'
            Assert-Contains $result.Text 'sem nada'
            Assert-Contains $result.Text '-InstallDir'
        }
    }

    Test-Case 'a package from before the bin folder has no docgen to put on the PATH' {
        $old = New-StandIn 'antigo' -WithoutBin
        foreach ($name in 'Open-DocGenTerminal.ps1', 'Set-DocGenPath.ps1') {
            $result = Invoke-KitScript $name @('-InstallDir', $old)
            Assert-Equal 1 $result.Status "$name, exit status"
            Assert-Contains $result.Text 'a pasta bin'
        }
    }

    # --- The PATH of the user, in a key that only the tests use.

    $standIn = New-StandIn "Meu DocGen $accent $japanese"
    $bin = [IO.Path]::Combine($standIn, 'bin')
    $key = "$registry\Environment"

    foreach ($case in @(
            @{ Name = 'with variables'; Value = '%USERPROFILE%\bin;C:\Outra Pasta'; Kind = 'ExpandString' },
            @{ Name = 'as plain text'; Value = 'C:\a;C:\b;'; Kind = 'String' })) {
        Test-Case "the PATH of the user $($case.Name) keeps its text and its kind" {
            [void] (New-Item -Path $key -Force)
            Set-ItemProperty -LiteralPath $key -Name 'Path' -Value $case.Value -Type $case.Kind
            Set-ItemProperty -LiteralPath $key -Name 'TEMP' -Value 'other' -Type 'String'

            Set-TestPath 'with -WhatIf' '-WhatIf'
            Assert-Equal $case.Value (Get-StoredPath $key) 'the PATH after -WhatIf'

            foreach ($time in 'the first time', 'the second time') {
                Set-TestPath $time
                Assert-Equal (Add-PathEntry -Value $case.Value -Entry $bin) (Get-StoredPath $key) "the PATH $time"
            }
            Assert-Equal $case.Kind ([string] (Get-Item -LiteralPath $key).GetValueKind('Path')) 'the kind'

            foreach ($time in 'the first time', 'the second time') {
                Set-TestPath "with -Remove $time" '-Remove'
                Assert-Equal $case.Value (Get-StoredPath $key) "the PATH after -Remove $time"
            }
            Assert-Equal $case.Kind ([string] (Get-Item -LiteralPath $key).GetValueKind('Path')) 'the kind at the end'
            Assert-Equal 'other' (Get-Item -LiteralPath $key).GetValue('TEMP') 'the other variable'
        }
    }

    Test-Case 'a user without a PATH gets one, and has none again after -Remove' {
        Remove-Item -LiteralPath $registry -Recurse -Force -ErrorAction SilentlyContinue
        [void] (New-Item -Path $key -Force)
        Set-TestPath 'without a PATH'
        Assert-Equal $bin (Get-StoredPath $key) 'the PATH'
        Set-TestPath 'with -Remove' '-Remove'
        Assert-Equal 0 @((Get-Item -LiteralPath $key).GetValueNames()).Count 'how many variables'
    }

    Test-Case 'a folder that a PATH cannot hold is refused' {
        [void] (New-Item -Path $key -Force)
        foreach ($name in 'a;b', '100%') {
            $folder = New-StandIn $name
            $result = Invoke-KitScript 'Set-DocGenPath.ps1' @('-InstallDir', $folder, '-EnvironmentKey', $key)
            Assert-Equal 1 $result.Status "exit status for <$name>"
            Assert-Equal '' (Get-StoredPath $key) 'the PATH'
        }
    }

    # --- With the installed DocGen. No script is told where it is: they have to find it.

    if (-not $WithoutProduct) {
        $installed = Find-DocGen
        Write-Host "DocGen in $($installed.Folder)"
        $data = [IO.Path]::Combine($work, "dados $accent")

        Test-Case 'the installation is found and is in order' {
            Assert-Equal $true ($null -ne $installed.Bin) 'the bin folder'
            $result = Invoke-KitScript 'Check-DocGen.ps1' @('-DataDir', $data)
            Assert-Equal 0 $result.Status 'exit status'
            Assert-Contains $result.Text $installed.Command
            Assert-Contains $result.Text 'em ordem'
        }

        Test-Case 'in another folder, with a space and an accent, it runs, and a missing file is noticed' {
            $copy = [IO.Path]::Combine($work, "Meus Programas $accent", 'DocGen')
            [void] (New-Folder "Meus Programas $accent")
            Copy-Item -LiteralPath $installed.Folder -Destination $copy -Recurse
            $whole = Invoke-KitScript 'Check-DocGen.ps1' @('-InstallDir', $copy, '-DataDir', $data)
            Assert-Equal 0 $whole.Status 'exit status of the whole copy'
            Remove-Item -LiteralPath ([IO.Path]::Combine($copy, 'app', 'legal', 'THIRD-PARTY-NOTICES.md'))
            $broken = Invoke-KitScript 'Check-DocGen.ps1' @('-InstallDir', $copy, '-DataDir', $data)
            Assert-Equal 1 $broken.Status 'exit status without a file'
            Assert-Contains $broken.Text 'THIRD-PARTY-NOTICES.md'
            Remove-Item -LiteralPath $copy -Recurse -Force
        }

        Test-Case 'the menu prepares DocGen, examines it and shows the projects' {
            $prepared = Invoke-KitScript 'Start-DocGen.ps1' @('-DataDir', $data, '-Option', '2')
            Show-Text 'Option 2 of the menu: prepare DocGen' $prepared.Text
            Assert-Equal 0 $prepared.Status 'exit status of option 2'
            Assert-Equal $true (Test-Path -LiteralPath ([IO.Path]::Combine($data, 'database'))) 'the database'
            $examined = Invoke-KitScript 'Start-DocGen.ps1' @('-DataDir', $data, '-Option', '3')
            Show-Text 'Option 3 of the menu: examine this machine' $examined.Text
            Assert-Equal 0 $examined.Status 'exit status of option 3'
            Assert-Contains $examined.Text '> docgen doctor'
            $projects = Invoke-KitScript 'Start-DocGen.ps1' @('-DataDir', $data, '-Option', '5')
            Assert-Equal 0 $projects.Status 'exit status of option 5'
            Assert-Contains $projects.Text '> docgen project recent'
        }

        Test-Case 'DocGen.cmd opens the menu, which goes on after an unknown option until 8' {
            $result = Invoke-Menu -Arguments '-DataDir', $data -Typed 'x', '', '5', '8', '5'
            Assert-Equal 0 $result.Status 'exit status'
            Assert-Equal 4 ([regex]::Matches($result.Text, '8\. Sair')).Count 'how many times the menu showed up'
            Assert-Equal 1 ([regex]::Matches($result.Text, '> docgen project recent')).Count 'how many times 5 ran'
        }

        Test-Case 'the menu ends when there is nothing more to read' {
            $result = Invoke-Menu -Arguments '-DataDir', $data -Typed 'x'
            Assert-Equal 0 $result.Status 'exit status'
            Assert-Equal 2 ([regex]::Matches($result.Text, '8\. Sair')).Count 'how many times the menu showed up'
        }

        Test-Case 'the menu opens the first guide' {
            $before = @(Get-Process -Name 'notepad' -ErrorAction SilentlyContinue | ForEach-Object { $_.Id })
            $result = Invoke-KitScript 'Start-DocGen.ps1' @('-DataDir', $data, '-Option', '6')
            Assert-Equal 0 $result.Status 'exit status'
            Wait-Until 'the guide in Notepad' {
                @(Get-Process -Name 'notepad' -ErrorAction SilentlyContinue |
                        Where-Object { $_.Id -notin $before }).Count -gt 0
            }
            Get-Process -Name 'notepad' | Where-Object { $_.Id -notin $before } | Stop-Process -Force
        }

        Test-Case 'the demonstration ends without changing the example and leaves nothing behind' {
            # From the menu, with an Enter for each step.
            $result = Invoke-Menu -Arguments '-DataDir', $data -Typed (@('7') + @('') * 11 + @('8'))
            Show-Text 'Option 7 of the menu: the demonstration' $result.Text
            Assert-Equal 0 $result.Status 'exit status'
            Assert-Contains $result.Text 'arquivos do projeto mudou.'
            $left = @(Get-ChildItem -LiteralPath ([IO.Path]::GetTempPath()) -Filter 'DocGen-demo-*')
            Assert-Equal 0 $left.Count 'how many folders of a demonstration are left'
        }

        Test-Case 'the terminal has the docgen command, in the folder of a project' {
            $project = New-Folder "Minha API $accent"
            $answer = [IO.Path]::Combine($work, 'terminal.txt')
            # It gets its name when it is whole: --version alone has more than one line.
            $command = "docgen --version > '$answer.part'; (Get-Location).ProviderPath >> '$answer.part'; " +
                "Move-Item -LiteralPath '$answer.part' -Destination '$answer'; exit"
            $result = Invoke-KitScript 'Open-DocGenTerminal.ps1' @(
                '-DataDir', $data, '-Folder', $project, '-Command', $command)
            Assert-Equal 0 $result.Status 'exit status'
            Wait-Until 'the answer of the terminal' { Test-Path -LiteralPath $answer }
            $lines = @(Get-Content -LiteralPath $answer)
            Assert-Equal $true $lines[0].StartsWith('docgen ') "the version <$($lines[0])>"
            Assert-Equal $project $lines[-1] 'the folder'
        }

        Test-Case 'a backslash at the end of a folder with spaces is read, or the answer says to leave it out' {
            $folder = New-Folder "Meus Projetos $accent"
            # Windows PowerShell 5.1 joins that backslash to the quote it puts after it; 7 does not.
            $ErrorActionPreference = 'Continue'
            $output = & $installed.Command 'project' 'add' "--data-dir=$data" "$folder\" 2>&1
            $status = $LASTEXITCODE
            $text = ($output | ForEach-Object { [string] $_ }) -join "`n"
            Show-Text 'docgen project add, with a backslash at the end of the folder' $text
            if ($PSVersionTable.PSVersion.Major -ge 7) {
                Assert-Equal 0 $status 'exit status'
                Assert-Contains $text 'Registered project'
            } else {
                Assert-Equal 2 $status 'exit status'
                Assert-Contains $text 'Leave out the backslash at the end'
            }
        }

        Test-Case 'stopping the server of a data folder leaves the server of another one running' {
            $servers = @{}
            foreach ($name in 'um', 'dois') {
                $folder = [IO.Path]::Combine($work, "servidor $name")
                $line = (@('-NoLogo', '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File',
                        (Join-Path $scripts 'Start-DocGenServer.ps1'), '-DataDir', $folder, '-Port', '0') |
                    ForEach-Object { ConvertTo-NativeArgument $_ }) -join ' '
                $window = Start-Process -FilePath $shell -ArgumentList $line -PassThru -WindowStyle Hidden
                $servers[$name] = @{ Folder = $folder; Window = $window }
            }
            try {
                foreach ($server in $servers.Values) {
                    $file = [IO.Path]::Combine($server.Folder, 'runtime', 'server.json')
                    Wait-Until "the server of $($server.Folder)" { Test-Path -LiteralPath $file }
                }
                $stopped = Invoke-KitScript 'Stop-DocGenServer.ps1' @('-DataDir', $servers.um.Folder)
                Assert-Equal 0 $stopped.Status 'exit status'
                Wait-Until 'the first server to end' { $servers.um.Window.HasExited }
                Assert-Equal $false $servers.dois.Window.HasExited 'whether the other server ended'
                $again = Invoke-KitScript 'Stop-DocGenServer.ps1' @('-DataDir', $servers.um.Folder)
                Assert-Equal 0 $again.Status 'exit status without a server'
                # The menu stops the other one.
                $menu = Invoke-KitScript 'Start-DocGen.ps1' @('-DataDir', $servers.dois.Folder, '-Option', 'S')
                Assert-Equal 0 $menu.Status 'exit status of option S'
                Wait-Until 'the other server to end' { $servers.dois.Window.HasExited }
            } finally {
                foreach ($server in $servers.Values) {
                    if (-not $server.Window.HasExited) {
                        & taskkill.exe /PID $server.Window.Id /T /F | Out-Null
                    }
                }
            }
        }
    }

    Test-Case 'the PATH of the user and of the machine are the ones from the start' {
        Assert-Equal $userPath (Get-StoredPath 'HKCU:\Environment') 'the PATH of the user'
        Assert-Equal $machinePath (Get-StoredPath $machineKey) 'the PATH of the machine'
    }
} finally {
    Remove-Item -LiteralPath $registry -Recurse -Force -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $work -Recurse -Force -ErrorAction SilentlyContinue
}

Write-Host ''
Write-Host "PowerShell $($PSVersionTable.PSVersion): $($script:passed) passed, $($script:failed.Count) failed"
if ($script:failed -or -not $script:passed) {
    exit 1
}
exit 0
