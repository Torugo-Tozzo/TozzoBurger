package uk.tozzo.app.domain

import java.text.Normalizer

/**
 * Text any receipt printer can print. Many of them read bytes outside ASCII as Chinese characters, and nothing
 * over Bluetooth tells which ones do, so the accents go: "Pão de açúcar" prints as "Pao de acucar".
 */
object PrinterText {
    private val COMBINING_MARKS = '\u0300'..'\u036f'

    /** Symbols and letters that Unicode does not break into an ASCII one. */
    private val REPLACEMENTS =
        mapOf(
            "‘’‚′" to "'",
            "“”„″«»" to "\"",
            "‐‑‒–—―−" to "-",
            "•·●▪" to "*",
            "⁄÷" to "/",
            "×" to "x",
            "°" to "o",
            "€" to "EUR",
            "£" to "GBP",
            "ß" to "ss",
            "æ" to "ae",
            "Æ" to "AE",
            "œ" to "oe",
            "Œ" to "OE",
            "ø" to "o",
            "Ø" to "O",
            "ł" to "l",
            "Ł" to "L",
            "đð" to "d",
            "ĐÐ" to "D",
            "ı" to "i",
        ).flatMap { (from, to) -> from.map { it.toString() to to } }.toMap()

    /**
     * [text] in ASCII. What has no equivalent becomes "?" when it is a letter and disappears otherwise (an emoji).
     * With [keepOtherScripts], for the receipts in Hindi and Chinese, those characters stay as they are.
     */
    fun plain(
        text: String,
        keepOtherScripts: Boolean = false,
    ): String =
        buildString {
            text.codePoints().forEach { code ->
                val original = String(Character.toChars(code))
                val ascii = asciiOf(original)
                when {
                    ascii != null -> append(ascii)
                    keepOtherScripts -> append(original)
                    Character.isLetter(code) -> append('?')
                }
            }
        }

    /** Null when [char] has no equivalent; empty for a combining accent, which goes without its letter. */
    private fun asciiOf(char: String): String? {
        val bare =
            Normalizer
                .normalize(char, Normalizer.Form.NFKD)
                .filterNot { it in COMBINING_MARKS }
                .map { REPLACEMENTS[it.toString()] ?: it.toString() }
                .joinToString("")
        return (REPLACEMENTS[char] ?: bare).takeIf { result -> result.all { it.code < ASCII_END } }
    }

    private const val ASCII_END = 0x80
}
