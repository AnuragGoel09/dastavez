package com.anurag.dastavez.core.ai

/** Decides what may leave the phone. Both checks run before any cloud call. */
object PrivacyPolicy {
    private val identityText = Regex(
        "aadha+r|uidai|unique identification|permanent account number|income tax department|" +
            "driving licen[cs]e|passport|election commission|voter|" +
            "registration certificate|certificate of registration",
        RegexOption.IGNORE_CASE,
    )
    private val identityNumber = Regex("""\b(\d{4}[ -]?\d{4}[ -]?\d{4}|[A-Z]{5}\d{4}[A-Z])\b""")

    /** Identity documents, and documents that quote an Aadhaar or PAN number, stay on the phone. */
    fun mayLeavePhone(text: String): Boolean =
        text.isNotBlank() && !identityText.containsMatchIn(text) && !identityNumber.containsMatchIn(text)
}

object Redactor {
    private val patterns = listOf(
        Regex("""[\w.+-]+@[\w-]+\.[\w.-]+""") to "[EMAIL]",
        Regex("""(?i)\b(d\.?o\.?b\.?|date of birth)\b[^\n\d]{0,10}\d{1,2}[-/. ]\w{2,9}[-/. ]\d{2,4}""") to "[DOB]",
        Regex("""\b[A-Z]{5}\d{4}[A-Z]\b""") to "[ID]",
        Regex("""\b[A-Z]{2}[ -]?\d{1,2}[ -]?[A-Z]{1,3}[ -]?\d{4}\b""") to "[VEHICLE]",
        Regex("""\b[A-Z]{1,4}[ -]?\d{7,}\b""") to "[ID]",
        Regex("""\+?\d(?:[ -]?\d){8,}""") to "[NUMBER]",
    )

    /** Hides the user's own name. Short parts, such as initials, would hide ordinary words too. */
    fun hideName(text: String, name: String): String =
        name.split(Regex("[^\\p{L}]+")).filter { it.length >= 3 }.fold(text) { current, part ->
            Regex("(?<!\\p{L})${Regex.escape(part)}(?!\\p{L})", RegexOption.IGNORE_CASE).replace(current, "[NAME]")
        }

    fun redact(text: String): String =
        patterns.fold(text) { current, (regex, label) -> regex.replace(current, label) }
}

/** DECORATOR: adds redaction to any provider, so a new vendor cannot forget it. */
class RedactingAiProvider(private val delegate: AiProvider) : AiProvider {
    override suspend fun generate(request: AiRequest): String =
        delegate.generate(request.copy(prompt = Redactor.redact(request.prompt)))
}
