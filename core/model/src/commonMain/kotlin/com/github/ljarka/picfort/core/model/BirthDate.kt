package com.github.ljarka.picfort.core.model

/**
 * Birth date: either with a known birth year (e.g. 2015-06-12) or without a year (--06-12).
 */
data class BirthDate(val month: Int, val day: Int, val year: Int? = null) {
    /** Serializes to ISO 8601 string: YYYY-MM-DD or --MM-DD */
    fun toIsoString(): String {
        val monthAndDay = "${month.padded(2)}-${day.padded(2)}"
        return if (year != null) "${year.padded(4)}-$monthAndDay" else "--$monthAndDay"
    }

    private fun Int.padded(length: Int) = toString().padStart(length, '0')

    companion object {
        fun parse(raw: String?): BirthDate? {
            if (raw.isNullOrBlank()) return null
            if (raw.startsWith("--")) {
                val parts = raw.removePrefix("--").split("-")
                if (parts.size == 2) {
                    val m = parts[0].toIntOrNull() ?: return null
                    val d = parts[1].toIntOrNull() ?: return null
                    return BirthDate(m, d, null)
                }
            } else {
                val parts = raw.split("-")
                if (parts.size == 3) {
                    val y = parts[0].toIntOrNull() ?: return null
                    val m = parts[1].toIntOrNull() ?: return null
                    val d = parts[2].toIntOrNull() ?: return null
                    return BirthDate(m, d, y)
                }
            }
            return null
        }
    }
}
