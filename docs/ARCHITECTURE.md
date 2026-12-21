# Architecture

## Decision: ANCS for notifications

| | ANCS | Accessory Notifications |
| --- | --- | --- |
| Availability | every iPhone since iOS 7 | iOS 26.5, customers only in the EU with an EU Apple Account |
| Permission | "Share System Notifications", per accessory | the user enables forwarding for the accessory |
| On the iPhone | nothing runs | three app extensions and restricted entitlements |
| Transport | defined by Apple over Bluetooth LE | defined by the accessory maker, HPKE encryption |
| Content | text, category, one or two actions | richer content, icons, replies |
| Apple Watch | unaffected | loses notifications: one forwarding target at a time |
| Protocol on the watch | public and stable | entirely ours to build |

ANCS wins on reach, simplicity and background reliability. Accessory Notifications would add icons and
replies, and remains planned as a second source behind `NotificationInbox` ([ROADMAP.md](ROADMAP.md)).

AccessorySetupKit is not used: declaring it changes how CoreBluetooth behaves for the whole app, and brings
nothing to ANCS.

## Shape

```
iPhone                                            Watch
iOS ANCS server  ───────── notifications ───────▶ :ancs ─▶ NotificationInbox ─▶ Wear OS notifications
WearSync app     ◀═════ encrypted channel ══════▶ :protocol
  HealthWriter ─▶ Apple Health                      ▲
                                                    :health ◀─ Health Services, Health Connect
```

| Module | Contents | Runs without a device |
| --- | --- | --- |
| `wear-os/protocol` | messages, fragments, secure channel | yes |
| `wear-os/ancs` | ANCS client logic, inbox | yes |
| `wear-os/bluetooth` | GATT server and client, state machine | state machine only |
| `wear-os/health` | measurements, sleep, queue | reducers and conversions |
| `wear-os/app` | service, notifications, screens | no |
| `ios/WearSyncCore` | same protocol in Swift, state machine | yes, on Linux too |
| `ios/WearSync` | CoreBluetooth, Apple Health, screens | simulator |

## Health

Health Services gives heart rate, steps, distance and floors, and whether the wearer sleeps, if the watch
supports it. Health Connect, on the watch, may hold sleep stages, workouts, resting heart rate, blood oxygen
and active energy if another app writes them.

Values are selected or added up, never estimated: one real heart rate sample per minute, and steps summed over
five minutes. Total calories are not sent, because Apple Health only has a field for active ones. Data waits on
the watch until Apple Health confirms it.

## Deviations from the original brief

- No Room or SwiftData: notifications stay in memory for privacy, and the health queue is one SQLite table.
- No `WearSyncExtensions`: only Accessory Notifications needs extensions.
- `media` holds Apple Media Service only; Android's media session is in `app`.
- `ios/WearSyncCore` is separate so that the protocol is also tested on Linux, against the Kotlin one.
