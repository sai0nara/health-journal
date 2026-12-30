package com.example.healthjournal.core.sync

import com.example.healthjournal.core.domain.CoreWearSyncContract
import com.example.healthjournal.core.domain.WearTransport
import com.google.gson.Gson
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

sealed interface EncodedWearPayload {
    data class Ready(
        val bytes: ByteArray,
        val gzipped: Boolean,
        val rawUtf8Bytes: Int,
        val transport: WearTransport
    ) : EncodedWearPayload

    data class Oversize(val rawUtf8Bytes: Int, val compressedBytes: Int) : EncodedWearPayload
}

data class EncodedWearBatchChunk(
    val batch: WearMutationBatchDto,
    val payload: EncodedWearPayload.Ready
)

/**
 * Shared JSON + GZIP wire codec enforcing Wearable Data Layer size ceilings
 * (`<= 64 KiB` uncompressed Data/MessageClient, `> 64 KiB..2 MiB` gzip ChannelClient,
 * `<= 500` items per batch, bounded `16 MiB` decompression cap).
 */
object WearPayloadCodec {
    const val MAX_DECOMPRESSED_BYTES = 16 * 1024 * 1024
    private const val COMPLETED_STATUS = "COMPLETED"

    private val gson = Gson()

    fun isSyncableWorkoutStatus(status: String): Boolean = status == COMPLETED_STATUS

    fun readBoundedChannelBytes(
        input: java.io.InputStream,
        maxBytes: Int = CoreWearSyncContract.MAX_CHANNEL_BYTES
    ): ByteArray = input.use { stream ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8_192)
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            total += read
            require(total <= maxBytes) { "Wearable channel stream exceeds $maxBytes bytes" }
            out.write(buffer, 0, read)
        }
        out.toByteArray()
    }

    fun encodeBatch(batch: WearMutationBatchDto): EncodedWearPayload =
        encodeJson(gson.toJson(batch))

    fun decodeBatch(bytes: ByteArray, gzipped: Boolean): WearMutationBatchDto =
        gson.fromJson(decodeJson(bytes, gzipped), WearMutationBatchDto::class.java)

    fun encodeSnapshot(snapshot: WearProfileSnapshotDto): EncodedWearPayload =
        encodeJson(gson.toJson(snapshot))

    fun decodeSnapshot(bytes: ByteArray, gzipped: Boolean): WearProfileSnapshotDto =
        gson.fromJson(decodeJson(bytes, gzipped), WearProfileSnapshotDto::class.java)

    fun encodeCacheReset(reset: WearCacheResetDto): ByteArray =
        gson.toJson(reset).toByteArray(Charsets.UTF_8)

    fun decodeCacheReset(bytes: ByteArray): WearCacheResetDto =
        gson.fromJson(String(bytes, Charsets.UTF_8), WearCacheResetDto::class.java)

    fun encodeAck(ack: WearBatchAckDto): ByteArray =
        gson.toJson(ack).toByteArray(Charsets.UTF_8)

    fun decodeAck(bytes: ByteArray): WearBatchAckDto =
        gson.fromJson(String(bytes, Charsets.UTF_8), WearBatchAckDto::class.java)

    fun chunkMutations(
        items: List<WearMutationEnvelopeDto>,
        profileId: String,
        watchBindingEpoch: Long,
        sentAtMs: Long,
        lastPhoneSyncAtMs: Long?,
        batchIdProvider: (Int) -> String
    ): List<EncodedWearBatchChunk> {
        val syncable = items.filter { env ->
            if (env.entityType == WearEntityType.WORKOUT_SESSION) {
                env.operation == WearMutationOperation.TOMBSTONE ||
                    (env.workout != null && isSyncableWorkoutStatus(env.workout.status))
            } else {
                true
            }
        }
        if (syncable.isEmpty()) return emptyList()

        val result = mutableListOf<EncodedWearBatchChunk>()
        var chunkIndex = 0
        syncable.chunked(CoreWearSyncContract.MAX_ITEMS_PER_BATCH).forEach { group ->
            val pending = ArrayDeque<List<WearMutationEnvelopeDto>>()
            pending.addLast(group)
            while (pending.isNotEmpty()) {
                val slice = pending.removeFirst()
                val batch = WearMutationBatchDto(
                    batchId = batchIdProvider(chunkIndex),
                    profileId = profileId,
                    watchBindingEpoch = watchBindingEpoch,
                    sentAtMs = sentAtMs,
                    lastPhoneSyncAtMs = lastPhoneSyncAtMs,
                    items = slice
                )
                when (val encoded = encodeBatch(batch)) {
                    is EncodedWearPayload.Ready -> {
                        result += EncodedWearBatchChunk(batch, encoded)
                        chunkIndex++
                    }
                    is EncodedWearPayload.Oversize -> {
                        if (slice.size <= 1) {
                            throw IllegalArgumentException(
                                "Single mutation '${slice.first().entityUuid}' exceeds 2 MiB Wearable channel limit"
                            )
                        }
                        val mid = slice.size / 2
                        pending.addFirst(slice.subList(mid, slice.size))
                        pending.addFirst(slice.subList(0, mid))
                    }
                }
            }
        }
        return result
    }

    private fun encodeJson(json: String): EncodedWearPayload {
        val raw = json.toByteArray(Charsets.UTF_8)
        if (raw.size <= CoreWearSyncContract.MAX_DATA_ITEM_BYTES) {
            return EncodedWearPayload.Ready(
                bytes = raw,
                gzipped = false,
                rawUtf8Bytes = raw.size,
                transport = WearTransport.DATA_OR_MESSAGE_CLIENT
            )
        }
        val compressed = gzip(raw)
        if (compressed.size > CoreWearSyncContract.MAX_CHANNEL_BYTES) {
            return EncodedWearPayload.Oversize(raw.size, compressed.size)
        }
        return EncodedWearPayload.Ready(
            bytes = compressed,
            gzipped = true,
            rawUtf8Bytes = raw.size,
            transport = WearTransport.GZIP_CHANNEL_CLIENT
        )
    }

    private fun decodeJson(bytes: ByteArray, gzipped: Boolean): String {
        val raw = if (gzipped) gunzipBounded(bytes, MAX_DECOMPRESSED_BYTES) else bytes
        return String(raw, Charsets.UTF_8)
    }

    private fun gzip(input: ByteArray): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { it.write(input) }
        return baos.toByteArray()
    }

    private fun gunzipBounded(input: ByteArray, maxBytes: Int): ByteArray {
        GZIPInputStream(ByteArrayInputStream(input)).use { gzis ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8_192)
            var total = 0
            while (true) {
                val read = gzis.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) {
                    throw IllegalArgumentException("Decompressed Wearable payload exceeds $maxBytes bytes")
                }
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        }
    }
}
