package com.example.healthjournal.core.sync

import com.example.healthjournal.core.domain.CoreWearSyncContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

class WearPayloadCodecTest {

    private fun waterEnvelope(id: String, notePad: String = ""): WearMutationEnvelopeDto =
        WearMutationEnvelopeDto(
            entityType = WearEntityType.WATER_LOG,
            entityUuid = id,
            operation = WearMutationOperation.UPSERT,
            clientLastModifiedMs = 1_766_570_000_000L,
            water = WearWaterRecordDto(
                id = id,
                localDate = "2026-12-24",
                timestampMs = 1_766_570_000_000L,
                createdAtMs = 1_766_570_000_000L,
                amountMl = 250,
                deletedAtMs = null,
                lastModifiedMs = 1_766_570_000_000L,
                note = notePad.ifEmpty { null }
            )
        )

    private fun workoutEnvelope(id: String, status: String): WearMutationEnvelopeDto =
        WearMutationEnvelopeDto(
            entityType = WearEntityType.WORKOUT_SESSION,
            entityUuid = id,
            operation = WearMutationOperation.UPSERT,
            clientLastModifiedMs = 1_766_570_000_000L,
            workout = WearWorkoutSessionDto(
                sessionId = id,
                type = "RUN",
                status = status,
                startTimestampMs = 1_766_568_000_000L,
                endTimestampMs = 1_766_570_000_000L,
                elapsedSeconds = 1_800L,
                calories = 340.0,
                meanHeartRateBpm = 148,
                notes = "",
                lastModifiedMs = 1_766_570_000_000L
            )
        )

    @Test
    fun encodeAndDecodeBatch_smallPayloadUsesUncompressedDataOrMessageClient() {
        val batch = WearMutationBatchDto(
            batchId = "batch-1",
            profileId = "self",
            watchBindingEpoch = 1L,
            sentAtMs = 1_766_570_000_000L,
            lastPhoneSyncAtMs = 1_766_569_000_000L,
            items = listOf(waterEnvelope("w-1"))
        )

        val encoded = WearPayloadCodec.encodeBatch(batch)
        assertTrue(encoded is EncodedWearPayload.Ready)
        val ready = encoded as EncodedWearPayload.Ready
        assertFalse(ready.gzipped)
        assertEquals(com.example.healthjournal.core.domain.WearTransport.DATA_OR_MESSAGE_CLIENT, ready.transport)
        assertTrue(ready.bytes.size <= CoreWearSyncContract.MAX_DATA_ITEM_BYTES)

        val decoded = WearPayloadCodec.decodeBatch(ready.bytes, ready.gzipped)
        assertEquals(batch, decoded)
    }

    @Test
    fun encodeAndDecodeBatch_largeCompressiblePayloadUsesGzipChannelClient() {
        val batch = WearMutationBatchDto(
            batchId = "batch-large",
            profileId = "self",
            watchBindingEpoch = 2L,
            sentAtMs = 1_766_570_000_000L,
            lastPhoneSyncAtMs = null,
            items = (1..300).map { idx ->
                waterEnvelope("w-$idx", notePad = "hydration-log-entry-payload-segment-".repeat(10))
            }
        )

        val encoded = WearPayloadCodec.encodeBatch(batch)
        assertTrue(encoded is EncodedWearPayload.Ready)
        val ready = encoded as EncodedWearPayload.Ready
        assertTrue(ready.gzipped)
        assertEquals(com.example.healthjournal.core.domain.WearTransport.GZIP_CHANNEL_CLIENT, ready.transport)
        assertTrue(ready.rawUtf8Bytes > CoreWearSyncContract.MAX_DATA_ITEM_BYTES)
        assertTrue(ready.bytes.size <= CoreWearSyncContract.MAX_CHANNEL_BYTES)

        val decoded = WearPayloadCodec.decodeBatch(ready.bytes, ready.gzipped)
        assertEquals(batch.batchId, decoded.batchId)
        assertEquals(300, decoded.items.size)
        assertEquals("w-300", decoded.items.last().entityUuid)
    }

    @Test
    fun encodeBatch_rejectsCompressedPayloadExceeding2MiB() {
        val randomBytes = ByteArray(2_400_000)
        java.util.Random(42L).nextBytes(randomBytes)
        val incompressible = java.util.Base64.getEncoder().encodeToString(randomBytes)
        val batch = WearMutationBatchDto(
            batchId = "batch-huge",
            profileId = "self",
            watchBindingEpoch = 1L,
            sentAtMs = 1_766_570_000_000L,
            lastPhoneSyncAtMs = null,
            items = listOf(waterEnvelope("w-huge", notePad = incompressible))
        )

        val encoded = WearPayloadCodec.encodeBatch(batch)
        assertTrue(encoded is EncodedWearPayload.Oversize)
    }

    @Test
    fun decodeGzip_enforces16MiBDecompressionBombCap() {
        val bigRaw = ByteArray(WearPayloadCodec.MAX_DECOMPRESSED_BYTES + 1024) { 'a'.code.toByte() }
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { it.write(bigRaw) }
        val gz = baos.toByteArray()

        val failed = runCatching { WearPayloadCodec.decodeBatch(gz, gzipped = true) }.isFailure
        assertTrue("Expected decompression bomb guard to throw", failed)
    }

    @Test
    fun chunkMutations_splitsAbove500ItemsAndFiltersNonCompletedWorkouts() {
        val items = buildList {
            repeat(505) { idx -> add(waterEnvelope("w-$idx")) }
            add(workoutEnvelope("wo-active", "ACTIVE"))
            add(workoutEnvelope("wo-paused", "PAUSED"))
            add(workoutEnvelope("wo-discarded", "DISCARDED"))
            add(workoutEnvelope("wo-done", "COMPLETED"))
        }

        val chunks = WearPayloadCodec.chunkMutations(
            items = items,
            profileId = "self",
            watchBindingEpoch = 3L,
            sentAtMs = 1_766_570_000_000L,
            lastPhoneSyncAtMs = 1_766_560_000_000L,
            batchIdProvider = { idx -> "batch-$idx" }
        )

        assertEquals(2, chunks.size)
        assertEquals(500, chunks[0].batch.items.size)
        assertEquals(6, chunks[1].batch.items.size)
        assertEquals("batch-0", chunks[0].batch.batchId)
        assertEquals("batch-1", chunks[1].batch.batchId)
        val allWorkouts = chunks.flatMap { it.batch.items }.filter { it.entityType == WearEntityType.WORKOUT_SESSION }
        assertEquals(listOf("wo-done"), allWorkouts.map { it.entityUuid })
    }

    @Test
    fun validateOutboundWorkout_acceptsOnlyCompleted() {
        assertTrue(WearPayloadCodec.isSyncableWorkoutStatus("COMPLETED"))
        assertFalse(WearPayloadCodec.isSyncableWorkoutStatus("ACTIVE"))
        assertFalse(WearPayloadCodec.isSyncableWorkoutStatus("PAUSED"))
        assertFalse(WearPayloadCodec.isSyncableWorkoutStatus("DISCARDED"))
    }

    @Test
    fun snapshotCacheResetAndAck_roundTripThroughCodec() {
        val snapshot = WearProfileSnapshotDto(
            snapshotId = "snap-1",
            profileId = "self",
            profileName = "Me",
            watchBindingEpoch = 2L,
            unitSystem = com.example.healthjournal.core.domain.CoreUnitSystem.IMPERIAL,
            dailyWaterTargetMl = 2500,
            weeklyWorkoutTarget = 4,
            generatedAtMs = 1_766_570_000_000L,
            presets = listOf(WearWorkoutPresetDto("p-1", "Push", "MONDAY", "[]", lastModifiedMs = 100L)),
            recentWaterLogs = listOf(waterEnvelope("w-1").water!!),
            recentJournalEntries = listOf(
                WearJournalRecordDto("j-1", 100L, 200L, "Feel great", tags = listOf("checkup"))
            ),
            completedWorkouts = listOf(workoutEnvelope("wo-1", "COMPLETED").workout!!)
        )
        val encodedSnap = WearPayloadCodec.encodeSnapshot(snapshot) as EncodedWearPayload.Ready
        assertEquals(snapshot, WearPayloadCodec.decodeSnapshot(encodedSnap.bytes, encodedSnap.gzipped))

        val reset = WearCacheResetDto("self", "Me", watchBindingEpoch = 3L, issuedAtMs = 500L)
        assertEquals(reset, WearPayloadCodec.decodeCacheReset(WearPayloadCodec.encodeCacheReset(reset)))

        val ack = WearBatchAckDto("b-1", watchBindingEpoch = 3L, acceptedCount = 2, acknowledgedAtMs = 600L)
        assertEquals(ack, WearPayloadCodec.decodeAck(WearPayloadCodec.encodeAck(ack)))
    }

    @Test
    fun readBoundedChannelBytes_readsWithinLimitAndRejectsOversizeStream() {
        val okBytes = ByteArray(1_024) { (it % 127).toByte() }
        val read = WearPayloadCodec.readBoundedChannelBytes(okBytes.inputStream(), maxBytes = 1_024)
        assertEquals(okBytes.toList(), read.toList())

        val tooBig = ByteArray(1_025) { 1 }
        val failed = runCatching {
            WearPayloadCodec.readBoundedChannelBytes(tooBig.inputStream(), maxBytes = 1_024)
        }.exceptionOrNull()
        assertTrue(failed is IllegalArgumentException)
    }
}
