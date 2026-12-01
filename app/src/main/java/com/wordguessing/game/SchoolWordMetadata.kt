package com.wordguessing.game

/**
 * School tournament metadata. This is intentionally separate from the
 * regular game's Easy / Intermediate / Advanced / Expert settings.
 *
 * Grade suitability means the word is considered appropriate as a challenge
 * for that grade, not that it is part of an official curriculum.
 */
enum class SchoolWordDifficulty {
    EASY,
    MEDIUM,
    EXPERT
}

data class SchoolWordProfile(
    val word: String,
    val category: String,
    val suitableFromGrade: Int,
    val suitableThroughGrade: Int,
    val difficultyByGrade: Map<Int, SchoolWordDifficulty>
) {
    fun isSuitableForGrade(grade: Int): Boolean =
        grade in suitableFromGrade..suitableThroughGrade &&
            difficultyByGrade.containsKey(grade)

    fun difficultyForGrade(grade: Int): SchoolWordDifficulty? =
        if (isSuitableForGrade(grade)) difficultyByGrade[grade] else null
}

object SchoolWordMetadata {

    const val FIRST_GRADE = 1
    const val LAST_GRADE = 12

    private data class GradeRange(
        val first: Int = FIRST_GRADE,
        val last: Int = LAST_GRADE
    )

    /*
     * Explicit examples and exceptions take priority over the estimated
     * starting grade inferred from the existing game difficulty.
     */
    private val baseGradeOverrides = mapOf(
        "APPLE" to 2,
        "COMPUTER" to 4,
        "SKY" to 1
    )

    /*
     * Very familiar/basic words can be excluded from older-grade tournaments.
     * This list is deliberately explicit and can be refined with educators.
     */
    private val difficultyOverrides = mapOf(
        "APPLE" to mapOf(1 to SchoolWordDifficulty.MEDIUM)
    )

    private val suitabilityOverrides = mapOf(
        "SKY" to GradeRange(1, 3),
        "CAT" to GradeRange(1, 3),
        "DOG" to GradeRange(1, 3),
        "COW" to GradeRange(1, 3),
        "PIG" to GradeRange(1, 3),
        "BIRD" to GradeRange(1, 3),
        "FISH" to GradeRange(1, 3),
        "BED" to GradeRange(1, 3),
        "CUP" to GradeRange(1, 3),
        "HAT" to GradeRange(1, 3),
        "BALL" to GradeRange(1, 3),
        "BOOK" to GradeRange(1, 3),
        "PEN" to GradeRange(1, 3),
        "EGG" to GradeRange(1, 3),
        "MILK" to GradeRange(1, 3)
    )

    /**
     * A profile is created for every distinct word in WordBank.
     * Unlisted words receive a provisional grade profile based on their
     * existing game difficulty. Explicit grade/suitability overrides are
     * used for known examples and words that should not appear in older grades.
     */
    val profiles: Map<String, SchoolWordProfile> by lazy {
        WordBank.allWordEntries.associate { entry ->
            val range = suitabilityOverrides[entry.word] ?: GradeRange()
            val baseGrade = baseGradeOverrides[entry.word] ?: when (entry.gameDifficulty) {
                "Easy" -> 2
                "Intermediate" -> 4
                "Advanced" -> 6
                "Expert" -> 8
                else -> 4
            }

            val gradeRatings = (range.first..range.last).associateWith { grade ->
                difficultyOverrides[entry.word]?.get(grade) ?: when {
                    baseGrade - grade >= 3 -> SchoolWordDifficulty.EXPERT
                    baseGrade - grade == 2 -> SchoolWordDifficulty.MEDIUM
                    else -> SchoolWordDifficulty.EASY
                }
            }

            entry.word to SchoolWordProfile(
                word = entry.word,
                category = entry.category,
                suitableFromGrade = range.first,
                suitableThroughGrade = range.last,
                difficultyByGrade = gradeRatings
            )
        }
    }

    fun profileFor(word: String): SchoolWordProfile? =
        profiles[word.trim().uppercase()]

    fun wordsForGrade(
        grade: Int,
        difficulty: SchoolWordDifficulty? = null,
        category: String? = null
    ): List<String> {
        if (grade !in FIRST_GRADE..LAST_GRADE) return emptyList()

        return profiles.values.asSequence()
            .filter { it.isSuitableForGrade(grade) }
            .filter { difficulty == null || it.difficultyForGrade(grade) == difficulty }
            .filter { category == null || it.category == category }
            .map { it.word }
            .sorted()
            .toList()
    }
}
