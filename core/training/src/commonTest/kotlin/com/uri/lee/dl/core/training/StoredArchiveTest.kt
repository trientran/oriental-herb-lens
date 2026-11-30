package com.uri.lee.dl.core.training

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class StoredArchiveTest {

    @Test
    fun `an archive reads back every file in order`() {
        val files = linkedMapOf(
            "pack.json" to "{}".encodeToByteArray(),
            "train/Mimosa pigra/1.jpg" to ByteArray(300) { it.toByte() },
            "test/Cây sậy/2.jpg" to ByteArray(0),
        )
        val read = StoredArchive.read(StoredArchive.write(files))
        assertEquals(files.keys.toList(), read.map { it.first })
        files.values.zip(read.map { it.second }).forEach { (expected, actual) -> assertContentEquals(expected, actual) }
    }

    @Test
    fun `folders are left out`() {
        val read = StoredArchive.read(StoredArchive.write(mapOf("train/" to ByteArray(0), "train/a.jpg" to ByteArray(3))))
        assertEquals(listOf("train/a.jpg"), read.map { it.first })
    }

    @Test
    fun `something that isn't a zip is refused`() {
        assertFailsWith<IllegalArgumentException> { StoredArchive.read(ByteArray(100) { 7 }) }
        assertFailsWith<IllegalArgumentException> { StoredArchive.read(ByteArray(3)) }
    }

    @Test
    fun `a compressed file is refused`() {
        val archive = StoredArchive.write(mapOf("a.jpg" to ByteArray(10)))
        // The central directory entry's compression method: deflate
        val central = (archive.size - 22 downTo 0).first { at ->
            archive[at] == 0x50.toByte() && archive[at + 1] == 0x4b.toByte() && archive[at + 2] == 0x01.toByte() && archive[at + 3] == 0x02.toByte()
        }
        archive[central + 10] = 8
        assertFailsWith<IllegalArgumentException> { StoredArchive.read(archive) }
    }
}
