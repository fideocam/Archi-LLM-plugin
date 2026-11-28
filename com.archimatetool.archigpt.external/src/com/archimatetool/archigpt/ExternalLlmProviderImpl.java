package com.archimatetool.archigpt;

/** Found by {@link ExternalLlm} via reflection; backed by {@link ExternalLlmPreferences} and {@link LlmClientFactory}. */
public class ExternalLlmProviderImpl implements ExternalLlmProvider {

    @Override
    public boolean isExternalSelected() {
        return !ExternalLlmPreferences.isOllama();
    }

    @Override
    public String displayName() {
        return ExternalLlmPreferences.providerDisplayName();
    }

    @Override
    public String model() {
        return ExternalLlmPreferences.getModel();
    }

    @Override
    public int estimatedContextTokens() {
        return ExternalLlmPreferences.getEstimatedContextTokens();
    }

    @Override
    public int maxOutputTokens() {
        return ExternalLlmPreferences.getMaxOutputTokens();
    }

    @Override
    public void validateConfiguration() {
        LlmClientFactory.validateConfiguration();
    }

    @Override
    public LLMClient createClient() {
        return LlmClientFactory.createClient();
    }
}
