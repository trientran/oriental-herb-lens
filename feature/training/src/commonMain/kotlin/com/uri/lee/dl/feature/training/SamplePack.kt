package com.uri.lee.dl.feature.training

import com.uri.lee.dl.core.training.StoredArchive

/** Who took a photo of a sample, under which licence, and where it's from. */
data class PhotoCredit(val photographer: String, val licence: String, val source: String = "")

/** A photo of a sample pack: its path in the pack ("test/Mimosa pigra/IMG_1.jpg"), class and credit. */
class PackPhoto(val path: String, val className: String, val bytes: ByteArray, val credit: PhotoCredit?)

/**
 * A downloaded sample dataset (`tools/make_sample_pack.py`): a zip of stored files with `pack.json`
 * (the class names), `CREDITS.csv` (every photo's photographer and licence), and the photos in
 * `train/<class>/`, `test/<class>/` and, small, `preview/<class>/`.
 */
class SamplePack(val classes: List<String>, val train: List<PackPhoto>, val test: List<PackPhoto>, val previews: List<PackPhoto> = emptyList()) {

    companion object {
        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")

        /** Reads a pack; an error if it isn't one (not a zip of stored files, no photos, fewer than two classes). */
        fun read(bytes: ByteArray): SamplePack {
            val files = StoredArchive.read(bytes)
            val credits = files.firstOrNull { it.first == "CREDITS.csv" }?.second?.decodeToString()?.let(::credits).orEmpty()
            val photos = files.mapNotNull { (path, data) ->
                val parts = path.split('/')
                val extension = parts.last().substringAfterLast('.', "").lowercase()
                // A zip can name paths like "../x" or hidden files: only split/class/photo
                if (parts.size != 3 || parts.any { it.isEmpty() || it.startsWith('.') || it == ".." } || extension !in IMAGE_EXTENSIONS) return@mapNotNull null
                if (parts[0] != "train" && parts[0] != "test" && parts[0] != "preview") return@mapNotNull null
                PackPhoto(path, parts[1], data, credits[path])
            }
            val train = photos.filter { it.path.startsWith("train/") }
            val classes = train.map { it.className }.distinct().sorted()
            require(classes.size >= 2) { "A sample needs photos of at least two classes" }
            // Test photos of a class the model won't know are left out
            val test = photos.filter { it.path.startsWith("test/") && it.className in classes }
            // A few small photos of each class to show on the new model (packs made before them have none)
            val previews = photos.filter { it.path.startsWith("preview/") && it.className in classes }
            return SamplePack(classes, train, test, previews)
        }

        /** CREDITS.csv: file, class, split, photographer, licence, source; fields may be quoted. */
        internal fun credits(text: String): Map<String, PhotoCredit> {
            val rows = csvRows(text)
            val header = rows.firstOrNull() ?: return emptyMap()
            fun column(name: String) = header.indexOf(name)
            val file = column("file")
            if (file < 0) return emptyMap()
            val photographer = column("photographer")
            val licence = column("licence")
            val source = column("source")
            return rows.drop(1).filter { it.size > file }.associate { row ->
                row[file] to PhotoCredit(row.getOrElse(photographer) { "" }, row.getOrElse(licence) { "" }, row.getOrElse(source) { "" })
            }
        }

        private fun csvRows(text: String): List<List<String>> {
            val rows = mutableListOf<List<String>>()
            var row = mutableListOf<String>()
            val field = StringBuilder()
            var quoted = false
            var i = 0
            while (i < text.length) {
                val c = text[i]
                when {
                    quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { field.append('"'); i++ }
                    c == '"' -> quoted = !quoted
                    !quoted && c == ',' -> { row += field.toString(); field.clear() }
                    !quoted && (c == '\n' || c == '\r') -> {
                        if (c == '\r' && text.getOrNull(i + 1) == '\n') i++
                        row += field.toString(); field.clear()
                        if (row.any { it.isNotEmpty() }) rows += row
                        row = mutableListOf()
                    }
                    else -> field.append(c)
                }
                i++
            }
            if (field.isNotEmpty() || row.isNotEmpty()) {
                row += field.toString()
                rows += row
            }
            return rows
        }
    }
}
