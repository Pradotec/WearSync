# Installation

Unless you follow the iPhone-only path below, you need an iPhone with iOS 18 or later, the watch, a computer with
[ADB](https://developer.android.com/tools/adb), and either a Mac with Xcode 26 or an Apple developer certificate.

## Everything from the iPhone (iOS 27)

No computer is needed with iOS 27, but two third-party tools are. **Not tried yet with WearSync or a OnePlus watch.**

1. Install and open [siboot](https://github.com/FrizzleM/siboot#how-to-use-it), following its instructions. It signs
   apps on the iPhone with a free Apple account. It asks for that account: use a secondary one, and only the official
   address, since its author warns about copies that could steal it.
2. In Safari, download the `.ipa` and the `.apk` from the latest [release](https://github.com/Pradotec/WearSync/releases).
   If there is none, sign in to GitHub and take `ios-ipa` from the latest successful *iOS* run and `wear-os-apk` from
   the latest successful *Wear OS* run, then tap both in Files to extract them.
3. In siboot, install WearSync's `.ipa` from Files, then trust the account in Settings > General > VPN & Device
   Management.
4. In the same way, install the `ADBClient.ipa` of [ADB Client](https://github.com/lionlggnd/ADBClient-iOS), an
   open-source app that does on the iPhone what the computer does below.
5. Put the watch on the same Wi-Fi and turn on wireless debugging, as described under "Watch". In ADB Client, pair with
   the watch's code, connect, and install the WearSync `.apk`.

Its terminal also accepts the `adb` commands of the next section, for a watch that was never set up and lets you open
Settings. ADB Client can be removed once the watch app is installed.

With a free account, apps stop opening after 7 days unless renewed from siboot. Notifications and calls go on without
the iPhone app. Whether Apple Health is allowed this way is not verified. Before iOS 27, siboot needs a pairing file
made once on a computer.

## With a `.p12` certificate and its `.mobileprovision`

Sign on the iPhone itself, so that the certificate is not sent anywhere. The profile must include this iPhone, unless
it is an enterprise one.

1. Open [Feather](https://github.com/claration/Feather/releases), an open-source signing app. If the iPhone has no
   signing app yet, Feather must first be installed by other means, such as siboot above. Websites that sign it for you
   receive the certificate and its password.
2. In Feather's settings, add the `.p12`, the `.mobileprovision` and the password.
3. Open the certificate's details, then View Entitlements. Apple Health needs `com.apple.developer.healthkit` there.
   Without it, everything but Health should work.
4. Import WearSync's `.ipa`, sign and install it. If iOS refuses it, set the app's identifier to the one in the
   profile's `application-identifier`, without the team prefix, and sign again.
5. Do the same with ADB Client to install the watch app, as in steps 4 and 5 above.

The apps stop opening when the certificate expires or Apple revokes it. Not tried yet with WearSync.

## A new watch, without an Android phone

OnePlus only supports first setup from an Android phone. [OpenWatch](https://github.com/Hale-MTU/OpenWatch/blob/main/docs/how-to/wear-os-sideload.md)
describes an unofficial way around it with only a computer: mark the watch as set up over ADB. It requires that
the welcome screen lets you open Settings, which is **not known for the OnePlus Watch 4**.

1. On the welcome screen, swipe down from the top and look for a gear, or for a "?" or "i" icon.
2. If Settings opens, join Wi-Fi, then turn on developer options and wireless debugging as described below.
3. On Windows, download `installation-montre-windows` from the latest successful *Wear OS* run, extract it and
   double-click `installer-montre.cmd`. It is in French. It changes nothing before asking, restores the assistant
   if the watch refuses, then installs WearSync. On other systems, follow OpenWatch's commands.

If Settings cannot be opened, there is no known way without an Android phone, borrowed for the first setup only.

A watch set up this way has no Google account and no OHealth link: Play Store, system updates and OnePlus's own sleep
tracking may not work. Whether Health Services still measures must be checked. A factory reset undoes everything.
Only do this on your own watch.

## Watch

1. Download the `.apk` from the latest [release](https://github.com/Pradotec/WearSync/releases), or `wear-os-apk` from the
   latest successful *Wear OS* run.
2. On the watch, open Settings > About, tap the build number seven times, then turn on ADB debugging and
   wireless debugging in Developer options. Menu names may differ on OxygenOS Watch.
3. Choose "Pair new device" on the watch, then use the addresses and code it shows:

   ```bash
   adb pair WATCH_ADDRESS:PAIRING_PORT
   ```

   ```bash
   adb connect WATCH_ADDRESS:PORT
   ```

   ```bash
   adb install -r WearSync-WearOS-0.28.1.apk
   ```

4. Open WearSync on the watch and allow what it asks for.
5. Open Health in WearSync, tap "Allow health access", then "Allow all the time".

Turn wireless debugging off again afterwards.

## iPhone

With a Mac: open `ios/WearSync.xcodeproj`, select your team in Signing & Capabilities, change the bundle
identifier if Xcode asks for a unique one, connect the iPhone and press Run. Builds signed with a free Apple
account expire after 7 days.

Without a Mac, from Windows with a free Apple account. [Galaxios](https://github.com/sherifrahim/galaxios/blob/main/SETUP.md),
a similar app, reports that Apple Health works this way. WearSync has not tried it yet.

1. Install iTunes, then [Impactor](https://github.com/claration/impactor/releases), an open-source signing tool. It
   asks for an Apple account: prefer a secondary one.
2. Download `ios-ipa` from the latest successful *iOS* run and extract it.
3. Connect the iPhone, unlock it and tap Trust. In Impactor, open the `.ipa`, tick Auto Refresh and install.
4. On the iPhone, turn on Settings > Privacy & Security > Developer Mode, then allow the account in Settings >
   General > VPN & Device Management.

Such an app stops opening after 7 days. Auto Refresh renews it when the iPhone is connected to the PC with Impactor
running.

## Pairing without the iPhone app

Enough for notifications and calls, and nothing to install or sign on the iPhone beyond, perhaps, a free Bluetooth
app from the App Store. Health, settings, find my device and end-to-end verification need the WearSync iPhone app.

1. If the watch is already in the iPhone's Bluetooth settings, forget it there.
2. On the watch: WearSync > Pair iPhone > No iPhone app.
3. On the iPhone: Settings > Bluetooth > tap the watch. If it is not listed, which
   [WearBridge](https://github.com/k97/WearBridge) reports on iOS 26, install nRF Connect, scan, and connect to the
   watch once. It can be removed afterwards.
4. Accept the pairing on both within 30 seconds (the watch shows its own dialog), and allow the iPhone to share notifications.

WearBridge's authors tested this method on a OnePlus Watch 2; WearSync has not tried it on any device yet.

## Pairing with the iPhone app

1. On the watch: WearSync > Pair iPhone.
2. On the iPhone: Dashboard > Pair your watch > Search for watches > choose the watch.
3. Accept the Bluetooth pairing on both within 30 seconds (the watch shows its own dialog), and allow the iPhone to share notifications.
4. Compare the six digits. Accept on both only if they are the same.
5. On the iPhone: Health > Connect to Apple Health > turn on all categories.

## To call and hear phone calls on the watch

1. On the watch: WearSync > Calls > Allow.
2. On the iPhone: Settings > Bluetooth. If the watch says "Not Connected", tap it, with the Bluetooth settings open
   on the watch.
3. The Calls screen then offers recent calls, contacts, a keypad and your favourites. For contacts and recent calls, turn
   on "Sync Contacts" for the watch in the iPhone's Bluetooth settings, if it is listed.
4. Whether iOS uses a OnePlus Watch 4 for calls is unknown until someone tries.

## Optional: calls over other apps on the watch

Wear OS shows a call over the watch face only. While another app is open, the watch vibrates and shows a small
WearSync icon at the bottom for a few seconds: tap it to see the call.
Android has a permission that lets WearSync open its call screen anyway, "display over other apps", but Wear OS offers no
page to turn it on. As the owner of the watch you can give it with ADB, or in the terminal of ADB Client on the iPhone:

```bash
adb shell appops set com.pradotec.wearsync SYSTEM_ALERT_WINDOW allow
```

To take it back:

```bash
adb shell appops set com.pradotec.wearsync SYSTEM_ALERT_WINDOW default
```

WearSync uses it only for its call screen. Uninstalling the app removes it. It works on the emulated watch; OnePlus may
have changed this.

## To reply to messages from the watch

1. On the iPhone: Settings > Bluetooth > ⓘ next to the watch. Turn on "Show Notifications" and "Sync Contacts" if they
   are listed. If they are not and replies are refused, forget the watch there, then pair again.
2. Open a message from the Messages app on the watch and tap Reply: voice, keyboard or a short answer.

This works for Messages only, with one person at a time, who must be in the contacts or appear as a number.

## Workouts and activity

- Watch: WearSync > Workout > choose one. Allow physical activity, heart rate and, outdoors, the precise location. Pause
  first to end it. Workouts of less than a minute are not kept.
- iPhone: allow everything WearSync asks for in Apple Health, weight included, and enter your weight there: without it,
  workouts have no calories, since the watch only gives a total that includes the body at rest.
- Watch: WearSync > Activity shows the rings, and Goals changes them.

For heart zones during workouts, open *Activity > Goals* on the watch and set your maximum heart rate. 220 minus your age
is a common estimate, not a medical value.

## Calendar, watch face and left-behind alert

- iPhone: WearSync > Features > Calendar and lists > Show on watch, then allow full access to both.
- Watch: hold the watch face > customise > choose a slot > WearSync > iPhone battery or Next event, if the face has
  free slots. For the tile, swipe left from the watch face as far as "add", then WearSync.
- Watch: WearSync > Settings > iPhone left behind.

## Cards, tickets and payments

- Loyalty cards and tickets: WearSync on the iPhone > Features > Cards and tickets. Scan a card, choose the screenshot of
  a ticket, or type its number. The watch shows the code full screen, also without the iPhone.
- Payments belong to the watch's own Google Wallet, which WearSync only opens. According to
  [Google](https://support.google.com/wallet/answer/12059876), adding a card takes a step on the phone, and Google Wallet
  exists on Android phones only. Afterwards the watch pays without a phone. Removing the watch's screen lock deletes the
  card, and so would resetting the watch. Whether the card survives the change from the Android phone to the iPhone is not
  known.

## To receive every notification

- iPhone: Settings > Bluetooth > ⓘ next to the watch > Share System Notifications on.
- iPhone: Settings > Notifications: each app must be allowed to notify. An app turned off there sends nothing.
- iPhone: Settings > Notifications > Show Previews: "Never" may also hide the text on the watch.
- iPhone: a Focus silences the apps it filters.
- WearSync: leave every app on in Notifications, which is the default.
- Watch: turn off Do Not Disturb and the bedtime mode if you want vibrations, and exempt WearSync from battery
  optimisation if the system offers it.

## CI signing secrets

All optional. Android: `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`,
`ANDROID_KEY_PASSWORD`. Apple: `APPLE_CERTIFICATE_BASE64`, `APPLE_CERTIFICATE_PASSWORD`,
`APPLE_PROVISIONING_PROFILE_BASE64`, used only while the repository is private: anyone can download the files of a
public one, and a signed app names the account and its devices.
