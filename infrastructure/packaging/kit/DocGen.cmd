@echo off
rem Opens the menu of the kit. The scripts are not signed, and Windows blocks scripts by default:
rem the policy below holds only for this run and changes no setting. The full path to PowerShell
rem keeps a program of the same name in the current folder out. PowerShell 7 hands down the folders
rem of its own modules, which this one cannot load: without the variable it uses its own.
setlocal
set "PSModulePath="
"%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe" -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0windows\Start-DocGen.ps1" %*
if errorlevel 1 pause
