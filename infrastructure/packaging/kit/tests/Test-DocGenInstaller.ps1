<#
Tests of the .msi on a machine of the CI: what docs/usuario/instalacao.md says about updating and
uninstalling DocGen, and that the data stays through all of it.

    powershell -NoProfile -ExecutionPolicy Bypass -File Test-DocGenInstaller.ps1 -Installer DocGen-0.1.0.msi

DocGen has to be installed by that same file. The test uninstalls it at the end, and it uses the
data folder of the account, so it only runs where CI is set and there is no data yet.

The other builds are copies of the installer with other numbers in its tables, the ones that
jpackage derives from the version: they show what Windows does with the numbers, not what another
version of DocGen does with the data.
#>
[CmdletBinding()]
param([Parameter(Mandatory)] [string] $Installer)

. (Join-Path $PSScriptRoot '..\windows\DocGen.Common.ps1')

if (-not $env:CI) {
    Stop-WithMessage 'This test uninstalls DocGen and uses the data folder of the account. It only runs on the CI.'
}
$data = [IO.Path]::Combine($env:LOCALAPPDATA, 'DocGen')
if (Test-Path -LiteralPath $data) {
    Stop-WithMessage "There is data in $data already."
}
$Installer = (Resolve-Path -LiteralPath $Installer).ProviderPath
$run = [guid]::NewGuid().ToString('N').Substring(0, 8)
$work = [IO.Path]::Combine([IO.Path]::GetTempPath(), "docgen-installer-$run")
[void] [IO.Directory]::CreateDirectory($work)
# ERROR_PRODUCT_VERSION
$anotherVersionInstalled = 1638
$script:failures = 0

# A check that fails does not stop the test: what comes after it says more about what happened.
function Assert-Equal {
    param($Expected, $Actual, [Parameter(Mandatory)] [string] $What)
    if ($Expected -ceq $Actual) {
        Write-Host "ok      $What`: $Actual"
    } else {
        $script:failures++
        Write-Host "FAILED  $What is <$Actual>, not <$Expected>"
    }
}

# Nor does a part that cannot go on stop the ones after it.
function Invoke-Part {
    param([Parameter(Mandatory)] [string] $Name, [Parameter(Mandatory)] [scriptblock] $Body)
    Write-Host "--- $Name"
    try {
        & $Body
    } catch {
        $script:failures++
        Write-Host "FAILED  $($_.Exception.Message)"
        Write-Host "        $($_.InvocationInfo.PositionMessage)"
    }
}

function Assert-Installer {
    param(
        [Parameter(Mandatory)] [int] $Expected,
        [Parameter(Mandatory)] [string] $Action,
        [Parameter(Mandatory)] [string] $Product,
        [Parameter(Mandatory)] [string] $What
    )
    $log = [IO.Path]::Combine($work, 'msi.log')
    $line = "$Action `"$Product`" /qn /norestart /l*v `"$log`""
    $process = Start-Process -FilePath 'msiexec.exe' -ArgumentList $line -Wait -PassThru
    Assert-Equal $Expected $process.ExitCode $What
    if ($Expected -ne $process.ExitCode -and (Test-Path -LiteralPath $log)) {
        Get-Content -LiteralPath $log -Tail 60
    }
}

# What Windows Installer has as DocGen, for this user or for the machine (7: every way to install).
function Get-Installed {
    $windowsInstaller = New-Object -ComObject WindowsInstaller.Installer
    foreach ($product in $windowsInstaller.ProductsEx('', '', 7)) {
        # A product of somebody else may be there without a name.
        $name = try { $product.InstallProperty('ProductName') } catch { $null }
        if ($name -eq 'DocGen') {
            [pscustomobject]@{
                Product = [string] $product.ProductCode()
                Version = [string] $product.InstallProperty('VersionString')
            }
        }
    }
}

# A copy of the installer that Windows takes for another build and, with a version, for that version.
function New-Build {
    param([Parameter(Mandatory)] [string] $Name, [string] $Version)
    $copy = [IO.Path]::Combine($work, $Name)
    Copy-Item -LiteralPath $Installer -Destination $copy
    $invoke = [Reflection.BindingFlags]::InvokeMethod
    $get = [Reflection.BindingFlags]::GetProperty
    $set = [Reflection.BindingFlags]::SetProperty
    $windowsInstaller = New-Object -ComObject WindowsInstaller.Installer
    # 1: the changes are written when the database commits them.
    $database = $windowsInstaller.GetType().InvokeMember('OpenDatabase', $invoke, $null, $windowsInstaller, @($copy, 1))

    function Invoke-Sql {
        param([string] $Sql)
        $view = $database.GetType().InvokeMember('OpenView', $invoke, $null, $database, @($Sql))
        [void] $view.GetType().InvokeMember('Execute', $invoke, $null, $view, $null)
        [void] $view.GetType().InvokeMember('Close', $invoke, $null, $view, $null)
        [void] [Runtime.InteropServices.Marshal]::ReleaseComObject($view)
    }

    function Read-Value {
        param([string] $Sql)
        $view = $database.GetType().InvokeMember('OpenView', $invoke, $null, $database, @($Sql))
        [void] $view.GetType().InvokeMember('Execute', $invoke, $null, $view, $null)
        $record = $view.GetType().InvokeMember('Fetch', $invoke, $null, $view, $null)
        $value = $record.GetType().InvokeMember('StringData', $get, $null, $record, @(1))
        [void] $view.GetType().InvokeMember('Close', $invoke, $null, $view, $null)
        [void] [Runtime.InteropServices.Marshal]::ReleaseComObject($view)
        return $value
    }

    if ($Version) {
        $product = '{' + [guid]::NewGuid().ToString().ToUpperInvariant() + '}'
        $setProperty = 'UPDATE `Property` SET `Value` = ''{1}'' WHERE `Property` = ''{0}'''
        Invoke-Sql ($setProperty -f 'ProductVersion', $Version)
        Invoke-Sql ($setProperty -f 'ProductCode', $product)
        # The limits of a version are part of the key of a row, so each row is written again.
        $readColumn = 'SELECT `{1}` FROM `Upgrade` WHERE `ActionProperty` = ''{0}'''
        $deleteRow = 'DELETE FROM `Upgrade` WHERE `ActionProperty` = ''{0}'''
        $insertRow = 'INSERT INTO `Upgrade` (`UpgradeCode`, `{1}`, `Attributes`, `ActionProperty`) ' +
            'VALUES (''{2}'', ''{3}'', {4}, ''{0}'')'
        foreach ($row in @(
                @{ Property = 'JP_UPGRADABLE_FOUND'; Limit = 'VersionMax' },
                @{ Property = 'JP_DOWNGRADABLE_FOUND'; Limit = 'VersionMin' })) {
            $code = Read-Value ($readColumn -f $row.Property, 'UpgradeCode')
            $attributes = Read-Value ($readColumn -f $row.Property, 'Attributes')
            Invoke-Sql ($deleteRow -f $row.Property)
            Invoke-Sql ($insertRow -f $row.Property, $row.Limit, $code, $Version, $attributes)
        }
    }
    # 4: how many of the properties about the file may change. 9 is the code of the package.
    $summary = $database.GetType().InvokeMember('SummaryInformation', $get, $null, $database, @(4))
    $package = '{' + [guid]::NewGuid().ToString().ToUpperInvariant() + '}'
    [void] $summary.GetType().InvokeMember('Property', $set, $null, $summary, @(9, $package))
    [void] $summary.GetType().InvokeMember('Persist', $invoke, $null, $summary, $null)
    [void] $database.GetType().InvokeMember('Commit', $invoke, $null, $database, $null)
    foreach ($object in $summary, $database, $windowsInstaller) {
        [void] [Runtime.InteropServices.Marshal]::ReleaseComObject($object)
    }
    [GC]::Collect()
    [GC]::WaitForPendingFinalizers()
    return $copy
}

# The project and the note of the start are still there, read by the DocGen that is installed now.
function Assert-DataKept {
    param([Parameter(Mandatory)] [string] $When)
    $docgen = Find-DocGen
    $projects = Get-DocGenAnswer -DocGen $docgen -Arguments 'project', 'list'
    Assert-Equal 'horta' (@($projects.items | ForEach-Object { $_.name }) -join ',') "the projects $When"
    $notes = Get-DocGenAnswer -DocGen $docgen -Arguments 'memory', 'search', 'chuva'
    Assert-Equal 1 @($notes.hits).Count "how many notes are found $When"
}

try {
    Invoke-Part 'DocGen as the step before this test installed it' {
        $installed = @(Get-Installed)
        Assert-Equal 1 $installed.Count 'how many DocGen Windows has at the start'
        foreach ($hive in 'HKCU:', 'HKLM:') {
            $key = "$hive\Software\Microsoft\Windows\CurrentVersion\Uninstall\$($installed[0].Product)"
            if (Test-Path -LiteralPath $key) {
                Write-Host "        listed in $hive as $((Get-Item -LiteralPath $key).GetValue('InstallLocation'))"
            }
        }
        $docgen = Find-DocGen
        $project = [IO.Path]::Combine($work, 'horta')
        Copy-Item -LiteralPath (Join-Path $PSScriptRoot '..\sample-project') -Destination $project -Recurse
        [void] (Get-DocGenAnswer -DocGen $docgen -Arguments 'project', 'add', $project)
        $note = 'memory', 'add', '--category=PREFERENCE', '--title=Chuva', '--body=Sem rega.'
        [void] (Get-DocGenAnswer -DocGen $docgen -Arguments $note)
        Assert-DataKept 'at the start'
    }

    # instalacao.md, section 7: Windows refuses another build with the same version number.
    Invoke-Part 'Another build of the same version' {
        $before = @(Get-Installed)[0]
        $same = New-Build -Name 'same.msi'
        Assert-Installer $anotherVersionInstalled '/i' $same 'the answer to another build of the same version'
        Assert-Equal $before.Product @(Get-Installed)[0].Product 'the product after that'
    }

    # Section 7: opening the .msi of a newer version replaces the one before it.
    Invoke-Part 'A newer version' {
        $version = [version] @(Get-Installed)[0].Version
        $newerVersion = "$($version.Major).$($version.Minor).$($version.Build + 1)"
        $newer = New-Build -Name 'newer.msi' -Version $newerVersion
        Assert-Installer 0 '/i' $newer 'the answer to a newer version'
        $installed = @(Get-Installed)
        Assert-Equal 1 $installed.Count 'how many DocGen Windows has after the update'
        Assert-Equal $newerVersion $installed[0].Version 'the version after the update'
        Assert-DataKept 'after the update'
    }

    # Section 8: to uninstall leaves the data where it is.
    Invoke-Part 'The removal' {
        $folder = (Find-DocGen).Folder
        Assert-Installer 0 '/x' @(Get-Installed)[0].Product 'the answer to the removal'
        Assert-Equal 0 @(Get-Installed).Count 'how many DocGen Windows has after the removal'
        Assert-Equal $false (Test-Path -LiteralPath $folder) 'whether the program is still there'
        $database = [IO.Path]::Combine($data, 'database', 'docgen.mv.db')
        Assert-Equal $true (Test-Path -LiteralPath $database) 'whether the data is still there'
    }

    Invoke-Part 'Installed again' {
        Assert-Installer 0 '/i' $Installer 'the answer to installing again'
        Assert-DataKept 'after installing again'
        Assert-Installer 0 '/x' @(Get-Installed)[0].Product 'the answer to the last removal'
    }
} finally {
    Remove-Item -LiteralPath $data -Recurse -Force -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $work -Recurse -Force -ErrorAction SilentlyContinue
}
if ($script:failures) {
    Write-Host "$script:failures failed"
    exit 1
}
Write-Host 'The installer behaves as the guide says.'
exit 0
