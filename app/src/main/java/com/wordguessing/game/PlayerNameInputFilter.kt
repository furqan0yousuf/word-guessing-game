package com.wordguessing.game

import android.text.InputFilter
import android.text.Spanned

/**
 * Allows only lowercase letters and digits, with a maximum of 7 characters.
 * Uppercase letters typed or pasted are converted to lowercase.
 */
class PlayerNameInputFilter : InputFilter {
    override fun filter(
        source: CharSequence,
        start: Int,
        end: Int,
        dest: Spanned,
        dstart: Int,
        dend: Int
    ): CharSequence? {
        if (start == end) return null

        val available = 7 - (dest.length - (dend - dstart))
        if (available <= 0) return ""

        val accepted = StringBuilder()
        for (index in start until end) {
            val character = source[index]
            val normalized = when (character) {
                in 'A'..'Z' -> character.lowercaseChar()
                in 'a'..'z', in '0'..'9' -> character
                else -> null
            }
            if (normalized != null && accepted.length < available) {
                accepted.append(normalized)
            }
        }

        val original = source.subSequence(start, end).toString()
        return if (accepted.toString() == original) null else accepted.toString()
    }
}
