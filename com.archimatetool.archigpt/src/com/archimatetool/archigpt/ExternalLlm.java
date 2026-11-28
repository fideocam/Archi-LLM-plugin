package com.archimatetool.archigpt;

/**
 * Looks up the optional external-LLM support. In the local-only build the fragment is absent, so
 * {@link #isAvailable()} is false and every call behaves as "Ollama only".
 */
@SuppressWarnings("nls")
public final class ExternalLlm {

    private static final String IMPL_CLASS = "com.archimatetool.archigpt.ExternalLlmProviderImpl";
    private static final ExternalLlmProvider PROVIDER = load();

    private ExternalLlm() {}

    private static ExternalLlmProvider load() {
        try {
            Class<?> c = Class.forName(IMPL_CLASS, true, ExternalLlm.class.getClassLoader());
            return (ExternalLlmProvider) c.getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException | LinkageError e) {
            return null;
        }
    }

    /** True when the external-LLM fragment is installed. */
    public static boolean isAvailable() {
        return PROVIDER != null;
    }

    public static boolean isExternalSelected() {
        return PROVIDER != null && PROVIDER.isExternalSelected();
    }

    public static String displayName() {
        return PROVIDER != null && PROVIDER.isExternalSelected() ? PROVIDER.displayName() : "Ollama (local)";
    }

    public static String model() {
        return PROVIDER != null ? PROVIDER.model() : OllamaClient.DEFAULT_MODEL;
    }

    public static int estimatedContextTokens() {
        return PROVIDER != null ? PROVIDER.estimatedContextTokens() : 0;
    }

    public static int maxOutputTokens() {
        return PROVIDER != null ? PROVIDER.maxOutputTokens() : 0;
    }

    /** No-op when Ollama is in use. */
    public static void validateConfiguration() {
        if (PROVIDER != null && PROVIDER.isExternalSelected()) {
            PROVIDER.validateConfiguration();
        }
    }

    /** Client for the selected external provider; only call when {@link #isExternalSelected()} is true. */
    public static LLMClient createClient() {
        if (PROVIDER == null) {
            throw new IllegalStateException("External LLM support is not installed.");
        }
        return PROVIDER.createClient();
    }
}
