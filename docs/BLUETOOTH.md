# Bluetooth

## Roles

| | Watch | iPhone |
| --- | --- | --- |
| Link | peripheral, advertises | central, connects |
| WearSync service | GATT server | GATT client (the app) |
| ANCS, AMS and battery | GATT client | GATT server (iOS itself) |

There is one Low Energy link with two GATT relations. The iPhone app asks CoreBluetooth for a pending
connection, which never expires and survives the app being suspended, so iOS reconnects by itself when the
watch comes back. The watch advertises only while disconnected.

When the iPhone app fails to set the link up, iOS waits longer before each new attempt, from 2 seconds to 15 minutes. If
the Bluetooth pairing itself is refused, the app waits for the user.

Notifications only need the second relation: they keep arriving when the iPhone app is closed, because iOS
itself serves ANCS to the bonded watch.

## First connection

1. The watch advertises the WearSync service UUID while its pairing screen is open.
2. The user picks it in the iPhone app, which connects with `CBConnectPeripheralOptionRequiresANCS`.
3. Reading INFO, which requires encryption, makes iOS and Wear OS show their Bluetooth pairing requests.
4. The apps run their own handshake and show the six-digit code ([SECURITY.md](SECURITY.md)).
5. The watch opens a GATT client on the same link, negotiates the MTU, discovers ANCS and subscribes to
   Data Source, then Notification Source. The iPhone then replays the notifications it is showing.

Outside pairing, the advertisement solicits ANCS, which lets iOS recognise an accessory it already knows.

## Watch states

`LinkStateMachine` is a pure function of events, tested without a radio, including 100,000 random events.

`ADVERTISING` → `BONDING` → `OPENING` → `DISCOVERING` → `SUBSCRIBING` → `READY`

- `LIMITED`: linked, but iOS does not offer ANCS ("Share System Notifications" is off). It looks again after
  30 seconds, then less and less often, up to 15 minutes.
- `RECOVERING`: a step failed or timed out. Retries wait from 1 second up to 1 minute.
- `UNAVAILABLE`: Bluetooth is off, not permitted, or the watch cannot advertise.

The link lives in a `connectedDevice` foreground service that restarts after a reboot or an update.

## Calls

Phone, FaceTime and apps using the iOS call screen are marked as calls by iOS. Others, depending on the app, only
send a notification: the watch recognises short French and English announcements ("Appel entrant", "is calling")
from a list of calling apps in `CallDetector`. Both open the call screen and vibrate for up to 60 seconds, even
if the iPhone is silent, unless Do Not Disturb is on on the watch. Wordings are to be confirmed in test T-10.

### Sound of phone calls

Bluetooth Low Energy carries no call sound. It needs the classic hands-free profile, which only Wear OS itself can
use. When iOS has connected it, the watch's phone system rings at the same time as ANCS: "Answer" then goes through
Android's `TelecomManager`, which brings the sound to the watch. If that has no effect after three seconds, or if
there is no such connection, the iOS action is used and the sound stays on the iPhone. The Calls screen tells which
applies. iOS shows Internet calls to hands-free devices for an instant only, so they always stay on the iPhone.

## Music

Apple Media Service, on the same link as ANCS and without the iPhone app, for whatever app is playing. The watch
shows it in its own media controls and in WearSync. Buttons follow the commands the player accepts. Two behaviours
reported by [galaxy-watch-ios](https://github.com/asp616848/galaxy-watch-ios) are handled: registration is repeated
after four seconds, and the track is read again whenever the position changes.

## Replies to Messages

ANCS cannot carry a text. WearSync answers as a car does, over classic Bluetooth and without the iPhone app: the
phone book profile (PBAP) gives the sender's address, and the message profile (MAP) hands the text to iOS, which sends
it as an iMessage or SMS. [galaxios](https://github.com/sherifrahim/galaxios) reports that this works on a Galaxy Watch;
the implementation here is separate. Each session opens for one reply and closes.

- The sender is the title of the notification. A number or an e-mail address is used as it is. A name must match exactly
  one contact; if several share it, nothing is sent.
- Group conversations have a subtitle in ANCS and get no "Reply".
- If the link breaks after the text left the watch, WearSync says so and never repeats it by itself.
- The watch declares itself as a client of both profiles, without which iOS may not offer "Sync Contacts" and "Show
  Notifications". iOS may read this only when pairing.

## Calls placed from the watch

When iOS uses the watch as a hands-free device, Android offers the iPhone as a line. WearSync asks Android to call
through that line only, never through a SIM card in the watch. Android names the line after the phone's address, but
Wear OS 6 has a single line, named `hfp`, for whichever phone is connected. WearSync then calls only if the iPhone is
the only phone paired with the watch, so that no other phone makes the call. The iPhone dials. If no call appears within about 15 seconds, the watch says so.

- Contacts (`telecom/pb.vcf`) and recent calls (`telecom/cch.vcf`) are read over PBAP when their screen opens, and
  forgotten five minutes later. This needs "Sync Contacts" on the iPhone. Photos and addresses are not requested.
- "Call back" on a missed call opens the history, which has the exact number, rather than looking up a name.
- In the emulator, Wear OS 6 runs its service for calls only after some of its starts. Without it, the watch is connected
  as a hands-free device but offers no line. A new link or switching Bluetooth off and on does not help; restarting the
  watch does, but not every time. An app may not start this service. Not yet seen on a real watch.
- In the emulator of Wear OS 7.1, the same service always refuses, with "Companion account is enabled": Google keeps the
  calls of the watch for an Android phone. Incoming calls still show, with their buttons, through ANCS.
- Wear OS shows the call with its own screen, which also mutes and hangs up.
- Emergency numbers are refused with an explanation. Android does not let an app dial them.

## Bond lost on OnePlus and Oppo

[Watchbridge](https://github.com/Suireos/Watchbridge), developed for these watches, reports that they can drop the
keys of a bonded iPhone during a working session, which makes the next one fail until Bluetooth is switched off and
on. Apps may no longer do that themselves, so WearSync recognises the case (`BOND_LOST`) and asks the user to, with a notification.

On 1 January 2027 the owner of a real watch reported that the iPhone no longer reconnects until the watch is forgotten. Until
0.28, WearSync made it worse: the watch asked such an iPhone for a new bond, which iOS refuses; the iPhone app gave up for good;
and a tablet that had set the watch up could be taken for the iPhone, which stopped the advertising. Since 0.29 the watch waits
for iOS, leaves aside a bonded device without ANCS, and the iPhone goes on trying. Whether switching Bluetooth off and on brings
the keys back on that watch is still to be confirmed.

## No notification lost

- Android asks for an MTU of 517, whatever the app wants, and silently discards packets of more than 512 bytes. If a
  long text does not get through, it is read again with fewer characters. Found in the emulator; what iOS sends is unknown.
- One ANCS request runs at a time; calls go first, then new notifications, then the replayed ones.
- A read that fails or times out is tried three times. If it still fails, the watch shows that a notification
  arrived, without its text.
- iOS renumbers everything on each connection. Items are matched by content, so a reconnection creates no
  duplicates, and what arrived out of range alerts once.
