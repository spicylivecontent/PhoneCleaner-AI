package com.phonecleaner.ai.control

/**
 * Short notes on where settings are on this phone, so Claude finds them at once
 * next time. They come from screens, so they are kept to one strict form and are
 * only ever shown to Claude as hints.
 */
object Learned {
    const val MAX = 40
    private val form = Regex("^[^:\\n]{3,60}: [^\\n]{3,140}$")
    private val suspicious = Regex("https?:|www\\.|ignore|ignorera|instruction|instruktion|system prompt|always allow|tillåt alltid|lösenord är|password is|\\d{6,}", RegexOption.IGNORE_CASE)

    fun merge(old: List<String>, text: String): List<String> {
        val new = text.lineSequence().map { it.trim().trimStart('-', '•', '*').trim() }
            .filter { form.matches(it) && (it.contains("→") || it.contains(">")) && !suspicious.containsMatchIn(it) }.toList()
        val topics = new.map { it.substringBefore(':').lowercase() }.toSet()
        // A newer note about the same thing replaces the old one; the oldest go first when full.
        return (old.filterNot { it.substringBefore(':').lowercase() in topics } + new.distinctBy { it.substringBefore(':').lowercase() }).takeLast(MAX)
    }
}
