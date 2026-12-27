package com.pradotec.wearsync.protocol

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeTest {
    /** The same bytes as in HomeAssistantTests.swift. */
    @Test
    fun `reads what the iPhone sends and asks for a change`() {
        val home = Home(Home.Status.CONNECTED, listOf(HomeItem("light.a", "Été", HomeItem.Kind.TOGGLE, "on", true)))
        assertEquals("01000100076c696768742e610005c38974c3a90100026f6e01", home.encode().joinToString("") { "%02x".format(it) })
        assertEquals(home, Home.decode(home.encode()))
        assertEquals(Home(), Home.decode(byteArrayOf(0, 0, 0)))
        assertEquals("02000161", Home.command("a", HomeCommand.UP).joinToString("") { "%02x".format(it) })
    }
}
