package com.pradotec.wearsync.bluetooth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingTest {
    private fun check(address: String, known: String?, bonded: Set<String>, audio: Boolean = false) =
        mayBePhone(address, address in bonded, audio, known, bonded)

    @Test
    fun `only the known iPhone is accepted while its address is valid`() {
        assertTrue(check("phone", known = "phone", bonded = setOf("phone", "other")))
        assertFalse(check("other", known = "phone", bonded = setOf("phone", "other")))
    }

    @Test
    fun `the iPhone is found again when its first address has disappeared`() {
        assertTrue(check("permanent", known = "random", bonded = setOf("permanent")))
        assertFalse("not bonded", check("stranger", known = "random", bonded = setOf("permanent")))
        assertFalse("earbuds", check("earbuds", known = "random", bonded = setOf("permanent", "earbuds"), audio = true))
    }

    @Test
    fun `nothing is accepted before the first pairing`() {
        assertFalse(check("other", known = null, bonded = setOf("other")))
    }

    @Test
    fun `the tablet that set the watch up is not taken for the iPhone twice`() {
        val bonded = setOf("tablet")
        assertTrue("it may be the iPhone under another address", mayBePhone("tablet", true, false, "phone", bonded))
        assertFalse(mayBePhone("tablet", true, false, "phone", bonded, others = setOf("tablet")))
    }

    @Test
    fun `keys are missing when Android said so, or when nothing else can be the iPhone`() {
        assertFalse(keysAreMissing("phone", setOf("phone", "tablet"), emptySet(), lossSeen = true))
        assertTrue(keysAreMissing("phone", setOf("tablet"), emptySet(), lossSeen = true))
        assertFalse("the iPhone may have another address", keysAreMissing("phone", setOf("permanent"), emptySet(), lossSeen = false))
        assertTrue(keysAreMissing("phone", setOf("tablet"), setOf("tablet"), lossSeen = false))
        assertTrue(keysAreMissing("phone", emptySet(), emptySet(), lossSeen = false))
        assertFalse(keysAreMissing(null, emptySet(), emptySet(), lossSeen = true))
    }
}
