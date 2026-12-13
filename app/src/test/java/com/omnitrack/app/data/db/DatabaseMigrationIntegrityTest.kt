package com.omnitrack.app.data.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DatabaseMigrationIntegrityTest {

    @Test
    fun allMigrations_formContiguousChainToVersion35() {
        val migrations = OmniTrackDatabase.ALL_MIGRATIONS.toList()
        assertTrue("Expected non-empty migration list", migrations.isNotEmpty())

        val pairs = migrations.map { it.startVersion to it.endVersion }
        assertEquals("Duplicate migration start->end detected", pairs.size, pairs.toSet().size)

        val byStart = migrations.associateBy { it.startVersion }
        val minStart = migrations.minOf { it.startVersion }
        var current = minStart
        var steps = 0
        while (current < 35 && steps < 100) {
            val next = byStart[current]
            assertTrue("Missing migration starting at version $current", next != null)
            assertTrue("Migration must advance version", next!!.endVersion > next.startVersion)
            current = next.endVersion
            steps++
        }
        assertEquals(35, current)
    }
}
