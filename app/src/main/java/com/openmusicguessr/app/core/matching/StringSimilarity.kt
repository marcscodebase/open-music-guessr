package com.openmusicguessr.app.core.matching

/** Jaro-Winkler similarity in 0..1, used for title and artist comparison. */
object StringSimilarity {

    fun jaroWinkler(left: String, right: String): Double {
        if (left == right) return 1.0
        if (left.isEmpty() || right.isEmpty()) return 0.0

        val jaro = jaro(left, right)
        if (jaro < 0.7) return jaro

        var prefixLength = 0
        val maxPrefix = minOf(4, left.length, right.length)
        while (prefixLength < maxPrefix && left[prefixLength] == right[prefixLength]) {
            prefixLength++
        }
        return jaro + prefixLength * 0.1 * (1.0 - jaro)
    }

    private fun jaro(left: String, right: String): Double {
        val leftLength = left.length
        val rightLength = right.length
        val matchDistance = maxOf(leftLength, rightLength) / 2 - 1
        if (matchDistance < 0) {
            return if (left == right) 1.0 else 0.0
        }

        val leftMatches = BooleanArray(leftLength)
        val rightMatches = BooleanArray(rightLength)
        var matches = 0

        for (i in 0 until leftLength) {
            val start = maxOf(0, i - matchDistance)
            val end = minOf(i + matchDistance + 1, rightLength)
            for (j in start until end) {
                if (rightMatches[j] || left[i] != right[j]) continue
                leftMatches[i] = true
                rightMatches[j] = true
                matches++
                break
            }
        }
        if (matches == 0) return 0.0

        var transpositions = 0
        var k = 0
        for (i in 0 until leftLength) {
            if (!leftMatches[i]) continue
            while (!rightMatches[k]) k++
            if (left[i] != right[k]) transpositions++
            k++
        }
        val halfTranspositions = transpositions / 2.0
        return (
            matches.toDouble() / leftLength +
                matches.toDouble() / rightLength +
                (matches - halfTranspositions) / matches
            ) / 3.0
    }
}
