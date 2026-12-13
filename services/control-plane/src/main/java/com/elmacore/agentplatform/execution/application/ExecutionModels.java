package com.elmacore.agentplatform.execution.application;

/** Explicit reviewed identities; model output cannot introduce a new provider. */
public final class ExecutionModels {
    public static final String GEMINI = "gemini-3.1-flash-lite";
    public static final String OLLAMA = "ollama:qwen3:8b";
    private ExecutionModels() {}
    public static boolean supported(String model) {
        return ExecutionRuntime.MODEL.equals(model) || OLLAMA.equals(model) || GEMINI.equals(model);
    }
    public static String configured(String provider, String localModel) {
        if ("gemini".equals(provider)) return GEMINI;
        if ("openai".equals(provider)) return ExecutionRuntime.MODEL;
        if ("ollama".equals(provider) && "qwen3:8b".equals(localModel)) return OLLAMA;
        throw new IllegalArgumentException("Unsupported execution provider/model");
    }
}
