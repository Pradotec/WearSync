# WearSync

**Connect. Sync. Wear.** An open-source link between an iPhone and a Wear OS watch, made for the OnePlus Watch 4.

> [!WARNING]
> Version 0.28.0 passes its automated tests but **has not yet run on a real watch**. On a real iPhone, a user reports that
> it installs, opens and is offered access to Apple Health; nothing else is confirmed there. See the
> [test plan](docs/TESTING.md) and [what is known about the watch](docs/HARDWARE_COMPATIBILITY.md).

No account, no analytics. The watch app has no Internet permission. The iPhone app uses the network only for the weather, app icons, your own Home Assistant, the
assistants and your mail servers, and only for those you turn on.

## Features

| | State | Notes |
| --- | --- | --- |
| Notifications of every app allowed in iOS | written | read directly from iOS, even with the iPhone app closed |
| Clearing, actions, filters, vibration, history | written | iOS decides which actions exist |
| Calls: phone, FaceTime, WhatsApp, Snapchat and others | written | rings with continuous vibration; answer and decline when iOS offers them |
| Apple Health summary on the watch: steps, heart rate, last night, energy | written | turned on in the iPhone app; nothing new while the iPhone is locked |
| Calling from the watch: contacts, favourites, recent calls, keypad | written | if iOS connects to the watch as a hands-free device; the iPhone dials |
| Sound of phone calls on the watch | written | if iOS connects to the watch as a hands-free device; Internet calls stay on the iPhone |
| Music: track, play, pause, skip, volume | written | whatever app is playing on the iPhone |
| Health reminders: stand up, breathe, high heart rate at rest | written | off at first; without medical value; the last one depends on how often the watch measures |
| Camera remote with a live picture | written | WearSync must be open on the iPhone |
| New messages from the watch | written | to one contact, through Messages; the iPhone sends them |
| Adding reminders from the watch | written | with the calendar turned on in the iPhone app |
| Low battery warnings, both ways | written | on the iPhone, only if turned on |
| The week and the last workouts on the watch | written | from its own measurements, encrypted on the watch |
| Siri and Shortcuts on the iPhone | written | ring the watch, get its battery level, show a text, start a timer, quiet |
| Muting an app from the watch | written | an hour, the day or always; calls still ring |
| Weather, on the watch and its face | written | off by default; a rounded position goes to Open-Meteo |
| Loyalty cards and tickets, as codes on the watch | written | nine kinds of codes, also without the iPhone; not for payments |
| Login codes (TOTP) worked out by the watch | written | only with a screen lock on the watch |
| Home Assistant from the watch: lights and their brightness, scenes, covers, heating, fans, players, vacuums, sensors | written | through the iPhone; tried with a real Home Assistant server; locks can be locked, not unlocked |
| Tuya and Smart Life devices | written | through Home Assistant and its [Tuya integration](https://www.home-assistant.io/integrations/tuya/) |
| Questions to Claude, ChatGPT or Home Assistant's assistant | written | by voice or keyboard; Claude and ChatGPT need your own API key, paid by use |
| Mail: Gmail, Yahoo and other IMAP accounts | written | read, answer, archive, delete, with an app password; not Outlook.com, which forbids it |
| GPX routes to follow during a workout | written | a line and an arrow, without a map; vibrates off the route |
| Voice notes from the watch to the iPhone | written | also far from the iPhone, sent later; five minutes each; written down on the iPhone on request, without a server |
| Computer remote: slides, media keys, touchpad | written | the watch as a Bluetooth keyboard and mouse, if its maker allows it; no part for the iPhone |
| Noticing a walk or a run, to offer to record it | written | from the steps, so not cycling; off at first |
| VO₂ max and respiratory rate to Apple Health | written | only if the watch, or an app on it, works them out |
| Strength sets with their rest, live pace, ascent, spoken kilometres | written | what the watch measures; a voice installed on it |
| Heart rate on demand | written | without medical value |
| Your own short answers | written | set in the iPhone app |
| Heart rate, steps, distance, floors to Apple Health | written | depends on the watch's sensors and permissions |
| Sleep to Apple Health | written | with stages only if a sleep app on the watch shares them |
| Recording workouts: heart rate, distance, pace, GPS route, energy | written | 12 kinds, no swimming; saved in Apple Health |
| Activity rings: steps, active minutes, moving hours | written | WearSync's own, on the watch; not Apple's rings |
| Workouts of other apps, resting heart rate, blood oxygen, active energy | written | same condition |
| Battery, both ways | written | |
| Find my iPhone, find my watch | written | not after a force-quit of the iPhone app |
| Replying to Messages, by voice, keyboard or short answers | written | to one person at a time, if iOS accepts the watch as a car; no other app |
| Calendar and reminders on the watch | written | next 7 days, needs the iPhone app; reminders can be completed on the watch |
| Watch face data and three tiles | written | iPhone battery, next event, steps, weather, notifications, shortcuts |
| Alert when the iPhone is left behind | written | off by default |
| Timers, alarms, stopwatch, world clocks | written | on the watch, without the iPhone |
| 40 watch faces of WearSync: landscapes, dials with hands, tactical, retro | written | changed from the watch or the iPhone, from Wear OS 6; Wear OS lets no app change to other apps' faces |
| Quiet mode, by hand or with a Focus | written | notifications without vibration; calls and alarms go on |
| Lists of the Reminders app | written | ticked on the watch, also far from the iPhone |
| Water and breathing minutes to Apple Health | written | |
| Intervals, averages over 30 and 90 days | written | from the watch's own measurements |
| Compass, a remembered place, flashlight, calculator | written | the compass needs its sensor |
| Real icons of the apps in notifications | written | off at first: the iPhone asks Apple's App Store for them |

"Written" means implemented and tested as far as possible without the devices.

## Start

[Install and pair](docs/INSTALLATION.md). To build:

```bash
cd wear-os && ./gradlew :app:assembleDebug
```

```bash
open ios/WearSync.xcodeproj
```

## Documentation

[Architecture](docs/ARCHITECTURE.md) ·
[Protocol](protocol/specification.md) ·
[UUIDs](protocol/uuid-registry.md) ·
[Bluetooth](docs/BLUETOOTH.md) ·
[Security](docs/SECURITY.md) ·
[Research](docs/RESEARCH.md) ·
[Testing](docs/TESTING.md) ·
[Roadmap](docs/ROADMAP.md)

## License

[MIT](LICENSE). WearSync is not affiliated with Apple, Google or OnePlus. The fonts of the watch faces
are under the SIL Open Font License: [LICENSES.txt](wear-os/watchface/fonts/LICENSES.txt). Thanks to the projects studied in
[RESEARCH.md](docs/RESEARCH.md); none of their code is included.
