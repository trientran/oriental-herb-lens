package com.uri.lee.dl.domain.model

/**
 * A species from the published catalog.
 *
 * [id] is the GBIF species key. The herb model outputs the same key as its label, so a
 * recognition result maps straight to a catalog entry.
 */
data class Species(
    val id: Long,
    /** Canonical scientific name without authorship, e.g. "Polyscias fruticosa". */
    val scientificName: String,
    /** Naming authority, e.g. "(L.) Harms"; may be blank. */
    val authorship: String,
    val family: String,
    val genus: String,
    /** Vietnamese names, preferred name first; may be empty. */
    val vietnameseNames: List<String>,
    /** English common names, preferred name first; may be empty. */
    val englishNames: List<String>,
    /** The rest of GBIF's record, shown in the species' full details; blank where unknown. */
    val taxonomy: Taxonomy = Taxonomy(),
    /** Common names in other languages, by ISO 639-1 code, preferred first; see [NameLanguages]. */
    val otherNames: Map<String, List<String>> = emptyMap(),
) {
    /** Its common names in [language] (an ISO 639-1 code), preferred first. */
    fun names(language: String): List<String> = when (language) {
        NameLanguages.VIETNAMESE -> vietnameseNames
        NameLanguages.ENGLISH -> englishNames
        else -> otherNames[language].orEmpty()
    }

    val preferredEnglishName: String? get() = englishNames.firstOrNull()

    /** Its common names for a reader of [language]: in that language, or else in its closest relative (see [NameLanguages.related]). */
    fun localNames(language: String): List<String> =
        names(language).ifEmpty { NameLanguages.related(language)?.let(::names).orEmpty() }

    /** The name shown first: in the reader's [language], or else the English name, or else the scientific name. */
    fun displayName(language: String): String =
        localNames(language).firstOrNull() ?: preferredEnglishName ?: scientificName

    /** The English name, shown under [displayName]; null when there's none or it's shown first already. */
    fun otherName(language: String): String? = preferredEnglishName?.takeIf { it != displayName(language) }
}

/** The languages of species' common (vernacular) names, by ISO 639-1 code. */
object NameLanguages {
    const val VIETNAMESE = "vi"
    const val ENGLISH = "en"

    /** The languages a species' names are listed in for a reader of [language]: that language, then English. */
    fun shownTo(language: String): List<String> = listOf(language, ENGLISH).distinct()

    /** The language whose names a reader of [language] can use when there are none in their own, or null. */
    fun related(language: String): String? = when (language) {
        "zh" -> "zh-Hant"
        "zh-Hant" -> "zh"
        "pt" -> "pt-BR"
        "pt-BR" -> "pt"
        else -> null
    }

    /**
     * The languages users can suggest a name in: the interface's languages this run. The Firestore
     * rules list every one of [AppLanguages.CODES].
     */
    val SUGGESTIBLE: List<String> get() = AppLanguages.offered
}

/** GBIF's classification above the family, and the name's nomenclature. */
data class Taxonomy(
    val kingdom: String = "",
    val phylum: String = "",
    val className: String = "",
    val order: String = "",
    /** GBIF's rank, such as "SPECIES" or "VARIETY". */
    val rank: String = "",
    /** GBIF's taxonomic status, such as "ACCEPTED" or "DOUBTFUL". */
    val status: String = "",
    /** Where the name was first published. */
    val publishedIn: String = "",
    /** The name it was first described under, when it has since moved. */
    val basionym: String = "",
)
