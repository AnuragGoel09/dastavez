package com.anurag.dastavez.model

import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/**
 * ADAPTER around Google's LiteRT-LM library, version 0.20.1.
 *
 * The library is built with Kotlin 2.4 for Java 25, and this app's compiler can read neither. So the library is
 * only packed into the app (runtimeOnly) and called by name here. Nothing else in the app knows about it.
 * If a later version changes these names, [MeaningModel] turns the model off instead of crashing.
 */
internal class GemmaEngine(modelPath: String, cacheDirectory: String) : AutoCloseable {
    private val engine: Any
    private val compute: Method
    private val options: Any

    /** Loads the model, which can take several seconds. Never create this on the main thread. */
    init {
        val int = Int::class.javaObjectType
        val boolean = Boolean::class.javaObjectType
        val backend = type("Backend")
        val config = type("EmbeddingEngineConfig")
        val optionsType = type("EmbeddingOptions")
        engine = unwrap {
            val cpu = type("Backend\$CPU").getConstructor().newInstance()
            val settings = config
                .getConstructor(String::class.java, backend, backend, backend, String::class.java, int, int)
                .newInstance(modelPath, cpu, null, null, cacheDirectory, null, MAX_TOKENS)
            type("EmbeddingEngine").getConstructor(config).newInstance(settings)
        }
        options = unwrap { optionsType.getConstructor(boolean, boolean, int).newInstance(true, null, OUTPUT_SIZE) }
        compute = engine.javaClass.getMethod("computeEmbedding", List::class.java, optionsType)
        unwrap { engine.javaClass.getMethod("initialize").invoke(engine) }
    }

    fun embed(text: String): FloatArray = unwrap {
        val input = type("InputData\$Text").getConstructor(String::class.java).newInstance(text)
        val response = compute.invoke(engine, listOf(input), options)
        response.javaClass.getMethod("getEmbedding").invoke(response) as FloatArray
    }

    override fun close() {
        unwrap { engine.javaClass.getMethod("close").invoke(engine) }
    }

    private fun type(name: String): Class<*> = Class.forName("com.google.ai.edge.litertlm.$name")

    /** Reports the library's own error instead of the wrapper that a call by name puts around it. */
    private fun <T> unwrap(block: () -> T): T = try {
        block()
    } catch (e: InvocationTargetException) {
        throw e.targetException
    }

    private companion object {
        const val MAX_TOKENS = 1024
        const val OUTPUT_SIZE = 256
    }
}
