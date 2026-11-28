package com.archimatetool.archigpt.preferences;

import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.jface.dialogs.IMessageProvider;
import org.eclipse.jface.preference.PreferencePage;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionAdapter;
import org.eclipse.swt.events.SelectionEvent;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.IWorkbenchPreferencePage;

import com.archimatetool.archigpt.ArchiGPTPreferences;
import com.archimatetool.archigpt.ExternalLlmPreferences;
import com.archimatetool.archigpt.LLMClient;
import com.archimatetool.archigpt.LlmClientFactory;

/**
 * Window → Preferences → ArchiGPT → LLM provider: choose Ollama (local) or an external service.
 * Only present in the build that includes the external-LLM fragment.
 */
@SuppressWarnings("nls")
public class ExternalProviderPreferencePage extends PreferencePage implements IWorkbenchPreferencePage {

    public static final String ID = "com.archimatetool.archigpt.preferences.provider";

    private static final String[][] PROVIDER_CHOICES = {
            { "Ollama (local)", ExternalLlmPreferences.PROVIDER_OLLAMA },
            { "OpenAI", ExternalLlmPreferences.PROVIDER_OPENAI },
            { "Azure OpenAI", ExternalLlmPreferences.PROVIDER_AZURE_OPENAI },
            { "Anthropic", ExternalLlmPreferences.PROVIDER_ANTHROPIC },
            { "Google Gemini", ExternalLlmPreferences.PROVIDER_GOOGLE },
            { "Custom (OpenAI-compatible)", ExternalLlmPreferences.PROVIDER_CUSTOM },
    };

    private Combo providerCombo;
    private Text apiKeyText;
    private Text baseUrlText;
    private Text modelText;
    private Text maxOutTokensText;
    private Text estContextTokensText;

    @Override
    public void init(IWorkbench workbench) {
    }

    @Override
    protected Control createContents(Composite parent) {
        Composite body = new Composite(parent, SWT.NONE);
        body.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        body.setLayout(new GridLayout(2, false));

        new Label(body, SWT.NONE).setText("Provider:");
        providerCombo = new Combo(body, SWT.READ_ONLY);
        for (String[] row : PROVIDER_CHOICES) {
            providerCombo.add(row[0]);
        }
        providerCombo.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        new Label(body, SWT.NONE).setText("API key:");
        apiKeyText = new Text(body, SWT.BORDER | SWT.PASSWORD);
        apiKeyText.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        apiKeyText.setMessage("Not used for Ollama");

        new Label(body, SWT.NONE).setText("Base URL:");
        baseUrlText = new Text(body, SWT.BORDER);
        baseUrlText.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        new Label(body, SWT.NONE).setText("Model / deployment:");
        modelText = new Text(body, SWT.BORDER);
        modelText.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        new Label(body, SWT.NONE).setText("Max output tokens:");
        maxOutTokensText = new Text(body, SWT.BORDER);
        maxOutTokensText.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        new Label(body, SWT.NONE).setText("Estimated input context (tokens, for XML budget):");
        estContextTokensText = new Text(body, SWT.BORDER);
        estContextTokensText.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        Label hint = new Label(body, SWT.WRAP);
        hint.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false, 2, 1));
        hint.setText("Privacy: with an external provider, your prompts and ArchiMate XML are sent to that service. "
                + "Choose Ollama (local) to keep everything on your own network. The Ollama server URL is on the "
                + "parent ArchiGPT page and the Ollama model on the ArchiGPT view's Settings tab.\n\n"
                + "Azure OpenAI: set Base URL to the full chat completions address, including the api-version query parameter. "
                + "Gemini: Base URL is usually https://generativelanguage.googleapis.com/v1beta and the key is a Google AI Studio key.");

        Button test = new Button(body, SWT.PUSH);
        test.setText("Test connection");
        test.setLayoutData(new GridData(SWT.BEGINNING, SWT.CENTER, false, false, 2, 1));
        test.addSelectionListener(new SelectionAdapter() {
            @Override
            public void widgetSelected(SelectionEvent e) {
                runTest();
            }
        });

        loadFromPreferences();
        providerCombo.addSelectionListener(new SelectionAdapter() {
            @Override
            public void widgetSelected(SelectionEvent e) {
                onProviderChanged();
            }
        });
        updateFields();
        return body;
    }

    private void loadFromPreferences() {
        selectProvider(ExternalLlmPreferences.getProvider());
        apiKeyText.setText(ExternalLlmPreferences.getApiKey());
        baseUrlText.setText(ExternalLlmPreferences.getBaseUrl());
        modelText.setText(ExternalLlmPreferences.getModel());
        maxOutTokensText.setText(String.valueOf(ExternalLlmPreferences.getMaxOutputTokens()));
        estContextTokensText.setText(String.valueOf(ExternalLlmPreferences.getEstimatedContextTokens()));
    }

    private void selectProvider(String id) {
        for (int i = 0; i < PROVIDER_CHOICES.length; i++) {
            if (PROVIDER_CHOICES[i][1].equals(id)) {
                providerCombo.select(i);
                return;
            }
        }
        providerCombo.select(0);
    }

    private String selectedProvider() {
        int i = providerCombo.getSelectionIndex();
        return i < 0 || i >= PROVIDER_CHOICES.length ? ExternalLlmPreferences.PROVIDER_OLLAMA : PROVIDER_CHOICES[i][1];
    }

    /** Switching provider fills in that provider's default URL and model. */
    private void onProviderChanged() {
        String p = selectedProvider();
        baseUrlText.setText(ExternalLlmPreferences.defaultBaseUrl(p));
        modelText.setText(ExternalLlmPreferences.defaultModel(p));
        updateFields();
    }

    private void updateFields() {
        boolean ext = !ExternalLlmPreferences.PROVIDER_OLLAMA.equals(selectedProvider());
        apiKeyText.setEnabled(ext);
        baseUrlText.setEnabled(ext);
        modelText.setEnabled(ext);
        maxOutTokensText.setEnabled(ext);
        estContextTokensText.setEnabled(ext);
    }

    private void validateHttps() {
        if (ExternalLlmPreferences.PROVIDER_OLLAMA.equals(selectedProvider())) {
            return;
        }
        String u = baseUrlText.getText().trim().toLowerCase();
        if (u.startsWith("http://") && !u.startsWith("http://localhost") && !u.startsWith("http://127.0.0.1")) {
            throw new IllegalArgumentException("External providers must use https:// (http://localhost is allowed for development).");
        }
    }

    private void save() throws org.osgi.service.prefs.BackingStoreException {
        validateHttps();
        IEclipsePreferences n = ArchiGPTPreferences.node();
        n.put(ExternalLlmPreferences.P_PROVIDER, selectedProvider());
        n.put(ExternalLlmPreferences.P_API_KEY, apiKeyText.getText());
        n.put(ExternalLlmPreferences.P_BASE_URL, baseUrlText.getText().trim());
        n.put(ExternalLlmPreferences.P_MODEL, modelText.getText().trim());
        n.put(ExternalLlmPreferences.P_MAX_OUTPUT_TOKENS, maxOutTokensText.getText().trim());
        n.put(ExternalLlmPreferences.P_ESTIMATED_CONTEXT_TOKENS, estContextTokensText.getText().trim());
        ExternalLlmPreferences.flush();
    }

    private void runTest() {
        try {
            save();
            if (ExternalLlmPreferences.isOllama()) {
                setMessage("Ollama is selected; test it on the parent ArchiGPT page.", IMessageProvider.INFORMATION);
                return;
            }
            LlmClientFactory.validateConfiguration();
            LLMClient c = LlmClientFactory.createClient();
            if (c.checkConnection()) {
                setMessage("Connection OK (" + c.endpointSummary() + ").", IMessageProvider.INFORMATION);
            } else {
                setMessage("Could not reach or authenticate with " + c.endpointSummary() + ".", IMessageProvider.WARNING);
            }
        } catch (Exception ex) {
            setMessage(ex.getMessage() != null ? ex.getMessage() : ex.toString(), IMessageProvider.ERROR);
        }
    }

    @Override
    public boolean performOk() {
        try {
            save();
            setErrorMessage(null);
            return true;
        } catch (Exception ex) {
            setErrorMessage(ex.getMessage() != null ? ex.getMessage() : ex.toString());
            return false;
        }
    }

    @Override
    protected void performDefaults() {
        selectProvider(ExternalLlmPreferences.PROVIDER_OLLAMA);
        apiKeyText.setText("");
        baseUrlText.setText("");
        modelText.setText("");
        maxOutTokensText.setText("16384");
        estContextTokensText.setText("200000");
        updateFields();
    }
}
