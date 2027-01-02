package com.example.healthjournal.sync.wear

import com.example.healthjournal.data.local.WatchWorkoutHcLedgerDao
import com.example.healthjournal.data.local.WatchWorkoutHcLedgerEntity
import com.example.healthjournal.data.local.WorkoutSession
import com.example.healthjournal.data.local.WorkoutStatus
import com.example.healthjournal.health.WorkoutHealthDataSource
import com.example.healthjournal.health.WorkoutHealthRecord
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private class FakeWatchWorkoutHcLedgerDao : WatchWorkoutHcLedgerDao {
    val rows = linkedMapOf<String, WatchWorkoutHcLedgerEntity>()
    override suspend fun getBySessionId(sessionId: String): WatchWorkoutHcLedgerEntity? = rows[sessionId]
    override suspend fun insert(entity: WatchWorkoutHcLedgerEntity) { rows[entity.sessionId] = entity }
    override suspend fun deleteForProfile(profileId: String) { rows.entries.removeAll { it.value.profileId == profileId } }
}

private class FakeWorkoutHealthDataSource(
    var granted: Boolean = true,
    var succeedWrite: Boolean = true
) : WorkoutHealthDataSource {
    val written = mutableListOf<WorkoutHealthRecord>()
    override suspend fun hasPermissions(): Boolean = granted
    override suspend fun writeRecord(record: WorkoutHealthRecord): Boolean {
        if (succeedWrite) written += record
        return succeedWrite
    }
    override suspend fun readRecent(daysBack: Int): List<WorkoutHealthRecord> = emptyList()
}

class WatchWorkoutHealthConnectWriterTest {

    private val completedSession = WorkoutSession(
        session_id = "sess-42",
        type = "RUN",
        status = WorkoutStatus.COMPLETED.name,
        startTimestamp = 1_766_568_000_000L,
        endTimestamp = 1_766_569_800_000L,
        elapsedSeconds = 1_800L,
        calories = 350.0,
        profileId = "self"
    )

    @Test
    fun writeCompletedWorkout_skipsWhenHealthSyncDisabled() = runTest {
        val ledger = FakeWatchWorkoutHcLedgerDao()
        val hc = FakeWorkoutHealthDataSource()
        val writer = WatchWorkoutHealthConnectWriter(ledger, hc, isHealthSyncEnabled = { false })

        assertEquals(WatchHcWriteResult.SkippedDisabled, writer.writeCompletedWorkout(completedSession))
        assertEquals(0, hc.written.size)
        assertNull(ledger.getBySessionId("sess-42"))
    }

    @Test
    fun writeCompletedWorkout_writesAtMostOnceWithDeterministicClientRecordId() = runTest {
        val ledger = FakeWatchWorkoutHcLedgerDao()
        val hc = FakeWorkoutHealthDataSource(granted = true, succeedWrite = true)
        val writer = WatchWorkoutHealthConnectWriter(ledger, hc, isHealthSyncEnabled = { true }, nowMs = { 9_999L })

        val first = writer.writeCompletedWorkout(completedSession)
        assertEquals(WatchHcWriteResult.Written("hj_workout_sess-42"), first)
        assertEquals(1, hc.written.size)
        assertEquals("hj_workout_sess-42", hc.written.single().clientRecordId)

        val replay = writer.writeCompletedWorkout(completedSession)
        assertEquals(WatchHcWriteResult.SkippedAlreadyWritten, replay)
        assertEquals(1, hc.written.size)
    }

    @Test
    fun writeCompletedWorkout_missingPermissionAndFailureDoNotPolluteLedger() = runTest {
        val ledger = FakeWatchWorkoutHcLedgerDao()
        val noPermHc = FakeWorkoutHealthDataSource(granted = false)
        val noPermWriter = WatchWorkoutHealthConnectWriter(ledger, noPermHc, isHealthSyncEnabled = { true })
        assertEquals(WatchHcWriteResult.SkippedNoPermission, noPermWriter.writeCompletedWorkout(completedSession))
        assertNull(ledger.getBySessionId("sess-42"))

        val failHc = FakeWorkoutHealthDataSource(granted = true, succeedWrite = false)
        val failWriter = WatchWorkoutHealthConnectWriter(ledger, failHc, isHealthSyncEnabled = { true })
        assertEquals(WatchHcWriteResult.WriteFailed, failWriter.writeCompletedWorkout(completedSession))
        assertNull(ledger.getBySessionId("sess-42"))
    }

    @Test
    fun writeCompletedWorkout_mapsAllTenWorkoutTypesAndUnknownFallback() = runTest {
        val ledger = FakeWatchWorkoutHcLedgerDao()
        val hc = FakeWorkoutHealthDataSource(granted = true, succeedWrite = true)
        val writer = WatchWorkoutHealthConnectWriter(ledger, hc, isHealthSyncEnabled = { true })
        val types = listOf(
            "RUN", "FITNESS", "YOGA", "HIIT", "WALKING_HIKING",
            "CYCLING", "STRETCHING_MOBILITY", "PILATES", "SWIMMING", "CALISTHENICS", "CUSTOM_OTHER"
        )
        types.forEachIndexed { idx, type ->
            val r = writer.writeCompletedWorkout(completedSession.copy(session_id = "s-$idx", type = type))
            assertEquals(WatchHcWriteResult.Written("hj_workout_s-$idx"), r)
        }
        assertEquals(types.size, hc.written.size)
    }
}
