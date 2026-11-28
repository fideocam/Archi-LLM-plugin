/**
 * Eclipse preference keys for ArchiGPT: Ollama server URL and context size, plus optional external LLM providers.
 * API keys and other values are stored in the workspace preference node — never committed to the repo.
 */
package com.archimatetool.archigpt;

import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.osgi.service.prefs.BackingStoreException;

@SuppressWarnings("nls")
public final class ArchiGPTPreferences {

    public static final String QUALIFIER = "com.archimatetool.archigpt";

    public static final String P_BASE_URL = "ollama.baseUrl";

    public static final String P_USE_MODEL_MAX_CTX = "ollama.useModelMaxCtx";

    public static final String P_NUM_CTX = "ollama.numCtx";

    // External LLM providers (Ollama keeps its own settings above; the view's Settings tab still drives Ollama).
    public static final String P_PROVIDER = "llm.provider";
    public static final String P_API_KEY = "llm.apiKey";
    /** Base URL for external providers only (Ollama uses {@link #P_BASE_URL}). */
    public static final String P_PROVIDER_BASE_URL = "llm.baseUrl";
    public static final String P_PROVIDER_MODEL = "llm.model";
    public static final String P_MAX_OUTPUT_TOKENS = "llm.maxOutputTokens";
    /** Rough input token budget for XML when the provider has no /api/show (external providers only). */
    public static final String P_ESTIMATED_CONTEXT_TOKENS = "llm.estimatedContextTokens";

    public static final String PROVIDER_OLLAMA = "ollama";
    public static final String PROVIDER_OPENAI = "openai";
    public static final String PROVIDER_AZURE_OPENAI = "azure_openai";
    public static final String PROVIDER_ANTHROPIC = "anthropic";
    public static final String PROVIDER_GOOGLE = "google";
    public static final String PROVIDER_CUSTOM = "custom";

    private static final String DEF_OPENAI_URL = "https://api.openai.com/v1";
    private static final String DEF_OPENAI_MODEL = "gpt-4o";
    private static final String DEF_ANTHROPIC_URL = "https://api.anthropic.com/v1";
    private static final String DEF_ANTHROPIC_MODEL = "claude-sonnet-4-20250514";
    private static final String DEF_GOOGLE_URL = "https://generativelanguage.googleapis.com/v1beta";
    private static final String DEF_GOOGLE_MODEL = "gemini-2.0-flash";

    private ArchiGPTPreferences() {}

    public static IEclipsePreferences node() {
        return InstanceScope.INSTANCE.getNode(QUALIFIER);
    }

    public static void flush() throws BackingStoreException {
        node().flush();
    }

    /**
     * Stored base URL from the preference store (may be blank). Does not apply the JVM override.
     */
    public static String getStoredBaseUrl() {
        return node().get(P_BASE_URL, "");
    }

    /**
     * Ollama API base URL in effect: {@code -Darchigpt.ollamaBaseUrl} wins, then the preference store,
     * then {@link OllamaClient#DEFAULT_BASE_URL}. Always normalized.
     */
    public static String getBaseUrl() {
        return LlmContextConfig.resolveOllamaBaseUrl(getStoredBaseUrl());
    }

    public static void setBaseUrl(String url) throws BackingStoreException {
        node().put(P_BASE_URL, LlmContextConfig.normalizeOllamaBaseUrl(url));
        flush();
    }

    /**
     * When true, requests use the model's reported maximum context from {@code /api/show}
     * instead of the 32k default cap.
     */
    public static boolean isUseModelMaxCtx() {
        return node().getBoolean(P_USE_MODEL_MAX_CTX, false);
    }

    public static void setUseModelMaxCtx(boolean useMax) throws BackingStoreException {
        node().putBoolean(P_USE_MODEL_MAX_CTX, useMax);
        flush();
    }

    /**
     * Custom {@code num_ctx} when {@link #isUseModelMaxCtx()} is false.
     */
    public static int getNumCtx() {
        int v = node().getInt(P_NUM_CTX, LlmContextConfig.DEFAULT_OLLAMA_REPORTED_CTX_CAP);
        if (v < LlmContextConfig.OLLAMA_NUM_CTX_MIN) {
            return LlmContextConfig.DEFAULT_OLLAMA_REPORTED_CTX_CAP;
        }
        return Math.min(v, LlmContextConfig.OLLAMA_NUM_CTX_MAX);
    }

    public static void setNumCtx(int tokens) throws BackingStoreException {
        int v = Math.max(LlmContextConfig.OLLAMA_NUM_CTX_MIN, Math.min(tokens, LlmContextConfig.OLLAMA_NUM_CTX_MAX));
        node().putInt(P_NUM_CTX, v);
        flush();
    }

    public static String getProvider() {
        return node().get(P_PROVIDER, PROVIDER_OLLAMA);
    }

    public static boolean isOllama() {
        return PROVIDER_OLLAMA.equals(getProvider());
    }

    public static String getApiKey() {
        return node().get(P_API_KEY, "");
    }

    /** Default base URL for an external provider ("" when the user must supply one, or for Ollama). */
    public static String defaultProviderBaseUrl(String provider) {
        switch (provider != null ? provider : PROVIDER_OLLAMA) {
            case PROVIDER_OPENAI:
            case PROVIDER_CUSTOM:
                return DEF_OPENAI_URL;
            case PROVIDER_ANTHROPIC:
                return DEF_ANTHROPIC_URL;
            case PROVIDER_GOOGLE:
                return DEF_GOOGLE_URL;
            default:
                return "";
        }
    }

    public static String defaultProviderModel(String provider) {
        switch (provider != null ? provider : PROVIDER_OLLAMA) {
            case PROVIDER_OPENAI:
            case PROVIDER_CUSTOM:
                return DEF_OPENAI_MODEL;
            case PROVIDER_ANTHROPIC:
                return DEF_ANTHROPIC_MODEL;
            case PROVIDER_GOOGLE:
                return DEF_GOOGLE_MODEL;
            default:
                return "";
        }
    }

    /** Base URL for the selected external provider (not the Ollama URL; see {@link #getBaseUrl()}). */
    public static String getProviderBaseUrl() {
        return node().get(P_PROVIDER_BASE_URL, defaultProviderBaseUrl(getProvider()));
    }

    /** Model for the selected external provider (Ollama's model is chosen on the view's Settings tab). */
    public static String getProviderModel() {
        return node().get(P_PROVIDER_MODEL, defaultProviderModel(getProvider()));
    }

    public static int getMaxOutputTokens() {
        return parseInt(node().get(P_MAX_OUTPUT_TOKENS, "16384"), 16384, 1, 200_000);
    }

    public static int getEstimatedContextTokens() {
        return parseInt(node().get(P_ESTIMATED_CONTEXT_TOKENS, "200000"), 200_000, 4096, LlmContextConfig.OLLAMA_NUM_CTX_MAX);
    }

    private static int parseInt(String raw, int def, int min, int max) {
        try {
            int v = Integer.parseInt(raw.trim());
            return Math.max(min, Math.min(max, v));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public static boolean requiresApiKey(String provider) {
        return provider != null && !PROVIDER_OLLAMA.equals(provider);
    }

    public static String providerDisplayName() {
        return providerDisplayName(getProvider());
    }

    public static String providerDisplayName(String provider) {
        switch (provider != null ? provider : PROVIDER_OLLAMA) {
            case PROVIDER_OPENAI:
                return "OpenAI";
            case PROVIDER_AZURE_OPENAI:
                return "Azure OpenAI";
            case PROVIDER_ANTHROPIC:
                return "Anthropic";
            case PROVIDER_GOOGLE:
                return "Google Gemini";
            case PROVIDER_CUSTOM:
                return "Custom (OpenAI-compatible)";
            default:
                return "Ollama (local)";
        }
    }
}
