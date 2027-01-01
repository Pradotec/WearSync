# Roadmap

## Written, waiting for hardware

Workouts, activity rings, the Apple Health summary, health reminders, the camera remote, custom short answers, new messages, adding reminders, the weather, cards and tickets, battery warnings, muting an app, heart rate on demand, calendar and reminders, the tile, watch face data, the left-behind alert, notifications, call display and actions, call sound, calls placed from the watch, music, replies to Messages, health to Apple Health, battery, find my device, pairing, reconnection.
Nothing counts as working before its test in [TESTING.md](TESTING.md) passes.

1. T-01 on a OnePlus Watch 4: the first milestone.
2. T-02 to T-09: reliability of notifications.
3. T-11 to T-15: health, and above all what the watch offers for sleep.

## Next

The aim is to replace an Apple Watch as far as iOS and Wear OS allow. 

- **A widget and a Live Activity** on the iPhone: they need a second signed bundle, which makes signing by hand harder.
- **Accessory Notifications**: icons, and replies in other apps, for iOS 26.5 in the EU, if Apple grants the entitlements.

## Not possible with public APIs

| Request | Reason | Closest alternative |
| --- | --- | --- |
| Notifications of apps silenced in iOS | iOS does not publish them | Enable them on the iPhone |
| Sound of WhatsApp, Snapchat and other Internet calls on the watch | iOS does not leave them on a hands-free device | Answer or decline when iOS offers it; the sound stays on the iPhone |
| Replies in WhatsApp, Snapchat and other apps, or in groups | iOS lets an accessory send only through Messages, to one address | Accessory Notifications, or the iPhone |
| Pressing keys during a call, for voice menus | Android reserves it for the watch's own phone app | that app's call screen, if the watch shows it, or the iPhone |
| Showing a call over another app of the watch, without ADB | Wear OS shows calls over the watch face only, and has no page for the permission that would allow it | one ADB command, see [INSTALLATION.md](INSTALLATION.md) |
| Paying with the watch | only the watch's own wallet app can hold a card | Google Wallet: adding a card takes [a step on an Android phone](https://support.google.com/wallet/answer/12059876), then the watch pays alone. Loyalty cards and tickets: WearSync shows their codes |
| Answering Outlook.com and Microsoft 365 mail from the watch | Microsoft allows it only to apps it has registered, not with a password | Other accounts: WearSync's own mail screen. The actions iOS offers in notifications |
| Emergency calls from WearSync | Android reserves them for the system | the iPhone, or the watch's own phone app |
| Siri, unlocking the iPhone or a Mac, Apple Pay | reserved for the Apple Watch | the watch's own assistant and wallet, if they work without Android |
| Message history, groups and photos | iOS gives an accessory no access | the text of notifications |
| Do Not Disturb of the watch in step with the iPhone | no API for either | a Focus can make WearSync quiet: iOS Settings > Focus > Add Filter |
| Fall detection, automatic emergency calls, certified ECG | safety features that need certification: WearSync will not imitate them | keep a device made for it |
| Swimming | the water mode has no public API | the watch's own app |
| Filling Apple's Exercise and Stand rings | reserved for the Apple Watch, as far as is known | WearSync's own rings; workouts and their active energy go to Apple Health |
| App icons over ANCS | not in the service | coloured initial, or the icon of the App Store if the user turns that on. The small WearSync mark next to it is put there by Wear OS |
| List of installed iPhone apps | no API | learned from notifications |
| Ringing an iPhone after a force-quit | iOS does not relaunch the app | Apple's Find My |
| Sleep stages no app publishes on the watch | no API | asleep/awake state, if offered |
| Officially setting up a OnePlus Watch 4 without Android | OnePlus's decision | unofficial setup from a computer, if the watch allows it |
