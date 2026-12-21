# Runs the installer against a fake adb that keeps the watch's state in a folder.
$ErrorActionPreference = 'Stop'
$here = $PSScriptRoot
$work = Join-Path ([IO.Path]::GetTempPath()) ([Guid]::NewGuid())
$null = New-Item -ItemType Directory $work
Set-Content "$work/app.apk" 'apk'

Set-Content "$work/adb.ps1" @'
$line = $args -join ' '
Add-Content "$PSScriptRoot/calls.txt" $line
$state = "$PSScriptRoot/provisioned"
switch -Regex ($line) {
    '^pair '                 { 'Successfully paired to watch'; break }
    'get-state'              { 'device'; break }
    'list features'          { if (Test-Path "$PSScriptRoot/phone") { 'feature:android.hardware.nfc' } else { 'feature:android.hardware.type.watch' }; break }
    'list packages (\S+)'    { "package:$($Matches[1])"; break }
    'settings get'           { if (Test-Path $state) { '1' } else { '0' }; break }
    'settings put'           { if (-not (Test-Path "$PSScriptRoot/locked")) { Set-Content $state 1 }; break }
    ' install '              { 'Performing Streamed Install'; 'Success'; break }
}
'@

function Test-Case([string]$Name, [string[]]$Flags, [int]$Exit, [string[]]$Expected, [string[]]$Forbidden) {
    Remove-Item "$work/calls.txt", "$work/provisioned", "$work/phone", "$work/locked" -ErrorAction SilentlyContinue
    foreach ($flag in $Flags) { Set-Content "$work/$flag" 1 }
    $shell = (Get-Process -Id $PID).Path
    $output = & $shell -NoProfile -ExecutionPolicy Bypass -File "$here/installer-montre.ps1" -Adb "$work/adb.ps1" -Apk "$work/app.apk" `
        -PairAddress '10.0.0.2:4000' -PairCode '123456' -Address '10.0.0.2:5000' -Yes -RebootSeconds 0
    $code = $LASTEXITCODE
    $calls = Get-Content "$work/calls.txt" -Raw
    if ($code -ne $Exit) { throw "$Name : exit $code`n$output`n$calls" }
    foreach ($text in $Expected) { if (-not $calls.Contains($text)) { throw "$Name : missing '$text'`n$calls" } }
    foreach ($text in $Forbidden) { if ($calls.Contains($text)) { throw "$Name : unexpected '$text'`n$calls" } }
    Write-Host "ok  $Name"
}

$disable = 'pm disable-user --user 0 com.google.android.wearable.setupwizard'
Test-Case 'a configured watch only gets the app' @('provisioned') 0 @('install -r', 'deviceidle whitelist +com.pradotec.wearsync') @('disable-user', 'settings put', 'reboot')
Test-Case 'a new watch skips the assistant first' @() 0 @($disable, 'settings put secure user_setup_complete 1', 'reboot', 'install -r') @('pm enable')
Test-Case 'a watch that refuses is put back' @('locked') 1 @($disable, 'pm enable com.google.android.wearable.setupwizard') @('reboot', 'install -r')
Test-Case 'a phone is never touched' @('phone') 1 @('list features') @('disable-user', 'settings put', 'install -r')
Remove-Item -Recurse $work
exit 0
