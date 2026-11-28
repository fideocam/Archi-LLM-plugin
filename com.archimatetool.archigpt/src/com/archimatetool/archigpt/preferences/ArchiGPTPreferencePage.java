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
import org.eclipse.swt.widgets.Group;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.IWorkbenchPreferencePage;
import org.eclipse.ui.dialogs.PreferencesUtil;

import com.archimatetool.archigpt.ArchiGPTPreferences;
import com.archimatetool.archigpt.LLMClient;
import com.archimatetool.archigpt.LlmClientFactory;
import com.archimatetool.archigpt.LlmContextConfig;
import com.archimatetool.archigpt.OllamaClient;

/**
 * Window → Preferences → ArchiGPT: Ollama server URL, and optional external LLM provider (API key, URL, model).
 */
@SuppressWarnings("nls")
public class ArchiGPTPreferencePage extends PreferencePage implements IWorkbenchPreferencePage {

    public static final String ID = "com.archimatetool.archigpt.preferences";

    private static final String[][] PROVIDER_CHOICES = {
            { "Ollama (local)", ArchiGPTPreferences.PROVIDER_OLLAMA },
            { "OpenAI", ArchiGPTPreferences.PROVIDER_OPENAI },
            { "Azure OpenAI", ArchiGPTPreferences.PROVIDER_AZURE_OPENAI },
            { "Anthropic", ArchiGPTPreferences.PROVIDER_ANTHROPIC },
            { "Google Gemini", ArchiGPTPreferences.PROVIDER_GOOGLE },
            { "Custom (OpenAI-compatible)", ArchiGPTPreferences.PROVIDER_CUSTOM },
    };

    private Text baseUrlText;
    private Combo providerCombo;
    private Text apiKeyText;
    private Text extBaseUrlText;
    private Text extModelText;
    private Text maxOutTokensText;
    private Text estContextTokensText;

    public static void openDialog(Shell shell) {
        PreferencesUtil.createPreferenceDialogOn(shell, ID, new String[] { ID }, null).open();
    }

    @Override
    public void init(IWorkbench workbench) {
    }

    @Override
    protected Control createContents(Composite parent) {
        Composite body = new Composite(parent, SWT.NONE);
        body.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        body.setLayout(new GridLayout(2, false));

        Label urlLabel = new Label(body, SWT.NONE);
        urlLabel.setText("Ollama server URL:");
        baseUrlText = new Text(body, SWT.BORDER);
        baseUrlText.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        baseUrlText.setMessage(OllamaClient.DEFAULT_BASE_URL);

        Label hint = new Label(body, SWT.WRAP);
        hint.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false, 2, 1));
        hint.setText("Default is " + OllamaClient.DEFAULT_BASE_URL + " (Ollama on this machine). "
                + "To use Ollama on another computer on the LAN, enter its address, for example "
                + "http://192.168.1.10:11434 or just 192.168.1.10. "
                + "That host must listen on the network (e.g. OLLAMA_HOST=0.0.0.0).\n\n"
                + "Context size (num_ctx) is set on the ArchiGPT view's Settings tab. "
                + "Ollama max is this server's architecture limit from POST /api/show; "
                + "check Use model max only if the GPU can allocate that KV cache.\n\n"
                + "You can also set -D" + LlmContextConfig.PROP_OLLAMA_BASE_URL
                + " in Archi.ini (vmargs); that overrides this field.");

        Button test = new Button(body, SWT.PUSH);
        test.setText("Test Ollama connection");
        test.setLayoutData(new GridData(SWT.BEGINNING, SWT.CENTER, false, false, 2, 1));
        test.addSelectionListener(new SelectionAdapter() {
            @Override
            public void widgetSelected(SelectionEvent e) {
                runTestConnection();
            }
        });

        Group ext = new Group(body, SWT.NONE);
        ext.setText("LLM provider");
        ext.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false, 2, 1));
        ext.setLayout(new GridLayout(2, false));

        new Label(ext, SWT.NONE).setText("Provider:");
        providerCombo = new Combo(ext, SWT.READ_ONLY);
        for (String[] row : PROVIDER_CHOICES) {
            providerCombo.add(row[0]);
        }
        providerCombo.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        new Label(ext, SWT.NONE).setText("API key:");
        apiKeyText = new Text(ext, SWT.BORDER | SWT.PASSWORD);
        apiKeyText.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        apiKeyText.setMessage("Not used for Ollama");

        new Label(ext, SWT.NONE).setText("Base URL:");
        extBaseUrlText = new Text(ext, SWT.BORDER);
        extBaseUrlText.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        new Label(ext, SWT.NONE).setText("Model / deployment:");
        extModelText = new Text(ext, SWT.BORDER);
        extModelText.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        new Label(ext, SWT.NONE).setText("Max output tokens:");
        maxOutTokensText = new Text(ext, SWT.BORDER);
        maxOutTokensText.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        new Label(ext, SWT.NONE).setText("Estimated input context (tokens, for XML budget):");
        estContextTokensText = new Text(ext, SWT.BORDER);
        estContextTokensText.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        Label extHint = new Label(ext, SWT.WRAP);
        extHint.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false, 2, 1));
        extHint.setText("Privacy: with an external provider, your prompts and ArchiMate XML are sent to that service. "
                + "Choose Ollama (local) to keep everything on your network. The model for Ollama is chosen on the "
                + "ArchiGPT view's Settings tab.\n\n"
                + "Azure OpenAI: set Base URL to the full chat completions address, including the api-version query parameter. "
                + "Gemini: Base URL is usually https://generativelanguage.googleapis.com/v1beta and the key is a Google AI Studio key.");

        Button testExt = new Button(ext, SWT.PUSH);
        testExt.setText("Test provider connection");
        testExt.setLayoutData(new GridData(SWT.BEGINNING, SWT.CENTER, false, false, 2, 1));
        testExt.addSelectionListener(new SelectionAdapter() {
            @Override
            public void widgetSelected(SelectionEvent e) {
                runTestProvider();
            }
        });

        loadFromPreferences();
        applyJvmOverrideState();
        providerCombo.addSelectionListener(new SelectionAdapter() {
            @Override
            public void widgetSelected(SelectionEvent e) {
                onProviderChanged();
            }
        });
        updateProviderFields();
        return body;
    }

    private void loadFromPreferences() {
        baseUrlText.setText(ArchiGPTPreferences.getBaseUrl());
        selectProvider(ArchiGPTPreferences.getProvider());
        apiKeyText.setText(ArchiGPTPreferences.getApiKey());
        extBaseUrlText.setText(ArchiGPTPreferences.getProviderBaseUrl());
        extModelText.setText(ArchiGPTPreferences.getProviderModel());
        maxOutTokensText.setText(String.valueOf(ArchiGPTPreferences.getMaxOutputTokens()));
        estContextTokensText.setText(String.valueOf(ArchiGPTPreferences.getEstimatedContextTokens()));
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
        return i < 0 || i >= PROVIDER_CHOICES.length ? ArchiGPTPreferences.PROVIDER_OLLAMA : PROVIDER_CHOICES[i][1];
    }

    /** Switching provider fills in that provider's default URL and model when the fields are empty or still a default. */
    private void onProviderChanged() {
        String p = selectedProvider();
        extBaseUrlText.setText(ArchiGPTPreferences.defaultProviderBaseUrl(p));
        extModelText.setText(ArchiGPTPreferences.defaultProviderModel(p));
        updateProviderFields();
    }

    private void updateProviderFields() {
        boolean ext = !ArchiGPTPreferences.PROVIDER_OLLAMA.equals(selectedProvider());
        apiKeyText.setEnabled(ext);
        extBaseUrlText.setEnabled(ext);
        extModelText.setEnabled(ext);
        maxOutTokensText.setEnabled(ext);
        estContextTokensText.setEnabled(ext);
    }

    private void validateProviderHttps() {
        if (ArchiGPTPreferences.PROVIDER_OLLAMA.equals(selectedProvider())) {
            return;
        }
        String u = extBaseUrlText.getText().trim().toLowerCase();
        if (u.startsWith("http://") && !u.startsWith("http://localhost") && !u.startsWith("http://127.0.0.1")) {
            throw new IllegalArgumentException("External providers must use https:// (http://localhost is allowed for development).");
        }
    }

    private void runTestProvider() {
        try {
            validateProviderHttps();
            saveProviderPreferences();
            LlmClientFactory.validateConfiguration();
            if (ArchiGPTPreferences.isOllama()) {
                setMessage("Ollama is selected; use \"Test Ollama connection\" above.", IMessageProvider.INFORMATION);
                return;
            }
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

    private void saveProviderPreferences() throws org.osgi.service.prefs.BackingStoreException {
        IEclipsePreferences n = ArchiGPTPreferences.node();
        n.put(ArchiGPTPreferences.P_PROVIDER, selectedProvider());
        n.put(ArchiGPTPreferences.P_API_KEY, apiKeyText.getText());
        n.put(ArchiGPTPreferences.P_PROVIDER_BASE_URL, extBaseUrlText.getText().trim());
        n.put(ArchiGPTPreferences.P_PROVIDER_MODEL, extModelText.getText().trim());
        n.put(ArchiGPTPreferences.P_MAX_OUTPUT_TOKENS, maxOutTokensText.getText().trim());
        n.put(ArchiGPTPreferences.P_ESTIMATED_CONTEXT_TOKENS, estContextTokensText.getText().trim());
        ArchiGPTPreferences.flush();
    }

    private void applyJvmOverrideState() {
        if (LlmContextConfig.hasExplicitOllamaBaseUrl()) {
            baseUrlText.setEnabled(false);
            baseUrlText.setToolTipText("Server URL is fixed by -D" + LlmContextConfig.PROP_OLLAMA_BASE_URL + "="
                    + System.getProperty(LlmContextConfig.PROP_OLLAMA_BASE_URL).trim());
        }
    }

    private String urlFromField() {
        return LlmContextConfig.resolveOllamaBaseUrl(baseUrlText.getText());
    }

    private void runTestConnection() {
        String url = urlFromField();
        baseUrlText.setText(url);
        OllamaClient client = new OllamaClient(url, OllamaClient.DEFAULT_MODEL);
        if (client.checkConnection()) {
            setMessage("Connection OK (" + url + ").", IMessageProvider.INFORMATION);
            setErrorMessage(null);
        } else {
            setMessage("Could not reach Ollama at " + url
                    + ". Check the address, that Ollama is running, and that it listens on the network.",
                    IMessageProvider.WARNING);
        }
    }

    private void savePreferences() throws org.osgi.service.prefs.BackingStoreException {
        validateProviderHttps();
        saveProviderPreferences();
        if (LlmContextConfig.hasExplicitOllamaBaseUrl()) {
            return;
        }
        ArchiGPTPreferences.setBaseUrl(urlFromField());
    }

    @Override
    public boolean performOk() {
        try {
            savePreferences();
            setErrorMessage(null);
            return true;
        } catch (Exception ex) {
            setErrorMessage(ex.getMessage() != null ? ex.getMessage() : ex.toString());
            return false;
        }
    }

    @Override
    protected void performDefaults() {
        baseUrlText.setText(OllamaClient.DEFAULT_BASE_URL);
        selectProvider(ArchiGPTPreferences.PROVIDER_OLLAMA);
        apiKeyText.setText("");
        extBaseUrlText.setText("");
        extModelText.setText("");
        maxOutTokensText.setText("16384");
        estContextTokensText.setText("200000");
        updateProviderFields();
        applyJvmOverrideState();
    }
}
