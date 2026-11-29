package com.wordguessing.game

/**
 * Shared content guard for words entered or selected for gameplay.
 * Matching is token-based so ordinary words containing a blocked
 * sequence as part of a larger word are not rejected accidentally.
 */
object WordSafety {

    private val blockedWords = setOf(
        "SEX",
        "SEXY",
        "FUCK",
        "FUCKS",
        "FUCKED",
        "FUCKER",
        "FUCKERS",
        "FUCKING",
        "MOTHERFUCKER",
        "MOTHERFUCKERS",
        "SHIT",
        "SHITS",
        "SHITTY",
        "SHITHEAD",
        "BULLSHIT",
        "BITCH",
        "BITCHES",
        "ASS",
        "ASSHOLE",
        "ASSHOLES",
        "DUMBASS",
        "JACKASS",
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
        "PISS",
        "PISSED",
        "PISSER",
        "TITS",
        "BOOBS",
        "PENIS",
        "VAGINA",
        "BLOWJOB",
        "HANDJOB",
        "MASTURBATION",
        "PORNO",
        "PORN"
    )

    fun isValidPlayerName(value: String): Boolean {
        return value.matches(Regex("[a-z0-9]{1,7}")) && isAllowedWord(value)
    }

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
            .map { it.value.replace(Regex("""(.)\1+"""), "$1") }
            .toList()

        if (tokens.isEmpty()) return false

        if (tokens.any { it in blockedWords }) return false

        // Also catch simple attempts to disguise a blocked word with
        // spaces or punctuation, without matching inside normal words.
        val compact = tokens.joinToString("")
        return compact !in blockedWords
    }
}
