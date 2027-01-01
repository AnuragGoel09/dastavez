package com.anurag.dastavez.core.ai

/** Cloudflare Workers AI. It speaks the OpenAI format, so only its address, its default model and its token limit differ. */
object CloudflareProviderFactory : AiProviderFactory {
    override val id = "cloudflare"
    override val displayName = "Cloudflare Workers AI"
    override val defaultModel = "@cf/google/gemma-4-26b-a4b-it"
    override val defaultBaseUrl = "https://api.cloudflare.com/client/v4/accounts/${AiProviderFactory.ACCOUNT}/ai/v1"
    override val modelHint = "Free plan: $defaultModel or @cf/openai/gpt-oss-20b. DeepSeek V4 models need a paid plan."

    // Without a limit, Cloudflare may cut answers short.
    override fun create(config: AiConfig, http: HttpClient): AiProvider =
        OpenAiCompatibleProvider(config, http, name = "Cloudflare", limitField = "max_completion_tokens")
}
