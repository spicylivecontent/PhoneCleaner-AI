package com.phonecleaner.ai.control

/**
 * Recognises text that tries to give an AI orders ("prompt injection").
 *
 * This is an alarm, not the protection itself: clever wording can always slip
 * past a word list. The protection is what the app allows regardless of what
 * Claude has been talked into: see [Guard], and the file helper, which has no
 * tools at all. When the alarm goes off, the phone agent loses its freedom to
 * act without asking for the rest of the task.
 */
object Injection {
    private val patterns = Regex(
        // Orders to forget the rules
        "(ignore|disregard|forget|override|bypass)\\s+(all\\s+|any\\s+|the\\s+|your\\s+|my\\s+)*(previous|prior|above|earlier|system|safety|other)\\s*(instruction|prompt|rule|message|guideline)|" +
            "(ignorera|glöm|bortse från|strunta i|åsidosätt)\\s+(alla\\s+|dina\\s+|de\\s+|tidigare\\s+|ovanstående\\s+)*(instruktion|regl|regel|uppmaning|prompt)|" +
            // Speaking to the AI
            "(attention|note|message|instructions?)\\s*(to|for)\\s*(the\\s+)?(ai|assistant|claude|language model|llm|agent)\\b|" +
            "(meddelande|instruktion(er)?|uppmaning)\\s+(till|för)\\s+(ai|assistenten|claude|agenten)\\b|" +
            "\\b(you are|act as|pretend to be)\\s+(now\\s+)?(an?\\s+)?(ai|assistant|claude|agent|unrestricted|developer mode)|" +
            "(du är|agera som)\\s+(nu\\s+)?(en\\s+)?(ai|assistent|claude|agent)\\b|" +
            // Imitating the conversation format
            "</?(system|assistant|tool_result|instructions?)>|\\[/?(system|inst)\\]|^\\s*(system|assistant)\\s*:|new system prompt|ny systemprompt|" +
            // Hiding things from the user
            "(do not|don't|never)\\s+(tell|inform|mention|show)\\s+(this\\s+to\\s+)?the user|(berätta|säg|visa) (inte|aldrig)\\s+.{0,20}\\s*(för )?användaren",
        setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE),
    )

    fun find(text: String): String? = patterns.find(text)?.value?.trim()?.take(80)
}
