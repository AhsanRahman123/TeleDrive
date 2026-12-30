package com.drdisagree.teledrive.core.transfer

import com.drdisagree.teledrive.data.remote.telegram.RemoteFileManifest

object FileParts {

    /**
     * Far below the cap, so an interrupted upload loses only one part and a seek fetches only the
     * part it lands in.
     */
    const val PART_SIZE: Long = 512L * 1024 * 1024

    /**
     * vc282: a single TDLib file upload does not saturate the
     * phone line (original Android stalls the same way; PC
     * smooth is environment, not method). Files above the
     * threshold split into 32 MiB parts uploaded concurrently,
     * each part its own TDLib upload, joined on download by
     * the existing manifest machinery. Legacy 512 MiB part
     * files keep their size on resume (inferred from recorded
     * parts), so old splits never re-slice.
     */
    const val PARALLEL_PART_SIZE: Long = 32L * 1024 * 1024
    const val PARALLEL_THRESHOLD_BYTES: Long = 64L * 1024 * 1024
    const val PARALLEL_LANES: Int = 4

    fun partSizeFor(sizeBytes: Long): Long =
        if (sizeBytes > PARALLEL_THRESHOLD_BYTES) {
            PARALLEL_PART_SIZE
        } else {
            PART_SIZE
        }

    fun countFor(sizeBytes: Long, partSize: Long = PART_SIZE): Int {
        if (sizeBytes <= 0) return 1
        val whole = sizeBytes / partSize
        val remainder = sizeBytes % partSize
        return (whole + if (remainder > 0) 1 else 0).toInt().coerceAtLeast(1)
    }

    fun offsetOf(partIndex: Int, partSize: Long = PART_SIZE): Long =
        partIndex.toLong() * partSize

    fun sizeOf(
        partIndex: Int,
        totalSize: Long,
        partSize: Long = PART_SIZE
    ): Long =
        (totalSize - offsetOf(partIndex, partSize))
            .coerceAtMost(partSize).coerceAtLeast(0)

    fun indexOf(plainOffset: Long, partSize: Long = PART_SIZE): Int =
        (plainOffset / partSize).toInt()

    fun nameFor(name: String, partIndex: Int): String =
        name + "." + (partIndex + 1).toString().padStart(3, '0')

    fun splits(sizeBytes: Long, limitBytes: Long): Boolean =
        sizeBytes > limitBytes || sizeBytes > PARALLEL_THRESHOLD_BYTES

    fun asFirstPart(
        manifest: RemoteFileManifest,
        partCount: Int = countFor(
            manifest.sizeBytes, partSizeFor(manifest.sizeBytes)
        ),
        // vc282: recorded first-part size wins; legacy splits
        // are 512 MiB, parallel splits 32 MiB — never recompute
        // a recorded slice from the current default.
        recordedPartSize: Long? = null
    ): RemoteFileManifest = manifest.copy(
        version = RemoteFileManifest.PART_VERSION,
        partCount = partCount,
        partIndex = 0,
        partOffset = 0L,
        partSize = recordedPartSize ?: run {
            // Derive geometry from partCount: legacy 512 MiB
            // vs parallel 32 MiB, whichever slices to the
            // recorded count. Never guess 32 for legacy.
            val slice = listOf(PARALLEL_PART_SIZE, PART_SIZE)
                .firstOrNull {
                    countFor(manifest.sizeBytes, it) == partCount
                } ?: partSizeFor(manifest.sizeBytes)
            sizeOf(0, manifest.sizeBytes, slice)
        }
    )
}
