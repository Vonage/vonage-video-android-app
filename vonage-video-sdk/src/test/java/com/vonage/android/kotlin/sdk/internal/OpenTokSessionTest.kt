package com.vonage.android.kotlin.sdk.internal

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * [toVonageConnectionOrNull] is the mapping that crashed on a real session migration with
 * `NullPointerException: getConnectionId(...) must not be null`: the OpenTok SDK hands a signal
 * sent by the server a non-null `Connection` whose `connectionId` is itself null, not a null
 * `Connection`. Tested as a pure function — [OpenTokSession] wraps real OpenTok SDK classes
 * that load native libraries on class-init and can't be exercised in a plain JVM unit test.
 */
class OpenTokSessionTest {

    @Test
    fun `null connectionId should map to no connection`() {
        assertNull(toVonageConnectionOrNull(connectionId = null, creationTimeMillis = 1000L))
    }

    @Test
    fun `a connectionId should map to a VonageConnection with its creation time`() {
        val connection = toVonageConnectionOrNull(connectionId = "conn-123", creationTimeMillis = 1000L)

        assertEquals("conn-123", connection?.connectionId)
        assertEquals(1000L, connection?.creationTime)
    }

    @Test
    fun `a connectionId with no creation time should default to zero`() {
        val connection = toVonageConnectionOrNull(connectionId = "conn-123", creationTimeMillis = null)

        assertEquals(0L, connection?.creationTime)
    }
}
