package com.anurag.dastavez.model;

import com.google.ai.edge.litertlm.Backend;
import com.google.ai.edge.litertlm.EmbeddingEngine;
import com.google.ai.edge.litertlm.EmbeddingEngineConfig;
import com.google.ai.edge.litertlm.EmbeddingOptions;
import com.google.ai.edge.litertlm.InputData;
import java.util.Collections;

/**
 * ADAPTER around Google's LiteRT-LM library. This is Java on purpose: the library is built with a newer
 * Kotlin version than this app, and Java can use it without a version conflict. Keep its types in this file.
 */
final class GemmaEngine implements AutoCloseable {
    private static final int MAX_TOKENS = 1024;
    private static final int OUTPUT_SIZE = 256;

    private final Object engine;

    /** Loads the model, which can take several seconds. Never call this on the main thread. */
    GemmaEngine(String modelPath, String cacheDir) {
        EmbeddingEngine created = new EmbeddingEngine(
                new EmbeddingEngineConfig(modelPath, new Backend.CPU(), null, null, cacheDir, null, MAX_TOKENS));
        created.initialize();
        engine = created;
    }

    float[] embed(String text) {
        return ((EmbeddingEngine) engine)
                .computeEmbedding(Collections.singletonList(new InputData.Text(text)), new EmbeddingOptions(true, null, OUTPUT_SIZE))
                .getEmbedding();
    }

    @Override
    public void close() {
        ((EmbeddingEngine) engine).close();
    }
}
