# Security

## Layers

1. **Bluetooth bonding.** Every WearSync characteristic requires an encrypted link, and ANCS requires bonding.
   Notifications, music and replies rely on this layer alone: their protocols are fixed, and nothing can be added to
   them.
2. **WearSync channel.** Everything between the apps, health data included, is encrypted again end to end.

Notifications and the app channel are independent: an app paired without approval gets nothing.

## Primitives

P-256 ECDH, HKDF-SHA256, HMAC-SHA256 and AES-256-GCM, from the Android platform and Apple CryptoKit.
There is no cryptographic code of our own beyond HKDF's two steps on Android, checked against RFC 5869.
The way they are combined is in [the specification](../protocol/specification.md#key-schedule). It has had
no independent review.

## Properties

| Requirement | How |
| --- | --- |
| Device authentication | Long-term identity keys, mixed into the key exchange. A known key is needed to reconnect without a code. |
| Man in the middle at first pairing | Six-digit code compared on both screens, protected by a commitment. Both sides must accept. |
| Forward secrecy | New ephemeral keys for each connection |
| Key rotation | Each connection, and every 12 hours within one |
| Replay | Strictly increasing counters, separate keys and nonces per direction |
| Integrity | AES-GCM tag, bound to protocol version and packet kind |
| Unwanted pairing | Unknown iPhones are refused unless the watch's pairing screen is open (3 minutes, 5 attempts) |

This is the main difference with the reference project wear-ios-bridge, whose session key is long-lived and
has neither replay protection nor user approval ([RESEARCH.md](RESEARCH.md)).

## Storage

| | iPhone | Watch |
| --- | --- | --- |
| Keys | Keychain, this device only, after first unlock | encrypted by an Android Keystore key |
| Notifications | never seen by the app | memory only, the last 50 |
| Contacts and recent calls | never read by the iPhone app | read from iOS for a reply or when their screen opens, kept in memory for five minutes at most |
| Favourite numbers | none | chosen by the user, encrypted, erased with "Forget iPhone" |
| Apple Health summary | read only if the user turns it on, not stored | the last one, encrypted, erased when turned off or with "Forget iPhone" |
| Camera | small pictures for the watch while its camera screen is open, never stored; photos go to the library, which WearSync can add to but not read | the last small picture, in memory, while the screen is open |
| App icons | if turned on: kept once fetched, erased when turned off | encrypted, erased when turned off or with "Forget iPhone" |
| Short answers | in the app's preferences | encrypted, erased with "Forget iPhone" |
| Calendar and reminders | read if turned on, only written to complete or add a reminder from the watch | next 7 days, encrypted by an Android Keystore key, erased when turned off |
| Cards and tickets | in the Keychain; pictures are read on the iPhone and not kept | encrypted, erased with "Forget iPhone" |
| Login codes | the secrets, in the Keychain; the codes also show in the app | the secrets, encrypted; the codes show only while the watch has a screen lock, and not in screenshots |
| Home Assistant | if set up: its address, the chosen devices, and the access key in the Keychain | names and states of the chosen devices, in memory only; never the key |
| Computer remote | no part in it | nothing kept; the watch is a keyboard only while the remote's screen is in use, and for two and a half minutes after. It sends the keys touched, never text, and refuses the iPhone |
| Assistants | if set up: the API keys, in the Keychain; the last eight questions and answers in memory, for a quarter of an hour | the conversation, in memory, until its screen's "New conversation"; never a key |
| Mail | if set up: addresses and app passwords, in the Keychain; the last list of senders and subjects in memory | the last list and the mail being read, in memory only; never a password |
| Lists of Reminders | read with the calendar | encrypted, erased when it is turned off or with "Forget iPhone" |
| Alarms, water of the day, the remembered place | none; water goes to Apple Health | encrypted; the user's own, so "Forget iPhone" leaves them |
| Voice notes | audio files, encrypted by iOS until the first unlock, and in the backups of the iPhone; kept until deleted there, with their text if the user asked for it. Speech recognition runs on the iPhone only | recorded only while their screen is shown; encrypted, the last 20 once copied, erased with "Forget iPhone" even if not copied. While recording, and until then, the sound is in a file that only WearSync can read |
| GPX routes | a file encrypted by iOS until the first unlock, and in the backups of the iPhone | encrypted |
| Weather | if turned on: the rounded position and nothing finer, in the app's preferences, erased when turned off | the last forecast, encrypted, erased when turned off or with "Forget iPhone" |
| Location | the route of a workout, in Apple Health; a rounded position for the weather | only during an outdoor workout, then as health data |
| Health | Apple Health; reads the weight, and the day for the summary below | encrypted queue, deleted once saved, 30 days at most; an encrypted summary of 7 days and 20 workouts to show them, erased with the queue |
| Backups | Keychain items excluded | disabled |

The iPhone app also talks to the user's own Home Assistant, only once they gave its address and key. Plain http is accepted
for addresses of the local network only; elsewhere https is required. Redirections are refused, so that the key cannot be
sent on to another server.

Assistants, if the user connects them with their own key: the questions asked on the watch, with the last eight exchanges, go to
api.anthropic.com or api.openai.com, over https and without storage on OpenAI's side (`store: false`); their terms apply. The
request holds the date and the time zone, and nothing else about the user.

Mail, if the user adds an account: IMAP and SMTP with TLS from the first byte and iOS's own check of the certificate, only to
the servers of that account. The text of a mail is shown as text: no picture is loaded, no link followed.

The watch app has no Internet permission. For everyone else, the iPhone app contacts two outside services, each only if the
user turns it on. For the weather,
Open-Meteo receives a position rounded to one decimal of a degree, about ten kilometres, without account, cookie or
identifier. Like any server it sees the IP address. App icons, if turned on, come from Apple's App Store
(itunes.apple.com and mzstatic.com), which receives the identifiers of the apps that notified the watch, without account or cookie. Diagnostic logs hold states and
error codes, never content, names, addresses or keys.

"Forget" on either device deletes keys, settings and queued data there and tells the other. It does not remove
what was already saved in Apple Health, nor the Bluetooth bond, which only the system settings can remove.

## Limits

- Anyone holding the unlocked watch can read its notifications. "Hide content" reduces this.
- A compromised phone or watch is out of scope.
- Without a configured key, CI signs the APK with a debug key. Do not distribute such a build.

## Reporting

Use GitHub's private vulnerability reporting on this repository, if enabled, rather than a public issue.
