package ru.vladimir.shlagbaum

internal object DialNumber {
    const val MAX_INPUT_LENGTH = 64

    fun normalize(input: String): String? {
        if (input.length > MAX_INPUT_LENGTH) return null
        if (input.any { it !in '0'..'9' && it !in "+().- \u00A0\u202F" }) return null
        val normalized = input.filter { it in '0'..'9' || it == '+' }
        val digits = normalized.removePrefix("+")
        return normalized.takeIf { digits.length in 3..20 && digits.all { it in '0'..'9' } }
    }
}
