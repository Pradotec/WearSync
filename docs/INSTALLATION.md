# Installation

You need an iPhone with iOS 18 or later, the watch already set up with its Android phone, a computer with
[ADB](https://developer.android.com/tools/adb), and either a Mac with Xcode 26 or an Apple developer certificate.

## Watch

1. Download `wear-os-apk` from the latest successful *Wear OS* run in the repository's Actions tab.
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
   adb install -r WearSync-WearOS-0.1.0.apk
   ```

4. Open WearSync on the watch and allow what it asks for.
5. Open Health in WearSync, tap "Allow health access", then "Allow all the time".

Turn wireless debugging off again afterwards.

## iPhone

With a Mac: open `ios/WearSync.xcodeproj`, select your team in Signing & Capabilities, change the bundle
identifier if Xcode asks for a unique one, connect the iPhone and press Run. Builds signed with a free Apple
account expire after 7 days.

Without a Mac: CI builds an **unsigned** IPA. iOS does not install it as is; it must first be signed with a
certificate that allows HealthKit.

## Pairing

1. On the watch: WearSync > Pair iPhone.
2. On the iPhone: Devices > Search for watches > choose the watch.
3. Accept the Bluetooth pairing on both, and allow the iPhone to share notifications.
4. Compare the six digits. Accept on both only if they are the same.
5. On the iPhone: Health > Connect to Apple Health > turn on all categories.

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
`APPLE_PROVISIONING_PROFILE_BASE64`.
