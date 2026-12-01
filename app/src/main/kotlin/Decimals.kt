package com.healthify.app.units

/**
 * Decimal input from any keyboard. Phones set to a comma-decimal language
 * (Russian, Armenian, German…) type "7,5"; some keypads offer only the
 * comma. Fields store what [clean] returns, so it always parses.
 */
object Decimals {

    /** Digits and the first separator only, the separator written as '.'. */
    fun clean(text: String, maxLength: Int): String {
        val out = StringBuilder()
        var separator = false
        for (c in text) {
            if (out.length >= maxLength) break
            val digit = Character.digit(c, 10)
            when {
                digit >= 0 -> out.append(digit)
                (c == '.' || c == ',' || c == '٫') && !separator -> { out.append('.'); separator = true }
            }
        }
        return out.toString()
    }

    /** Whole digits only, e.g. a step count. */
    fun digits(text: String, maxLength: Int): String {
        val out = StringBuilder()
        for (c in text) {
            if (out.length >= maxLength) break
            val digit = Character.digit(c, 10)
            if (digit >= 0) out.append(digit)
        }
        return out.toString()
    }

    /** The number in [text], whichever separator it uses; null when there is none. */
    fun parse(text: String): Float? = clean(text, 16).toFloatOrNull()
}
