package my.passman.sync

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SyncLockTest {
    @Test
    fun secondPass_waitsForTheFirst() =
        runTest {
            val lock = SyncLock()
            val events = mutableListOf<String>()
            val releaseFirst = CompletableDeferred<Unit>()

            launch {
                lock.withLock {
                    events += "first start"
                    releaseFirst.await()
                    events += "first end"
                }
            }
            runCurrent()
            launch { lock.withLock { events += "second" } }
            runCurrent()
            assertEquals(listOf("first start"), events)

            releaseFirst.complete(Unit)
            runCurrent()

            assertEquals(listOf("first start", "first end", "second"), events)
        }
}
