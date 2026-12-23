package fr.gestionnaire.fichiers.core

import java.text.Normalizer
import java.util.Locale

/** Recherche insensible à la casse et aux accents. */
object TextMatch {

    private val DIACRITICS = Regex("\\p{Mn}+")

    fun normalize(text: String): String {
        val folded = text.lowercase(Locale.ROOT).replace("œ", "oe").replace("æ", "ae")
        return Normalizer.normalize(folded, Normalizer.Form.NFD).replace(DIACRITICS, "")
    }

    /**
     * Équivalent exact de [normalize] pour les noms indexés : tant que le texte est
     * strictement ASCII (cas courant), seule la casse est abaissée, sans NFD ni regex ;
     * dès qu'un caractère non ASCII apparaît, on repasse par [normalize].
     */
    fun normalizeFast(text: String): String {
        var hasUpper = false
        for (i in text.indices) {
            val c = text[i]
            if (c.code >= 0x80) return normalize(text)
            if (c in 'A'..'Z') hasUpper = true
        }
        if (!hasUpper) return text
        val out = CharArray(text.length)
        for (i in text.indices) {
            val c = text[i]
            out[i] = if (c in 'A'..'Z') (c.code + 32).toChar() else c
        }
        return String(out)
    }

    fun matches(name: String, query: String): Boolean {
        val q = normalizeFast(query.trim())
        if (q.isEmpty()) return false
        return normalizeFast(name).contains(q)
    }
}
