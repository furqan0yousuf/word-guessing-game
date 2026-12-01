package com.wordguessing.game

import android.content.Context
import java.text.Normalizer
import java.util.Locale

/**
 * Offline English spelling check backed by the bundled SCOWL word list.
 * Every word in a multi-word phrase must be present in the dictionary.
 */
object EnglishDictionary {

    @Volatile
    private var cachedWords: Set<String>? = null

    fun isValidWord(context: Context, value: String): Boolean {
        val tokens = Regex("[\\p{L}]+")
            .findAll(value)
            .map { normalize(it.value) }
            .filter { it.isNotEmpty() }
            .toList()

        if (tokens.isEmpty()) return false

        val dictionary = getWords(context.applicationContext)
        return tokens.all { it in dictionary }
    }

    private fun getWords(context: Context): Set<String> {
        cachedWords?.let { return it }

        return synchronized(this) {
            cachedWords ?: context.assets.open("english_words.txt").bufferedReader().useLines { lines ->
                lines.map { normalize(it.trim()) }
                    .filter { it.isNotEmpty() }
                    .toSet()
            }.also { cachedWords = it }
        }
    }

    private fun normalize(value: String): String {
        return Normalizer.normalize(value.lowercase(Locale.US), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
    }
}
