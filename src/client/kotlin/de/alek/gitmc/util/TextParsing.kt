package de.alek.gitmc.util

object TextParsing {
    fun parseCsv(text: String): List<String> =
        text.split(',').map { it.trim() }.filter { it.isNotEmpty() }
}
