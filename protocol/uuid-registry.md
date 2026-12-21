# UUID registry

WearSync UUIDs share one random base, `5753xxxx-6B1F-4E0B-9C5A-2D7E8F3A1C40`. Never reuse a retired value.

| UUID | Name | Properties |
| --- | --- | --- |
| `57530001-6B1F-4E0B-9C5A-2D7E8F3A1C40` | WearSync service, on the watch | primary service |
| `57530002-6B1F-4E0B-9C5A-2D7E8F3A1C40` | INFO | read, encrypted link |
| `57530003-6B1F-4E0B-9C5A-2D7E8F3A1C40` | RX, iPhone to watch | write, encrypted link |
| `57530004-6B1F-4E0B-9C5A-2D7E8F3A1C40` | TX, watch to iPhone | notify, encrypted link |

UUIDs defined by others and only used as a client, on the iPhone:

| UUID | Name | Owner |
| --- | --- | --- |
| `7905F431-B5CE-4E99-A40F-4B1E122D00D0` | Apple Notification Center Service (ANCS) | Apple |
| `9FBF120D-6301-42D9-8C58-25E699A21DBD` | ANCS Notification Source | Apple |
| `69D1D8F3-45E1-49A8-9821-9BBDFDAAD9D9` | ANCS Control Point | Apple |
| `22EAC6E9-24D6-4BB5-BE44-B36ACE7C7BFB` | ANCS Data Source | Apple |
| `180F` / `2A19` | Battery service / level | Bluetooth SIG |
