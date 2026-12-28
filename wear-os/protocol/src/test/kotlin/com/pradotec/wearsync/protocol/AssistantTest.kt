package com.pradotec.wearsync.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class AssistantTest {
    @Test fun `assistants, questions and answers`() {
        val claude = Assistant.decodeAll(byteArrayOf(0, 1, 1, 0, 6) + "Claude".toByteArray()).single()
        assertEquals(Assistant(1, "Claude"), claude)
        assertArrayEquals(byteArrayOf(1, 1, 0, 2) + "Oh".toByteArray(), claude.question("Oh", isNew = true))
        assertEquals(Answer(AnswerState.NO_CREDIT, ""), Answer.decode(byteArrayOf(3, 0, 0)))
        assertEquals("of a newer version", AnswerState.UNREACHABLE, Answer.decode(byteArrayOf(99, 0, 0)).state)
    }
}
