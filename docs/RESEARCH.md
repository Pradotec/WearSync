# Research

Read in December 2026. Statements about hardware are those of each project's authors. No code was copied.

| Project | License | Commit | What it is |
| --- | --- | --- | --- |
| [WearBridge](https://github.com/k97/WearBridge) | MIT | `9bd413b` | ANCS on the watch, optional iPhone app |
| [wear-ios-bridge](https://github.com/hnkabraham/wear-ios-bridge) | MIT | `3c112aa` | encrypted app-to-app bridge |
| [watch-bridge](https://github.com/DamianDzi/watch-bridge) | MIT | `bb6f932` | WearBridge derivative with Apple Health |
| [wear-bridge](https://github.com/ThomasShelby4477/wear-bridge) | MIT | `1dcb9d9` | watch as peripheral, calls, media |
| [AncsBridgeWear](https://github.com/cloudsliberty/AncsBridgeWear) | **none** | `2f0f2f9` | minimal ANCS client |
| [galaxy-watch-ios](https://github.com/asp616848/galaxy-watch-ios) | MIT | `378ed0c` | calls, music and Apple Health on a Galaxy Watch6 |
| [watchbridge](https://github.com/rajtiwariee/watchbridge) | MIT | `eb48923` | ANCS without an iPhone app |
| [Watchbridge (Suireos)](https://github.com/Suireos/Watchbridge) | Apache-2.0 | December 2026 | ANCS and AMS on OnePlus and Oppo watches |
| [galaxios](https://github.com/sherifrahim/galaxios) | MIT | December 2026 | the most complete one, on Galaxy Watches |
| [WristLink](https://github.com/slymn08183/WristLink) | MIT | December 2026 | calls, music and health on a Galaxy Watch4 |
| [galaxy-bridge](https://github.com/codemastervy/galaxy-bridge) | MIT | December 2026 | includes a study of first setup from an iPhone |
| [SyncWear](https://github.com/neeldedkawala/SyncWear) | **none** | `500f3b4` | presentation page only, no source code |
| [wearos-ios-ble-sensor-bridge](https://github.com/DrFrankSChen/wearos-ios-ble-sensor-bridge) | **none** | `f4a386b` | sensor streaming |

Without a license, all rights are reserved: AncsBridgeWear and the sensor bridge were only read.

## Lessons

**WearBridge** connects from the watch. It shows that Data Source must be subscribed before Notification Source,
and that iOS ignores subscriptions made before bonding. Its app channel is not encrypted beyond Bluetooth.

**wear-ios-bridge** chose sound primitives: P-256, HKDF-SHA256, AES-256-GCM. WearSync keeps them and changes
the protocol around them, because there the salt is fixed, the session key is long-lived, replays are not
detected and the peer is never confirmed by the user. Its documentation says physical pairing was never done.

**watch-bridge** is the only one with proven health transfer, on a OnePlus Watch 3: heart rate, steps, and more
than 22,000 records caught up after an absence. It also documents the absence of sleep and workout sources on that
watch, and sensors reporting every few seconds, hence WearSync's thinning and summing.

**wear-bridge** has the topology WearSync adopted: the watch advertises, the iPhone connects, and the watch reads
ANCS on the same link. This gives iOS control of reconnection, which it does well. Its authors measured
71 to 194 ms for a notification on a Galaxy Watch4 Classic. It answers and declines calls with ANCS actions. Its
pairing code has no commitment, so an attacker can search for a match.

**AncsBridgeWear** is the smallest working lifecycle: foreground service, scan, subscribe.

**wearos-ios-ble-sensor-bridge** streams for a visible app. Its JSON packets, discovery by name and lack of
security do not suit a permanent link.

**galaxy-watch-ios** reports answering cellular calls with the sound on the watch, through its hands-free profile,
and music through Apple's AMS. Internet calls such as WhatsApp cannot move their sound to the watch. It could not
use Health Connect on the watch and estimates sleep from movement and heart rate. HealthKit worked for its author
with a free Apple account signed by Xcode.

**watchbridge** pairs from the iPhone's Bluetooth settings, without an iPhone app. WearBridge offers it too and
reports that iOS 26 no longer lists the watch there, but that any Bluetooth app can make the first connection.

**Watchbridge (Suireos)** is the only one written for OnePlus and Oppo. Its warning about lost bonds is handled, as
described in [BLUETOOTH.md](BLUETOOTH.md#bond-lost-on-oneplus-and-oppo).

**WristLink** answers through `TelecomManager` when the watch's phone system rings, as WearSync now does.

**galaxios** installs its iPhone app from Windows with a free Apple account, Apple Health included.

**galaxy-bridge** found in the firmware of a Galaxy Watch a way to be set up by an iPhone. Its documentation says no
reset watch has completed it, and nothing says that OnePlus's firmware has it.

[ECG-Directo](https://github.com/merastarchaser/ECG-Directo) and [Termica](https://github.com/merastarchaser/Termica)
read sensors of a OnePlus Watch 4 (OPWWE261, Android 16) from an ordinary app with the standard health permissions.

## Platform findings

- **ANCS** gives title, subtitle, message, date, application, category and up to two actions. No icon, image,
  time zone or reply.
- **Accessory Notifications** needs iOS 26.5, three extensions and entitlements. Development works anywhere;
  customer installations are limited to the EU. See [Apple's documentation](https://developer.apple.com/documentation/accessorynotifications).
- **HealthKit** lets an app write, and read back what it wrote, without read access to anything else.
- **Wear OS 6** replaces `BODY_SENSORS` with `android.permission.health.*`, with separate background access. See
  [Health Services permissions](https://developer.android.com/health-and-fitness/health-services/permissions).
- **OHealth** offers no way around: OnePlus does not support iOS for this watch.
