# Hardware compatibility: OnePlus Watch 4

**No WearSync build has run on a OnePlus Watch 4, or on any other watch.** Nothing below is a test result. On a physical
iPhone, a user reports that the app, signed with their own certificate, installs, opens and shows iOS's request for Apple
Health. Saving data there, and Bluetooth, are not confirmed.

## Confirmed on hardware

Nothing yet.

## From documentation

| Item | Value | Source |
| --- | --- | --- |
| Model | OPWWE261 | [retailer listing](https://swiftronicsinc.com/products/oneplus-watch-4-opwwe261-bluetooth-wifi) |
| System | Wear OS 6, OxygenOS Watch 8 | [OnePlus](https://www.oneplus.com/global/oneplus-watch-4), [GSMspecs](https://www.gsmspecs.com/oneplus/oneplus_watch_4-26480) |
| Bluetooth | 5.2, Low Energy | GSMspecs |
| Processors | Snapdragon W5 Gen 1 and BES2800 | GSMspecs |
| Sensors | heart rate, SpO2, skin temperature, accelerometer, gyroscope, barometer, compass, GPS | GSMspecs |
| Telephony | no cellular version found | OnePlus |
| Phones | Android 9 or later with OHealth; **iOS is not supported by OnePlus** | OnePlus |

Consequence: the supported first setup needs an Android phone. [INSTALLATION.md](INSTALLATION.md) describes an
unofficial alternative with only a computer, never tried on this watch.

Android API 36 is an assumption drawn from "Wear OS 6". No update to Wear OS 7 was found for this watch. The same
automated scenarios also run on Google's emulator of Wear OS 7.1, where only calls with their sound on the watch, and calls
placed from it, are lost.

Reported by the owner of a watch on 1 January 2027, without a picture, the model or the version: notifications show the small
icon of the notification, white on its colour, where the emulators show the large one. Since 0.27.1 that small icon is
the app's own logo, which the owner then saw, cut by the circle. 0.27.2 makes it smaller.

## To verify on the watch

| Question | Why it matters | Where to look |
| --- | --- | --- |
| Can apps advertise over LE? | **WearSync cannot work without it** | Diagnostics, "Can advertise" |
| Do Settings open from the welcome screen? | first setup without Android | the watch, before setup |
| Does iOS use the watch as a hands-free device? The watch does this with Android phones | call sound | Calls screen |
| Does the watch lose its bond? Reported on OnePlus and Oppo by Watchbridge | reconnection | `BOND_LOST` in Diagnostics |
| GATT server and client on one link | the whole architecture | state `READY` |
| Does iOS bond and offer ANCS? | notifications | state `READY` rather than `LIMITED` |
| Does the service survive the night? | reliability | T-08 in [TESTING.md](TESTING.md) |
| Does Health Services report "asleep"? | sleep without stages | Health screen |
| Does OHealth write sleep to the watch's Health Connect? | sleep stages | Health screen |
| Passive heart rate frequency | usefulness, battery | Apple Health |

## Sleep: the main unknown

On the previous model, the authors of [watch-bridge](https://github.com/DamianDzi/watch-bridge) found that no
app writes sleep or workouts to the watch's own Health Connect. If the Watch 4 is the same, stages cannot be
read by any public API, and WearSync falls back to the system's asleep/awake state, if the watch provides it.
If it provides neither, no sleep can be transferred, and both apps say so.

## Results on similar watches, by other projects

They make the design plausible. They do not prove anything about the Watch 4 or about WearSync.

| Watch | Project | Reported |
| --- | --- | --- |
| OnePlus Watch 2 | WearBridge | ANCS works |
| OnePlus Watch 3 | watch-bridge | ANCS, heart rate, steps work; no Telecom feature |
| Galaxy Watch4 Classic | wear-bridge | same topology as WearSync, call answer and decline |

## Producing a report

On the watch, WearSync > Settings > "Does this watch suit me?" checks Bluetooth, notifications, calls, sleep, heart rate,
steps, GPS, payments, the Play Store and background work. The iPhone app shows and shares the same report, under Dashboard > your watch.
It holds no name, number or address. [PREMIER-JOUR.md](PREMIER-JOUR.md) (in French) is a plan for the first day.

`scripts/collect-watch-info.sh` reads the system properties, features and sensors over ADB, and removes serial
numbers and addresses. Its reports are ignored by Git.
