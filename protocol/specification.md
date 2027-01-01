# WearSync protocol, version 1

This describes what the two WearSync apps say to each other. Notifications do **not** use it: the watch
reads them from iOS over ANCS.

Integers are big-endian. `string` is a `u16` byte length followed by UTF-8. `f64` is an IEEE 754 double.
Times are milliseconds since 1970, UTC. The reference implementations are
`wear-os/protocol` (Kotlin) and `ios/WearSyncCore` (Swift); [vectors/handshake-v1.txt](vectors/handshake-v1.txt)
is checked by both.

## Versions

INFO holds `minimum u8 | maximum u8`, the protocol versions the watch supports. The iPhone continues only if
the ranges overlap. Within a version, messages may gain fields at the end and new message types may appear:
receivers ignore trailing bytes and unknown types.

## Fragments

A packet is cut to fit the ATT MTU (at most 512 bytes per value) and sent in order on RX or TX.

```
0x10 | flags (START 1, END 2)   u8
sequence of the packet          u8
index of the fragment           u16
total packet length             u32, on the first fragment only
data
```

A fragment that is out of order, too long or belongs to another packet drops the packet.

## Packets

`version u8 | kind u8 | body | crc32 u32`, at most 65,536 bytes. The CRC only detects transport bugs;
authenticity comes from the encryption.

| Kind | Name | Body |
| --- | --- | --- |
| 0x01 | CLIENT_HELLO | identity key (65), ephemeral key (65), commitment (32) |
| 0x02 | SERVER_HELLO | identity key (65), ephemeral key (65), nonce (32) |
| 0x03 | CLIENT_REVEAL | nonce (32), trusted flag, HMAC (32) |
| 0x04 | SERVER_FINISHED | trusted flag, HMAC (32) |
| 0x05 | REJECT | reason: 1 protocol, 2 pairing closed, 3 authentication, 4 declined, 5 too many attempts |
| 0x10 | SEALED | counter u64, AES-256-GCM ciphertext and tag |

The iPhone is the client. Keys are uncompressed P-256 points.

## Key schedule

```
commitment = SHA-256("WearSync v1 commit" | client nonce | client identity | client ephemeral)
transcript = SHA-256("WearSync v1 transcript" | CLIENT_HELLO body | SERVER_HELLO body | client nonce)
secret     = ECDH(client ephemeral, watch ephemeral)
           | ECDH(client identity,  watch ephemeral)
           | ECDH(client ephemeral, watch identity)
key(label) = HKDF-SHA256(secret, salt = transcript, info = "WearSync v1 " + label)
```

Labels: `i2w key`, `w2i key`, `i2w confirm`, `w2i confirm` (32 bytes each) and `pairing code` (4 bytes,
modulo 1,000,000, six digits). The HMACs cover `transcript | flag` with the sender's confirm key.

The commitment fixes the client nonce before the client sees the watch's: an attacker in the middle gets a
single one-in-a-million guess, and cannot search for keys that produce matching codes.

If either side does not know the other's identity key, both show the code and each user decision is sent as
PAIRING_DECISION. Nothing else is accepted until both approve. Two known identities connect without a code.

## Sealed packets

The nonce is `"I2W "` or `"W2I "` followed by the counter. The associated data is `version | kind`. Counters start
at 1 and must strictly increase; anything else is dropped. Every connection has new keys, and the iPhone
renews them after 12 hours. The plaintext is one message:

```
version u8 | flags u8 (1: timestamp) | type u16 | id u32 | payload length u32 | [timestamp u64] | payload
```

## Messages

| Type | Name | Direction | Payload |
| --- | --- | --- | --- |
| 0x0001 | PING | both | any |
| 0x0002 | PONG | both | copy of the PING |
| 0x0010 | PAIRING_DECISION | both | accepted u8 |
| 0x0011 | UNPAIR | both | |
| 0x0020 | DEVICE_INFO | both | model string, system string, app version string |
| 0x0030 | BATTERY | both | percent u8 (0xFF unknown), state u8: 0 unknown, 1 discharging, 2 charging, 3 full |
| 0x0040 | FIND_START | both | |
| 0x0041 | FIND_STOP | both | |
| 0x0050 | NOTIFICATION_SETTINGS | to watch | flags u8 (1 enabled, 2 hide content, 4 dismiss on iPhone), vibration u8, count u16, blocked bundle identifiers |
| 0x0051 | NOTIFICATION_APPS | to iPhone | count u16, then identifier string, name string |
| 0x0052 | QUICK_REPLIES | to watch | count u16, then strings: the user's short answers, or none to use the watch's own |
| 0x0053 | QUIET | to watch | quiet u8: notifications do not vibrate; calls do |
| 0x0054 | CLOCK | to watch | time u64, offset from UTC in seconds i32, to compare with the watch's |
| 0x0055 | APP_ICON_REQUEST | to iPhone | bundle identifier string. One at a time |
| 0x0056 | APP_ICON | to watch | bundle identifier string, then a JPEG or PNG of 40,000 bytes at most, or nothing when there is none. An empty identifier: the user turned icons off, and the watch erases them |
| 0x0057 | WATCH_FACE | to iPhone | state u8 (0 not possible, 1 none, 2 installed, 3 in use, 4 refused), design string |
| 0x0058 | WATCH_FACE_SELECT | to watch | design string, one of those in `wear-os/watchface/faces.txt`. Empty: only asks |
| 0x0060 | LINK_STATUS | to iPhone | notifications u8 (0 unknown, 1 active, 2 unavailable, 3 not allowed on watch), received u32, MTU u16 |
| 0x0061 | WATCH_REPORT | to iPhone | count u8, then grade u8 (0 unknown, 1 good, 2 partial, 3 missing), title string, text string |
| 0x0062 | WATCH_REPORT_REQUEST | to watch | empty |
| 0x0070 | HEALTH_REQUEST | to watch | mask u32 of the kinds the iPhone can save |
| 0x0071 | HEALTH_BATCH | to iPhone | batch id u64, batch |
| 0x0072 | HEALTH_ACK | to watch | batch id u64 |
| 0x0073 | HEALTH_STATUS | to iPhone | available mask u32, permitted mask u32, sleep source u8 (0 none, 1 asleep or awake, 2 sessions), pending u32 |
| 0x0074 | HEALTH_SUMMARY | to watch | see below |
| 0x0075 | HEALTH_SUMMARY_REQUEST | to iPhone | empty |
| 0x0080 | AGENDA | to watch | count u16, then flags u8 (1 all day, 2 reminder), start u64, end u64, id string, title string, location string |
| 0x0081 | REMINDER_DONE | to iPhone | id string |
| 0x0082 | REMINDER_ADD | to iPhone | due u64, 0 for no date, title string |
| 0x0083 | REMINDER_ADDED | to watch | success u8, for the last REMINDER_ADD |
| 0x0084 | WEATHER | to watch | see below |
| 0x0085 | WEATHER_REQUEST | to iPhone | empty |
| 0x0086 | CARDS | to watch | count u16, then format u8, name string, value string |
| 0x0087 | LOGIN_CODES | to watch | count u16, then issuer string, account string, secret length u16 and bytes, digits u8, period in seconds u16, algorithm u8 (1 SHA-1, 2 SHA-256, 3 SHA-512) |
| 0x0088 | HOME_ITEMS | to watch | status u8 (0 not set up, 1 connected, 2 unreachable, 3 key refused), count u16, then id string, name string, kind u8 (1 toggle, 2 action, 3 cover, 4 climate, 5 lock, 6 sensor, 7 toggle with a level), state string, on u8 |
| 0x0089 | HOME_COMMAND | to iPhone | command u8 (1 main, 2 up, 3 down, 4 stop), id string |
| 0x008A | HOME_REQUEST | to iPhone | empty |
| 0x008B | ROUTES | to watch | count u16, then name string, count of points u16, and for each point latitude i32 and longitude i32 in millionths of a degree. Replaces those of the watch |
| 0x008C | LISTS | to watch | count u8, then name string, count u16, and for each reminder id string, title string. Replaces those of the watch; one is completed with REMINDER_DONE, now or at the next connection |
| 0x0090 | CAMERA_STATUS | to watch | state u8 (0 unavailable, 1 open, 2 busy), flags u8 (1 front camera), last photo u8 (0 none, 1 saved, 2 failed) |
| 0x0091 | CAMERA_FRAME | to watch | a small JPEG of what the camera sees |
| 0x0092 | CAMERA_FRAME_REQUEST | to iPhone | empty |
| 0x0093 | CAMERA_COMMAND | to iPhone | command u8 (1 open, 2 take photo, 3 switch camera, 4 close), delay in seconds u8, for photos |
| 0x00A0 | VOICE_NOTE | to iPhone | id u64 (when the recording began, in ms since 1970), duration in ms u32, size in bytes u32 |
| 0x00A1 | VOICE_NOTE_REQUEST | to watch | id u64, offset u32 |
| 0x00A2 | VOICE_NOTE_PART | to iPhone | id u64, offset u32, then the bytes from there, 16,384 at most |
| 0x00A3 | VOICE_NOTE_SAVED | to watch | id u64 |
| 0x00B0 | ASSISTANTS | to watch | count u16, then code u8 (1 Claude, 2 ChatGPT, 3 Home Assistant), name string: those the user connected |
| 0x00B1 | ASSISTANT_ASK | to iPhone | code u8, flags u8 (1 new conversation), question string |
| 0x00B2 | ASSISTANT_ANSWER | to watch | state u8 (1 answer, 2 key refused, 3 no credit, 4 busy, 5 unreachable, 6 declined, 7 unknown model), text string |
| 0x00C0 | MAIL_REQUEST | to iPhone | empty |
| 0x00C1 | MAIL_LIST | to watch | state u8 (0 not set up, 1 complete, 2 a server did not answer, 3 a password was refused), count u16, then id string, account string, sender string, subject string, date u64, flags u8 (1 unread) |
| 0x00C2 | MAIL_OPEN | to iPhone | id string |
| 0x00C3 | MAIL_TEXT | to watch | id string, read u8 (0 failed), text string |
| 0x00C4 | MAIL_ACTION | to iPhone | id string, action u8 (1 archive, 2 delete, 3 mark as unread) |
| 0x00C5 | MAIL_REPLY | to iPhone | id string, text string |
| 0x00C6 | MAIL_DONE | to watch | id string, action u8 (as above, 4 reply), worked u8 |
| 0x00D0 | SHOW_TEXT | to watch | title string, text string: a notification that vibrates |
| 0x00D1 | TIMER_START | to watch | seconds u32 |

An AGENDA replaces the previous one; an empty one erases it. The end of a reminder is its start, and only reminders
have an id.

CARDS replaces all the cards of the watch, 30 at most. Formats: 1 QR, 2 Aztec, 3 PDF417, 4 Data Matrix, 5 Code 128, 6
EAN-13, 7 EAN-8, 8 Code 39, 9 ITF.

The iPhone sends one CAMERA_FRAME for each request, and none otherwise: the watch asks for the next one when the last has
arrived, so pictures never pile up on a slow link. It opens the camera only while its app is on screen, as iOS requires.
Photos themselves are never sent.

## Voice notes

The watch offers one note at a time, the oldest that the iPhone lacks: at each connection, after a recording, and after a
VOICE_NOTE_SAVED. The iPhone asks for the part after what it already has, even from an earlier connection, and for the
next one once it is written; other messages pass in between. It answers VOICE_NOTE_SAVED when the whole file is on its
storage, or if it already was. A note is an MPEG-4 file with AAC sound.

## Health summary

What Apple Health knows of the user's day, from every source, if the user shares it with the watch.

`flags u8 | time u64 | values`. Flag 1 means shared: without it nothing follows, and the watch erases what it had.
The other flags announce values, in this order: 2 steps u32, 4 distance on foot in metres u32, 8 active kilocalories
u32, 16 heart rate u16 and its time u64, 32 resting heart rate u16, 64 last night: start u64, end u64, then minutes
asleep u16, deep u16 and REM u16. A value that iOS does not give is left out, never sent as zero.

## Weather

`flags u8 | time u64 | temperature i16 | feels like i16 | code u8 | day u8 | hours | days`. Flag 1 means shared: without
it nothing follows, and the watch erases what it had. Temperatures are in tenths of a degree Celsius, codes are those of
the WMO (table 4677), chances of rain in percent, 0xFF when unknown.

Hours: count u8, then start u64, temperature i16, code u8 with 0x80 added at night, rain u8. Days: count u8, then noon u64, code u8, lowest i16,
highest i16, rain u8.

Since version 0.26, the day under way follows: sunrise u64 and sunset u64 (0 when unknown), wind and gusts u8 in km/h, highest
UV index u8 in tenths (0xFF when unknown), then a count u8 and the rain of each of the next quarters of an hour, u8 in tenths of
a millimetre.

## Health batches

`kind u8 | count u16 | records`. The bit of a kind in a mask is `1 << (kind - 1)`.

| Kind | Unit | Record |
| --- | --- | --- |
| 1 heart rate, 6 resting heart rate | beats per minute | start u64, end u64, value f64 |
| 2 steps, 4 floors | count | same |
| 3 distance | metres | same |
| 5 active energy | kilocalories | same |
| 7 oxygen saturation | 0 to 1 | same |
| 11 VO2 max | millilitres per kilogram and minute | same |
| 12 respiratory rate | breaths per minute | same |
| 13 mindfulness | minutes | same |
| 14 water | millilitres | same |
| 8 sleep | | id string, version u64, detailed u8, count u16, then stage u8 (0 asleep, 1 awake, 2 light, 3 deep, 4 REM), start u64, end u64 |
| 9 workout | | id string, version u64, activity u8, start u64, end u64 |
| 10 workout recorded by WearSync | | see below, one per batch |

A recorded workout holds everything the watch measured during it. The watch does not send its passive heart rate and
distance for the same time, which would count twice. Times other than the first two are u32 milliseconds since the start:

`id string | activity u8 | flags u8 (1 indoor) | start u64 | end u64` then five lists, each preceded by its u16 count:

1. pauses: start, end
2. energy: start, end, kilocalories f32, with those burned at rest
3. distance: start, end, metres f32
4. heart rate: time, beats per minute f32
5. route: time, latitude i32 and longitude i32 in 1e-7 degrees, altitude f32 in metres or NaN, accuracy f32 in metres

Then, since version 0.21, the metres climbed in all, f32.

A long workout is thinned to fit in one packet; its totals stay the same.

The watch sends one batch and waits. The iPhone sends HEALTH_ACK only after Apple Health saved it, and the
watch only then deletes it. Without an answer the batch is sent again after the next HEALTH_REQUEST. The
iPhone derives a HealthKit sync identifier from each record, so a repeated batch changes nothing.
