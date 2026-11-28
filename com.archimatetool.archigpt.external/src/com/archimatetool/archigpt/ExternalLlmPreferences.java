package com.archimatetool.archigpt;

import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.osgi.service.prefs.BackingStoreException;

/**
 * Preference keys and defaults for external LLM providers. Stored in the same node as the core plugin's settings.
 * API keys live in the workspace preference node and are never committed to the repository. Ollama's own
 * URL and context settings stay in {@link ArchiGPTPreferences}.
 */
@SuppressWarnings("nls")
public final class ExternalLlmPreferences {

    public static final String P_PROVIDER = "llm.provider";
    public static final String P_API_KEY = "llm.apiKey";
    public static final String P_BASE_URL = "llm.baseUrl";
    public static final String P_MODEL = "llm.model";
    public static final String P_MAX_OUTPUT_TOKENS = "llm.maxOutputTokens";
    /** Rough input token budget for XML when the provider has no /api/show. */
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

    private ExternalLlmPreferences() {}

    private static IEclipsePreferences node() {
        return ArchiGPTPreferences.node();
    }

    public static void flush() throws BackingStoreException {
        ArchiGPTPreferences.flush();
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

    public static String defaultBaseUrl(String provider) {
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

    public static String defaultModel(String provider) {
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

    public static String getBaseUrl() {
        return node().get(P_BASE_URL, defaultBaseUrl(getProvider()));
    }

    public static String getModel() {
        return node().get(P_MODEL, defaultModel(getProvider()));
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
