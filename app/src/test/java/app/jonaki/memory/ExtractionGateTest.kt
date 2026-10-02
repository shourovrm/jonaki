package app.jonaki.memory

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractionGateTest {
    @Test
    fun skipsOnlyWhenEveryNewUserMessageWasJudgedFactFree() {
        val gate = ExtractionGate()
        gate.markWithoutDurableFact("m1")
        gate.markWithoutDurableFact("m2")

        assertTrue(gate.allowsSkipping(listOf("m1", "m2")))
        // m3 was never judged (Jev off, unsure, failed, or the app restarted), so extraction runs.
        assertFalse(gate.allowsSkipping(listOf("m1", "m3")))
    }

    @Test
    fun neverSkipsWithoutUserMessages() {
        assertFalse(ExtractionGate().allowsSkipping(emptyList()))
    }

    @Test
    fun forgetsMessagesOnceRead() {
        val gate = ExtractionGate()
        gate.markWithoutDurableFact("m1")

        gate.forget(listOf("m1"))

        assertFalse(gate.allowsSkipping(listOf("m1")))
    }
}
