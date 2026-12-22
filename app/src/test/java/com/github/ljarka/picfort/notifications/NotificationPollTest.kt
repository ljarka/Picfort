package com.github.ljarka.picfort.notifications

import com.github.ljarka.picfort.core.model.NotificationChecker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class NotificationPollTest {
    @Test
    fun `runs only enabled checkers`() = runTest {
        val ran = mutableListOf<String>()
        val checkers = listOf(
            fakeChecker("wall", enabled = true) { ran += "wall" },
            fakeChecker("school-journal", enabled = false) { ran += "school-journal" },
        )

        runNotificationCheckers(checkers)

        assertEquals(listOf("wall"), ran)
    }

    @Test
    fun `slow work runs after the notifications`() = runTest {
        val ran = mutableListOf<String>()
        val checkers = listOf(
            fakeChecker("location", enabled = true, runsLast = true) { ran += "location" },
            fakeChecker("wall", enabled = true) { ran += "wall" },
            fakeChecker("school-journal", enabled = true) { ran += "school-journal" },
        )

        runNotificationCheckers(checkers)

        assertEquals(listOf("wall", "school-journal", "location"), ran)
    }

    @Test
    fun `one failing checker does not stop the others`() = runTest {
        val ran = mutableListOf<String>()
        val errors = mutableListOf<String>()
        val checkers = listOf(
            fakeChecker("wall", enabled = true) { error("boom") },
            fakeChecker("school-journal", enabled = true) { ran += "school-journal" },
        )

        runNotificationCheckers(checkers) { id, _ -> errors += id }

        assertEquals(listOf("wall"), errors)
        assertEquals(listOf("school-journal"), ran)
    }

    @Test
    fun `cancellation propagates`() {
        val checkers = listOf(
            fakeChecker("wall", enabled = true) { throw CancellationException("cancelled") },
        )

        assertThrows(CancellationException::class.java) {
            runTest { runNotificationCheckers(checkers) }
        }
    }

    private fun fakeChecker(id: String, enabled: Boolean, runsLast: Boolean = false, block: suspend () -> Unit) =
        object : NotificationChecker {
            override val id: String = id
            override val runsLast: Boolean = runsLast
            override fun isEnabled(): Boolean = enabled
            override suspend fun check() = block()
        }
}
