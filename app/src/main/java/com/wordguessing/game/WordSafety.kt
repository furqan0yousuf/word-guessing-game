package com.wordguessing.game

/**
 * Shared content guard for words entered or selected for gameplay.
 * Matching is token-based so ordinary words containing a blocked
 * sequence as part of a larger word are not rejected accidentally.
 */
object WordSafety {

    private val blockedWords = setOf(
        "SEX",
        "FUCK",
        "FUCKER",
        "FUCKING",
        "MOTHERFUCKER",
        "SHIT",
        "SHITTY",
        "BULLSHIT",
        "BITCH",
        "BITCHES",
        "ASSHOLE",
        "ASSHOLES",
        "BASTARD",
        "BASTARDS",
        "DICK",
        "DICKS",
        "COCK",
        "COCKS",
        "PUSSY",
        "CUNT",
        "CUNTS",
        "WHORE",
        "WHORES",
        "SLUT",
        "SLUTS",
        "PORNO",
        "PORN"
    )

    fun isAllowedWord(value: String): Boolean {
        val normalized = value.uppercase()
            .replace('0', 'O')
            .replace('1', 'I')
            .replace('3', 'E')
            .replace('4', 'A')
            .replace('5', 'S')
            .replace('7', 'T')

        val tokens = Regex("[A-Z0-9]+")
            .findAll(normalized)
            .map { it.value }
            .toList()

        if (tokens.isEmpty()) return false

        if (tokens.any { it in blockedWords }) return false

        // Also catch simple attempts to disguise a blocked word with
        // spaces or punctuation, without matching inside normal words.
        val compact = tokens.joinToString("")
        return compact !in blockedWords
    }
}
