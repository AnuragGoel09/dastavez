package com.anurag.dastavez.core.ai

/** A provider-neutral request. No vendor-specific field belongs here. */
data class AiRequest(
    val system: String,
    val prompt: String,
    val maxOutputTokens: Int = 2048,
)

class AiException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * STRATEGY: everything the app needs from any AI vendor.
 * Prompts and answer parsing live outside providers, so a provider only does transport.
 */
interface AiProvider {
    /** Returns the model's text, or throws [AiException]. */
    suspend fun generate(request: AiRequest): String
}

data class AiConfig(
    val apiKey: String,
    val model: String,
    val baseUrl: String,
)

/** FACTORY: describes a vendor to the settings screen and builds its [AiProvider]. */
interface AiProviderFactory {
    val id: String
    val displayName: String
    val defaultModel: String
    val defaultBaseUrl: String
    fun create(config: AiConfig, http: HttpClient): AiProvider
}

/** REGISTRY: the single place that knows which vendors exist. */
class AiProviderRegistry(
    private val http: HttpClient,
    val factories: List<AiProviderFactory> = listOf(
        GeminiProviderFactory,
        OpenAiCompatibleProviderFactory,
        // Add a new vendor here.
    ),
) {
    init {
        require(factories.map { it.id }.toSet().size == factories.size) { "Provider ids must be unique" }
    }

    fun find(id: String): AiProviderFactory? = factories.firstOrNull { it.id == id }

    /** Returns null when AI is off or not fully set up. Every provider is wrapped with redaction. */
    fun create(id: String, config: AiConfig): AiProvider? {
        val factory = find(id) ?: return null
        if (config.apiKey.isBlank() || config.model.isBlank()) return null
        if (!config.baseUrl.startsWith("https://")) return null
        return RedactingAiProvider(factory.create(config, http))
    }
}
