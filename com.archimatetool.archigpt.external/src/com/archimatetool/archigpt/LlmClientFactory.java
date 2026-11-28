package com.archimatetool.archigpt;

/**
 * Builds the configured external {@link LLMClient} from {@link ExternalLlmPreferences}.
 */
@SuppressWarnings("nls")
public final class LlmClientFactory {

    private LlmClientFactory() {}

    /** Client for the selected external provider. For Ollama the view builds its own client from the Settings tab. */
    public static LLMClient createClient() {
        return createClientForTesting(
                ExternalLlmPreferences.getProvider(),
                ExternalLlmPreferences.getBaseUrl(),
                ExternalLlmPreferences.getModel(),
                ExternalLlmPreferences.getApiKey());
    }

    /**
     * Same client wiring as {@link #createClient()} but with explicit parameters (for unit tests; same package).
     */
    static LLMClient createClientForTesting(String provider, String baseUrl, String model, String apiKey) {
        String p = provider != null ? provider : ExternalLlmPreferences.PROVIDER_OLLAMA;
        String base = baseUrl != null ? baseUrl : "";
        String m = model != null ? model : "";
        String key = apiKey != null ? apiKey : "";
        switch (p) {
            case ExternalLlmPreferences.PROVIDER_OPENAI:
            case ExternalLlmPreferences.PROVIDER_CUSTOM:
                return new OpenAICompatibleClient(base, m, key, false);
            case ExternalLlmPreferences.PROVIDER_AZURE_OPENAI:
                return new OpenAICompatibleClient(base, m, key, true);
            case ExternalLlmPreferences.PROVIDER_ANTHROPIC:
                return new AnthropicMessagesClient(base, m, key);
            case ExternalLlmPreferences.PROVIDER_GOOGLE:
                return new GeminiClient(base, m, key);
            case ExternalLlmPreferences.PROVIDER_OLLAMA:
            default:
                return new OllamaClient(base, m);
        }
    }

    /**
     * @throws IllegalArgumentException if required fields are missing for the selected provider
     */
    public static void validateConfiguration() {
        if (ExternalLlmPreferences.isOllama()) {
            return;
        }
        validateInputs(
                ExternalLlmPreferences.getProvider(),
                ExternalLlmPreferences.getBaseUrl(),
                ExternalLlmPreferences.getModel(),
                ExternalLlmPreferences.getApiKey());
    }

    /**
     * Same rules as {@link #validateConfiguration()} using explicit values (for unit tests).
     */
    static void validateInputs(String provider, String baseUrl, String model, String apiKey) {
        String p = provider != null ? provider : ExternalLlmPreferences.PROVIDER_OLLAMA;
        String base = baseUrl != null ? baseUrl : "";
        String m = model != null ? model : "";
        String key = apiKey != null ? apiKey : "";
        if (!ExternalLlmPreferences.PROVIDER_OLLAMA.equals(p)) {
            if (base.trim().isEmpty()) {
                throw new IllegalArgumentException("Base URL is required for " + ExternalLlmPreferences.providerDisplayName(p) + ".");
            }
            String bt = base.trim().toLowerCase();
            if (!bt.startsWith("https://") && !isLocalhostHttp(bt)) {
                throw new IllegalArgumentException("External LLM base URL must use https:// (or http://localhost for development).");
            }
            if (ExternalLlmPreferences.requiresApiKey(p) && key.trim().isEmpty()) {
                throw new IllegalArgumentException("API key is required for " + ExternalLlmPreferences.providerDisplayName(p)
                        + ". Set it in Window → Preferences → ArchiGPT.");
            }
        }
        if (m.trim().isEmpty()) {
            throw new IllegalArgumentException("Model name is required. Set it in Window → Preferences → ArchiGPT.");
        }
        if (ExternalLlmPreferences.PROVIDER_AZURE_OPENAI.equals(p)) {
            if (!base.contains("chat/completions")) {
                throw new IllegalArgumentException("Azure OpenAI: set Base URL to the full chat completions URL "
                        + "(…/deployments/DEPLOYMENT_NAME/chat/completions?api-version=…).");
            }
        }
    }

    private static boolean isLocalhostHttp(String baseTrimmedLower) {
        return baseTrimmedLower.startsWith("http://localhost") || baseTrimmedLower.startsWith("http://127.0.0.1");
    }
}
