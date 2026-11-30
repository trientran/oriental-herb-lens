package com.uri.lee.dl.feature.training

import com.uri.lee.dl.core.training.StoredArchive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class SamplePackTest {

    private val credits = """
        file,class,split,photographer,licence,source
        train/Mimosa pigra/1.jpg,Mimosa pigra,train,"Tran, T. P.",CC BY 4.0,https://doi.org/10.5281/zenodo.23473624
        test/Lantana camara/9.jpg,Lantana camara,test,"Ann ""Bee"" Lee",CC0 1.0,https://www.gbif.org/occurrence/1
    """.trimIndent().replace("\n", "\r\n")

    private fun pack(vararg files: String, extra: Map<String, ByteArray> = emptyMap()) = StoredArchive.write(
        mapOf("pack.json" to "{}".encodeToByteArray(), "CREDITS.csv" to credits.encodeToByteArray()) +
            files.associateWith { ByteArray(4) { 1 } } + extra,
    )

    @Test
    fun `training and test photos come by class with their credits`() {
        val read = SamplePack.read(
            pack("train/Mimosa pigra/1.jpg", "train/Mimosa pigra/2.jpg", "train/Lantana camara/3.JPG", "test/Lantana camara/9.jpg", "test/Mimosa pigra/8.jpg"),
        )
        assertEquals(listOf("Lantana camara", "Mimosa pigra"), read.classes)
        assertEquals(3, read.train.size)
        assertEquals(listOf("Lantana camara", "Mimosa pigra"), read.test.map { it.className })
        assertEquals(PhotoCredit("Tran, T. P.", "CC BY 4.0", "https://doi.org/10.5281/zenodo.23473624"), read.train.first { it.path.endsWith("1.jpg") }.credit)
        assertEquals("Ann \"Bee\" Lee", read.test.first().credit?.photographer)
        assertNull(read.test.last().credit)
    }

    @Test
    fun `paths outside a class folder are left out`() {
        val read = SamplePack.read(
            pack(
                "train/Mimosa pigra/1.jpg", "train/Lantana camara/2.jpg",
                "train/../escape.jpg", "train/.hidden/3.jpg", "train/Lantana camara/.4.jpg", "train/a/b/5.jpg", "other/Lantana camara/6.jpg",
                "train/Lantana camara/notes.txt", "README.txt",
            ),
        )
        assertEquals(listOf("train/Mimosa pigra/1.jpg", "train/Lantana camara/2.jpg"), read.train.map { it.path })
        assertEquals(emptyList(), read.test)
    }

    @Test
    fun `test photos of a class it doesn't train on are left out`() {
        val read = SamplePack.read(pack("train/Mimosa pigra/1.jpg", "train/Lantana camara/2.jpg", "test/Cyperus iria/3.jpg"))
        assertEquals(emptyList(), read.test)
    }

    @Test
    fun `preview photos come by class`() {
        val read = SamplePack.read(pack("train/Mimosa pigra/1.jpg", "train/Lantana camara/2.jpg", "preview/Mimosa pigra/0.jpg", "preview/Cyperus iria/0.jpg"))
        assertEquals(listOf("Mimosa pigra"), read.previews.map { it.className })
        assertEquals(2, read.train.size)
    }

    @Test
    fun `a pack needs two classes`() {
        assertFailsWith<IllegalArgumentException> { SamplePack.read(pack("train/Mimosa pigra/1.jpg", "test/Lantana camara/2.jpg")) }
    }
}
