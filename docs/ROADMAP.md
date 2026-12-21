# Roadmap

## Written, waiting for hardware

Notifications, call display and actions, call sound, music, health to Apple Health, battery, find my device, pairing, reconnection.
Nothing counts as working before its test in [TESTING.md](TESTING.md) passes.

1. T-01 on a OnePlus Watch 4: the first milestone.
2. T-02 to T-09: reliability of notifications.
3. T-11 to T-15: health, and above all what the watch offers for sleep.

## Next

- **Replies to Messages**: [galaxios](https://github.com/sherifrahim/galaxios) sends them as a car would, through
  the Bluetooth message profile, to one person at a time. Not for WhatsApp or other apps.
- **Accessory Notifications**: icons and replies, for iOS 26.5 in the EU, if Apple grants the entitlements.
- **Contacts**: only if a need remains, since iOS already sends the caller's name.
- **Workout details**: distance and energy inside the workout.
- **Health from iPhone to watch**: showing the iPhone's steps on the watch.
- French interface.

## Not possible with public APIs

| Request | Reason | Closest alternative |
| --- | --- | --- |
| Notifications of apps silenced in iOS | iOS does not publish them | Enable them on the iPhone |
| Sound of WhatsApp, Snapchat and other Internet calls on the watch | iOS does not leave them on a hands-free device | Answer or decline when iOS offers it; the sound stays on the iPhone |
| App icons over ANCS | not in the service | coloured initial, or Accessory Notifications |
| List of installed iPhone apps | no API | learned from notifications |
| Ringing an iPhone after a force-quit | iOS does not relaunch the app | Apple's Find My |
| Sleep stages no app publishes on the watch | no API | asleep/awake state, if offered |
| Officially setting up a OnePlus Watch 4 without Android | OnePlus's decision | unofficial setup from a computer, if the watch allows it |
