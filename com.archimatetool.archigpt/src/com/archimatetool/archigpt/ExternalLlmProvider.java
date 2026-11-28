package com.archimatetool.archigpt;

/**
 * Contract between the local (Ollama) plugin and the optional external-LLM fragment
 * ({@code com.archimatetool.archigpt.external}). The core plugin has no cloud code; when the fragment is
 * installed it supplies {@code com.archimatetool.archigpt.ExternalLlmProviderImpl}, found by {@link ExternalLlm}.
 */
public interface ExternalLlmProvider {

    /** True when the user picked a non-Ollama provider in Window → Preferences → ArchiGPT → LLM provider. */
    boolean isExternalSelected();

    String displayName();

    String model();

    /** Rough input token budget for sizing the model XML (external providers have no /api/show). */
    int estimatedContextTokens();

    int maxOutputTokens();

    /** @throws IllegalArgumentException if the selected provider is not fully configured */
    void validateConfiguration();

    LLMClient createClient();
}
