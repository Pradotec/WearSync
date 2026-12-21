package com.pradotec.wearsync.protocol

import java.util.UUID

/** WearSync's own GATT service, hosted by the watch. Registered in protocol/uuid-registry.md. */
object WearSyncUuids {
    val SERVICE: UUID = UUID.fromString("57530001-6B1F-4E0B-9C5A-2D7E8F3A1C40")

    /** Read, encrypted: `minVersion u8 | maxVersion u8`. Reading it is what makes iOS start bonding. */
    val INFO: UUID = UUID.fromString("57530002-6B1F-4E0B-9C5A-2D7E8F3A1C40")

    /** Write, encrypted: fragments from the iPhone. */
    val RX: UUID = UUID.fromString("57530003-6B1F-4E0B-9C5A-2D7E8F3A1C40")

    /** Notify, encrypted subscription: fragments from the watch. */
    val TX: UUID = UUID.fromString("57530004-6B1F-4E0B-9C5A-2D7E8F3A1C40")
}
