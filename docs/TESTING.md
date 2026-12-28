# Testing

## Automated

```bash
cd wear-os && ./gradlew test :app:lintDebug
```

```bash
swift test --package-path ios/WearSyncCore
```

The iOS app tests run in the simulator, from Xcode or CI. The UI tests open every screen there, in French, and the
`ios-screens` artifact of the *iOS* run keeps the pictures. The simulator has no Bluetooth. They cover protocol, fragments, encryption, pairing,
CI also gives the app access to the simulator's Apple Health, saves a night, steps and a run there, and reads them back.
It does the same with events and reminders in Calendar and Reminders.
rotation, replay, ANCS parsing and retries, inbox, state machines, health reduction, sleep and conversions.
The Kotlin and Swift protocols must produce identical bytes.

The unit tests do **not** cover the radio, iOS's ANCS server, Wear OS's background behaviour, real sensors, or saving to a
real Apple Health. Only the plan below does.

`ScreensTest` draws every screen of the watch in French, with much and with nothing in it, into `wear-os/app/build/screens`. The
fuzz and load tests feed hundreds of thousands of damaged messages to the decoders, and thousands of notifications to the inbox.

### In an emulated watch

`.github/workflows/emulator.yml` runs the release APK in the Wear OS 6 emulator (API 36), against a fake iPhone written
from Apple's ANCS and AMS documentation (`scripts/emulator/`). It pairs without the iPhone app, then checks messages,
long texts, clearing, calls (watch at rest, and WearSync open), declining, music, reconnection and restart after a crash.
It also covers the agenda, the tile, a workout, the rings, the health summary and the left-behind alert. Calls placed
from the watch run apart, four times: contacts, a favourite, calling back, hanging up and refusing 112. Wear OS often
needs restarts there before it offers the iPhone as a line (see `BLUETOOTH.md`). Everything passed on 2026-12-24.

It proves nothing about a real iPhone, the OnePlus Watch 4 or its battery management. It does not cover replies, call
sound, Apple Health itself, or the iPhone app: a script stands in for them.

Known limit there: with the watch in use on its face, a call that closely follows a message vibrated and showed its
icon, but its screen had not opened after two seconds. Check it in T-10.

## OnePlus Watch 4 test plan

Record the date, both system versions, the WearSync version and the outcome. Start with
`scripts/collect-watch-info.sh`. **Status of every test: not run.**

| Test | Steps | Expected |
| --- | --- | --- |
| **T-01 Milestone** | Pair, lock the iPhone, send yourself a message | It appears on the watch with app, title and text |
| T-02 Every app | One notification each: Messages, WhatsApp, Telegram, Gmail, Outlook, Discord, Instagram, Slack, Calendar | Each appears once |
| T-03 App closed | Force-quit WearSync on the iPhone, repeat T-01 | It still appears |
| T-04 Burst | 30 messages in a minute | 30 in the list, none lost |
| T-05 Clearing | Clear on one device, then on the other | Gone from both |
| T-06 Out of range | Leave for 10 minutes, receive 3 messages, return | Reconnects alone, 3 messages, one vibration, no duplicate |
| T-07 Radio | Bluetooth off and on, on each device; airplane mode | Reconnects alone |
| T-08 Night | 8 hours idle, then a message | It appears; note the battery used |
| T-09 Restart | Restart the watch, then the iPhone (unlock it once) | Reconnects without opening an app |
| T-10 Calls | Phone, FaceTime, WhatsApp, Snapchat, Instagram and Messenger calls, watch asleep and in use | Call screen, vibration until answered, declined, missed or silenced. Note the exact text and the actions of each app |
| T-11 Heart rate and steps | Walk 15 minutes | In Apple Health, plausible, counted once |
| T-12 Sleep | Wear it for a night | Note the source shown in Health, and compare times |
| T-13 Workout | Record one with the watch's own app | In Apple Health, or "not offered" |
| T-14 Health backlog | Measure for 2 hours away from the iPhone | Everything arrives on return, no duplicate |
| T-15 Locked iPhone | Reconnect while it is locked | Data arrives, at the latest after unlocking |
| T-16 Pairing attack | Refuse the code; try pairing with the watch's screen closed | Refused, no data exchanged |
| T-17 Find | Ring each device from the other | Rings; note silent mode and background behaviour |
| T-18 Battery | A normal day with and without WearSync | Record both |
| T-19 Pairing without the iPhone app | Forget the watch, pair with "No iPhone app", then restart the watch, then the iPhone | Notifications arrive, and again after each restart |
| T-20 Call sound | Calls screen until "Ready", then answer and decline phone calls on the watch, end them from each side | Both people hear each other through the watch; its call screen closes at the end |
| T-21 Music | Apple Music, Spotify, a podcast: every button, volume, change of track from each device | Right track within two seconds, in WearSync and in the watch's media controls |
| T-22 Bond | Several days of use, with restarts of both devices | Reconnects; if Diagnostics says the bond was lost, note whether switching Bluetooth off and on is enough |
| T-23 iPhone only | Follow "Everything from the iPhone" on iOS 27, without a computer | Both apps open; note whether Health access is offered |
| T-24 Replies | Reply by voice, keyboard and short answer to an iMessage and an SMS, from a contact and an unknown number, then in a group | Right person, once, visible in Messages; no Reply in a group; note what iOS asks |
| T-25 Calendar | Turn it on in the iPhone app's Settings, add, move and delete an event, complete a reminder on the watch | Same agenda on both within a minute with the iPhone app running; one alert per event; note the delay with the app in the background |
| T-26 Watch face | Add the iPhone battery and next event to a watch face, and the WearSync tile | Right values, updated after a change; tapping opens WearSync |
| T-27 iPhone left behind | Turn it on, leave the iPhone and walk away, with the watch's screen off; then a normal day | One vibration about a minute after the loss, gone on return; note false alerts |
| T-28 Workouts | A run outdoors of 20 minutes with a pause, next to a phone or watch that measures it too; then a treadmill and a strength workout | Time, distance, heart rate and route close to the other device; in Apple Health once, with its route; note the battery used |
| T-29 Workout interruptions | During one: iPhone away, a call, WearSync stopped in the watch's settings, screen off for 10 minutes | Goes on, or keeps what was recorded; arrives once the iPhone is back |
| T-30 Rings | A day of wear, a brisk walk of 10 minutes, a workout | Steps equal to the watch's own; active minutes and hours plausible; new at midnight |
| T-31 No double count | Compare the distance of a day with a run in Apple Health and in the watch's own app | Same distance, the run counted once |
| T-32 Calling | From a contact, a favourite, a recent call and the keypad; hang up from each side; with the iPhone locked, away, and with a SIM call already going | The iPhone calls the right number once; both people hear each other on the watch; note whether Android shows its own call screen too |
| T-33 Contacts and history | Open both with "Sync Contacts" on, then off; search with and without accents | Same as on the iPhone; a clear message when off; note the time to read them |
| T-34 Health summary | Turn on Health > Show on watch, compare with Apple Health in the morning and evening; with the iPhone locked; after refusing one kind; with sleep from two devices | Same values as Apple Health, sleep not added up; locked: the previous one, with its time; the refused kind is missing |
| T-35 Reminders | Turn all three on for a week; sit, walk, sleep, take the watch off, charge it, record a workout | Reminders only when worn, awake and still; note how often the watch measures the heart at rest, on which the last one depends |
| T-36 Camera remote | WearSync open, then in the background, then the iPhone locked; both cameras; upright and sideways; with a delay; without access to photos | A picture several times a second, note how many; the right way up; the photo in the library, or a clear message |
| T-37 Short answers | Add, order and delete some on the iPhone, with the watch near and away; answer a message | The same on the watch, once connected |
| T-38 New message | To an iMessage contact, an SMS contact, and with the iPhone away | Sent once, to the right person, visible in Messages; otherwise a clear message |
| T-39 New reminder | Spoken and typed, with each time and without a date | In Reminders on the iPhone, with an alert at the right time |
| T-40 Low battery | Let the iPhone, then the watch, go below 20%, then charge | One warning on the other device, gone once charging |
| T-41 Muting | Mute an app for an hour and for the day; receive a message and a call | The message arrives without vibrating, the call rings |
| T-42 Heart rate on demand | Worn, loose, and off the wrist; compare with the watch's own app | Close values, or a clear message; the sensor off after leaving |
| T-43 My week | Wear the watch for several days, across midnight and a restart; leave it off for a day | Each day as the rings showed it; "Not measured" for the day off |
| T-44 Siri and Shortcuts | "Ring my watch with WearSync", with the app open, closed, and the watch away | The watch rings, or a clear message; the battery level is right |
| T-45 Calls at rest | Call at once, then 1, 5 and 60 seconds after the screen goes off | Vibrates at once, then shows the caller; time how long |
| T-46 Calls over other apps | Call with the list of apps, then another app open; before and after the ADB command of the installation page | Before: vibrates, and an icon at the bottom (all the emulated watch shows). After: the call screen, with both buttons working |
| T-47 Kilometres and heart zones | Set the maximum in Activity > Goals; run or walk 2 km on a measured path, screen off | A vibration and the time at each kilometre, close to the path's marks; the zone follows the heart rate; both in the summary, and later in My week |
| T-48 Refused pairing, long transfers | Refuse the Bluetooth request once; later, share a calendar with 50 events and use the camera preview | One message and no repeated request; the link stays up |
| T-49 Weather | Turn it on in the iPhone app; open its screen on the watch; add it to the watch face; travel; turn it off | Matches another weather app roughly; follows the place after the iPhone app was opened; gone once off |
| T-50 Cards and tickets | Add a card with the camera, one from a screenshot, one by hand; show each to a shop's scanner or another phone, with the iPhone away | Each is read as the original |
| T-51 Google Wallet | With a borrowed Android phone, add a card to the watch's Google Wallet; then remove that phone and pair the iPhone; pay | To be found out: whether the card survives, and pays in France |
| T-52 Login codes | Add an account on the iPhone; compare the watch's code with another authenticator; remove the watch's lock | Same codes; hidden without a lock |
| T-53 Strength and voice | Three sets with their rest, screen off; a run with earphones and spoken kilometres | Each rest ends with a vibration; the voice is heard over the music |
| T-54 Home Assistant | Set it up on the iPhone, choose a light, a cover and a thermostat; control them from the watch, iPhone locked; then away from home | Each acts within seconds and shows its new state; away from home, an https address is needed |
| T-55 Route | Add a GPX file, choose it on the watch, walk it, leave it by 100 m, come back, finish; screen off | Vibrates when off the route, back on it and at the end; the arrow points the right way |
| T-56 Voice notes | Record one near the iPhone, one far from it, one of five minutes, one interrupted by a call; listen on both devices; share one | Each arrives whole and clear, within a minute once connected; the call ends the note, which is kept |
| T-57 Noticed outings | Turn it on in Health > Reminders; walk 15 min, then on another day run 8 min | One notification each time; it opens the workouts; none during a recorded workout |
| T-58 VO₂ max | Record an outdoor run of 20 min | The summary shows a value only if the watch gives one, and it reaches Apple Health |
| T-59 Computer remote | Add a Windows PC, a Mac and a television in turn; turn slides, change the sound, use the touchpad and the crown; then place a call from the watch | Every key acts once; the iPhone keeps its own keyboard and its notifications; calls still work with the computer paired |
| T-60 Assistants | With a real key each, ask Claude and ChatGPT a question, then "and tomorrow?"; iPhone locked in a pocket; ask Home Assistant to turn a lamp off | An answer within 15 s that follows the conversation; the lamp goes off |
| T-61 Mail | Add a Gmail and a Yahoo account; read, answer, archive and delete a mail of each from the watch, iPhone locked | The same in the services' own apps; the answer reaches its sender once |
| T-62 Timers and alarms | A timer of 5 min with the screen off; an alarm at night on the charger; one missed; one after restarting the watch; change the time zone | Each rings on time, vibrates, shows its screen; 9 min and + 1 min work |
| T-63 Watch face | Settings > Watch face; change its colours; a day of wear | Right values; legible in the ambient mode; note the battery used |
| T-64 Quiet and Focus | Turn it on by hand, then with a Focus filter of iOS; receive a message and a call | The message does not vibrate, the call does; ends with the Focus |
| T-65 Lists | Tick two items near the iPhone, two far from it | Gone from Reminders, the last two once connected |
| T-66 Water, breathing, intervals | Add a glass; breathe for a minute; run 4 x 30 s, screen off | In Apple Health once; a vibration at each change |
| T-67 Compass and place | Compare the north with another compass; keep a place, walk 300 m away, come back | Within 15 degrees; the arrow and the distance lead back |
| T-68 Shortcuts | Show a text, start a timer from Shortcuts, with WearSync closed | On the watch within seconds, or a clear message |

For a failure, attach WearSync's Diagnostics events from both devices. They contain no personal content.
