# Bluetooth

## Roles

| | Watch | iPhone |
| --- | --- | --- |
| Link | peripheral, advertises | central, connects |
| WearSync service | GATT server | GATT client (the app) |
| ANCS and battery | GATT client | GATT server (iOS itself) |

There is one Low Energy link with two GATT relations. The iPhone app asks CoreBluetooth for a pending
connection, which never expires and survives the app being suspended, so iOS reconnects by itself when the
watch comes back. The watch advertises only while disconnected.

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

## No notification lost

- One ANCS request runs at a time; calls go first, then new notifications, then the replayed ones.
- A read that fails or times out is tried three times. If it still fails, the watch shows that a notification
  arrived, without its text.
- iOS renumbers everything on each connection. Items are matched by content, so a reconnection creates no
  duplicates, and what arrived out of range alerts once.
