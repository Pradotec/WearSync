# Prépare une montre Wear OS depuis un PC Windows, sans téléphone Android : saute l'assistant de
# configuration si nécessaire, puis installe WearSync. À n'utiliser que sur votre propre montre.
param(
    [string]$Adb,
    [string]$Apk,
    [string]$PairAddress,
    [string]$PairCode,
    [string]$Address,
    [switch]$Yes,
    [int]$RebootSeconds = 60
)

$Package = 'com.pradotec.wearsync'
$Wizards = 'com.google.android.wearable.setupwizard', 'com.google.android.setupwizard'

function Stop-Setup([string]$Message) {
    Write-Host ''
    Write-Host $Message -ForegroundColor Red
    exit 1
}

function Ask([string]$Question, [string]$Given) {
    if ($Given) { return $Given }
    (Read-Host $Question).Trim()
}

function Confirm-Step([string]$Question) {
    $Yes -or (Read-Host "$Question (oui/non)").Trim() -match '^o'
}

# Runs adb and returns its output as one string. adb writes ordinary messages to the error stream.
function Invoke-Adb {
    $output = & $script:Adb @args 2>&1 | ForEach-Object { "$_" }
    ($output -join "`n").Trim()
}

function Invoke-Watch { Invoke-Adb -s $script:Target shell @args }

function Connect-Watch([string]$Given) {
    $script:Target = Ask 'Adresse affichée en haut de « Débogage sans fil » (exemple 192.168.1.20:37045)' $Given
    if ($script:Target -notmatch '^[\w.\-]+:\d+$') { Stop-Setup 'Adresse invalide : il faut une adresse, deux-points et un port.' }
    $result = Invoke-Adb connect $script:Target
    if ((Invoke-Adb -s $script:Target get-state) -ne 'device') { Stop-Setup "Connexion impossible : $result" }
}

if (-not $Adb) {
    $found = Get-Command adb -ErrorAction SilentlyContinue
    $Adb = if ($found) { $found.Source } else { Join-Path $PSScriptRoot 'platform-tools\adb.exe' }
    if (-not (Test-Path $Adb)) {
        Write-Host 'Téléchargement de l''outil officiel de Google (platform-tools)...'
        $zip = Join-Path $PSScriptRoot 'platform-tools.zip'
        [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
        try {
            Invoke-WebRequest 'https://dl.google.com/android/repository/platform-tools-latest-windows.zip' -OutFile $zip -UseBasicParsing -ErrorAction Stop
            Expand-Archive $zip $PSScriptRoot -Force -ErrorAction Stop
            Remove-Item $zip
        } catch {
            Stop-Setup "Téléchargement impossible : $_"
        }
    }
}
if (-not $Apk) { $Apk = Get-ChildItem $PSScriptRoot -Filter 'WearSync-WearOS-*.apk' | Select-Object -First 1 -ExpandProperty FullName }
if (-not $Apk -or -not (Test-Path $Apk)) { Stop-Setup 'Fichier WearSync-WearOS-....apk introuvable à côté de ce programme.' }

Write-Host 'Sur la montre : Réglages > Options pour les développeurs > Débogage sans fil > Associer un nouvel appareil.'
$PairAddress = Ask 'Adresse affichée avec le code (vide si ce PC est déjà associé)' $PairAddress
if ($PairAddress) {
    $PairCode = Ask 'Code à six chiffres' $PairCode
    $result = Invoke-Adb pair $PairAddress $PairCode
    if ($result -notmatch 'Successfully paired') { Stop-Setup "Association refusée : $result" }
}
Connect-Watch $Address

if ((Invoke-Watch pm list features) -notmatch 'android\.hardware\.type\.watch') { Stop-Setup 'Cet appareil n''est pas une montre : rien n''a été modifié.' }
Write-Host "Montre : $(Invoke-Watch getprop ro.product.model), Android $(Invoke-Watch getprop ro.build.version.release)"

function Test-Configured {
    (Invoke-Watch settings get global device_provisioned) -eq '1' -and (Invoke-Watch settings get secure user_setup_complete) -eq '1'
}

if (Test-Configured) {
    Write-Host 'La montre est déjà configurée.'
} else {
    Write-Host 'La montre attend sa première configuration. Ce programme peut la marquer comme configurée, sans téléphone.'
    Write-Host 'Méthode non officielle, non vérifiée sur OnePlus. Une réinitialisation d''usine l''annule.'
    if (-not (Confirm-Step 'Continuer ?')) { Stop-Setup 'Arrêté : rien n''a été modifié.' }
    foreach ($wizard in $Wizards) {
        if ((Invoke-Watch pm list packages $wizard) -match "package:$([regex]::Escape($wizard))(\s|$)") {
            Write-Host (Invoke-Watch pm disable-user --user 0 $wizard)
        }
    }
    $null = Invoke-Watch settings put global device_provisioned 1
    $null = Invoke-Watch settings put secure user_setup_complete 1
    if (-not (Test-Configured)) {
        # Leave the watch as it was rather than without any assistant.
        foreach ($wizard in $Wizards) { $null = Invoke-Watch pm enable $wizard }
        Stop-Setup 'La montre refuse ce réglage. L''assistant a été rétabli : il faut un téléphone Android pour la première configuration.'
    }
    $null = Invoke-Adb -s $Target reboot
    Write-Host "La montre redémarre. Attente de $RebootSeconds secondes..."
    Start-Sleep -Seconds $RebootSeconds
    Write-Host 'Rouvrez « Débogage sans fil » sur la montre : le port a changé.'
    Connect-Watch $Address
}

Write-Host 'Installation de WearSync...'
$result = Invoke-Adb -s $Target install -r $Apk
if ($result -notmatch 'Success') { Stop-Setup "Installation refusée : $result" }
# Without this, the system may stop the Bluetooth link at night.
$null = Invoke-Watch cmd deviceidle whitelist "+$Package"
$null = Invoke-Watch am start -n "$Package/.ui.MainActivity"

Write-Host ''
Write-Host 'WearSync est installé et ouvert sur la montre. Acceptez les autorisations, puis touchez « Pair iPhone ».' -ForegroundColor Green
Write-Host 'Ensuite, désactivez le débogage sans fil sur la montre.'
exit 0
