package com.uri.lee.dl.core.training

/**
 * Zip archives of uncompressed ("stored") files, such as the Train tab's sample datasets
 * (`zip -0`, or `tools/make_sample_pack.py`): read without a zip library on every platform.
 */
object StoredArchive {
    /** Every file in the archive, by its path, in the archive's order; an error if it isn't a zip of stored files. */
    fun read(bytes: ByteArray): List<Pair<String, ByteArray>> = StoredZip.entries(bytes)

    /** An archive of [files], stored. */
    fun write(files: Map<String, ByteArray>): ByteArray = StoredZip.append(ByteArray(0), files)
}
