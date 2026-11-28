/**
 * ArchiGPT View - LLM integration for Archi ArchiMate modeling tool.
 * Provides a prompt textbox to interact with the open model via an LLM.
 */
package com.archimatetool.archigpt;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import java.net.HttpURLConnection;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.FocusAdapter;
import org.eclipse.swt.events.FocusEvent;
import org.eclipse.swt.events.KeyAdapter;
import org.eclipse.swt.events.KeyEvent;
import org.eclipse.swt.events.SelectionAdapter;
import org.eclipse.swt.events.SelectionEvent;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.FileDialog;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Text;
import org.eclipse.jface.viewers.ISelection;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.IMemento;
import org.eclipse.ui.ISelectionListener;
import org.eclipse.ui.IViewSite;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.IWorkbenchPart;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.PartInitException;
import org.eclipse.ui.part.ViewPart;

import com.archimatetool.archigpt.preferences.ArchiGPTPreferencePage;
import com.archimatetool.editor.model.IEditorModelManager;
import com.archimatetool.model.IArchimateConcept;
import com.archimatetool.model.IArchimateDiagramModel;
import com.archimatetool.model.IArchimateElement;
import com.archimatetool.model.IArchimateModel;
import com.archimatetool.model.IArchimateModelObject;
import com.archimatetool.model.IDiagramModel;
import com.archimatetool.model.IDiagramModelArchimateObject;
import com.archimatetool.model.IDiagramModelConnection;
import com.archimatetool.model.IFolder;

import org.osgi.framework.FrameworkUtil;

/**
 * ArchiGPT view with a text area for the user prompt and a button to send to the LLM.
 */
@SuppressWarnings("nls")
public class ArchiGPTView extends ViewPart {

    public static final String ID = "com.archimatetool.archigpt.view";

    private static final String MEMENTO_OLLAMA_MODEL = "ollamaModel";

    /** Max characters of combined per-chunk user messages shown in the Debug XML preview when analysis is chunked. */
    private static final int MAX_CHUNKED_DEBUG_PREVIEW_CHARS = 250_000;

    private Text promptText;
    private Combo toolsRoleCombo;
    private Combo toolsTaskCombo;
    private final ToolsCatalogSelection toolsCatalog = new ToolsCatalogSelection();
    private Text toolsPromptPreview;
    private Text toolsResponseText;
    private Text whatWasSentSummaryText;
    private Text xmlPreviewText;
    private Text responseText;
    private Button sendButton;
    private Button toolsSendButton;
    private Button saveAsButton;
    private Label serverStatusLabel;
    private Combo ollamaModelCombo;
    private Text ollamaBaseUrlText;
    private Button refreshOllamaModelsButton;
    private Text contextSizeText;
    private Label contextMaxLabel;
    private Button useModelMaxButton;
    private String persistedOllamaModel;
    /** Custom num_ctx while "Use model max" is unchecked. */
    private int customNumCtx = LlmContextConfig.DEFAULT_OLLAMA_REPORTED_CTX_CAP;
    /** Last /api/show context for the selected model (0 = unknown). */
    private int lastReportedCtx;
    private boolean updatingContextUi;
    private final Map<String, Integer> reportedCtxCache = new HashMap<>();
    private Job contextFetchJob;
    private Label buildLabel;
    private Label whatWasSentLabel;
    private Label xmlPreviewLabel;
    private Job currentJob;
    /** Response widget for the in-flight request (ArchiGPT tab or Tools tab). */
    private Text inFlightResponseText;
    private CTabFolder tabFolder;
    private CTabItem mainTabItem;
    /** Cached selection from model tree/diagram so it is still used when ArchiGPT view has focus. */
    private volatile IStructuredSelection lastModelSelection;
    private ISelectionListener selectionListener;
    /** Holder for the active HTTP connection so Stop can disconnect it and abort the Ollama request. */
    private volatile AtomicReference<HttpURLConnection> currentConnectionRef;
    /** Set when user clicks Stop so the job can treat IOException as cancel even before monitor is updated. */
    private volatile boolean userRequestedCancel;

    @Override
    public void init(IViewSite site, IMemento memento) throws PartInitException {
        super.init(site, memento);
        if (memento != null) {
            persistedOllamaModel = memento.getString(MEMENTO_OLLAMA_MODEL);
        }
    }

    @Override
    public void saveState(IMemento memento) {
        if (ollamaModelCombo != null && !ollamaModelCombo.isDisposed()) {
            String t = ollamaModelCombo.getText();
            if (t != null && !t.trim().isEmpty()) {
                memento.putString(MEMENTO_OLLAMA_MODEL, t.trim());
            }
        }
    }

    @Override
    public void createPartControl(Composite parent) {
        GridLayout rootLayout = new GridLayout(1, false);
        rootLayout.marginWidth = 0;
        rootLayout.marginHeight = 0;
        parent.setLayout(rootLayout);

        tabFolder = new CTabFolder(parent, SWT.TOP | SWT.BORDER);
        tabFolder.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));

        // ---- Main tab: prompt + response ----
        mainTabItem = new CTabItem(tabFolder, SWT.NONE);
        mainTabItem.setText("ArchiGPT");
        Composite mainComposite = new Composite(tabFolder, SWT.NONE);
        mainTabItem.setControl(mainComposite);
        GridLayout mainLayout = new GridLayout(1, false);
        mainLayout.marginWidth = 10;
        mainLayout.marginHeight = 10;
        mainLayout.verticalSpacing = 8;
        mainComposite.setLayout(mainLayout);

        Label promptLabel = new Label(mainComposite, SWT.NONE);
        promptLabel.setText("Prompt:");
        promptLabel.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        promptText = new Text(mainComposite, SWT.BORDER | SWT.MULTI | SWT.WRAP | SWT.V_SCROLL);
        GridData promptData = new GridData(SWT.FILL, SWT.FILL, true, true);
        promptData.minimumHeight = 120;
        promptData.heightHint = 120;
        promptText.setLayoutData(promptData);
        promptText.setMessage("Describe the change you want to make to your ArchiMate model...");
        promptText.setToolTipText("Press Enter to send, Shift+Enter for a new line. Ready-made tools are on the Tools tab and do not change this prompt.");
        bindEnterToSend(promptText, false);

        Label promptHint = new Label(mainComposite, SWT.WRAP);
        promptHint.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        promptHint.setText("Press Enter to send (Shift+Enter for a new line). Ready-made tools are on the Tools tab.");

        sendButton = createAskButton(mainComposite, false);

        Label responseLabel = new Label(mainComposite, SWT.NONE);
        responseLabel.setText("Response:");
        responseLabel.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        responseText = new Text(mainComposite, SWT.BORDER | SWT.MULTI | SWT.WRAP | SWT.V_SCROLL | SWT.READ_ONLY);
        GridData responseData = new GridData(SWT.FILL, SWT.FILL, true, true);
        responseData.minimumHeight = 200;
        responseData.heightHint = 200;
        responseText.setLayoutData(responseData);

        saveAsButton = new Button(mainComposite, SWT.PUSH);
        saveAsButton.setText("Save as…");
        saveAsButton.setLayoutData(new GridData(SWT.END, SWT.CENTER, false, false));
        saveAsButton.setEnabled(false);
        saveAsButton.addSelectionListener(new SelectionAdapter() {
            @Override
            public void widgetSelected(SelectionEvent e) {
                onSaveAsResponse();
            }
        });

        // ---- Tools tab: prompt library + run ----
        CTabItem toolsTab = new CTabItem(tabFolder, SWT.NONE);
        toolsTab.setText("Tools");
        Composite toolsComposite = new Composite(tabFolder, SWT.NONE);
        toolsTab.setControl(toolsComposite);
        GridLayout toolsTabLayout = new GridLayout(1, false);
        toolsTabLayout.marginWidth = 10;
        toolsTabLayout.marginHeight = 10;
        toolsTabLayout.verticalSpacing = 8;
        toolsComposite.setLayout(toolsTabLayout);

        Label toolsIntro = new Label(toolsComposite, SWT.WRAP);
        GridData toolsIntroData = new GridData(SWT.FILL, SWT.TOP, true, false);
        toolsIntroData.widthHint = 400;
        toolsIntro.setLayoutData(toolsIntroData);
        toolsIntro.setText("Pick a role, then a task. The prompt and reply stay on this tab. The ArchiGPT tab keeps its own prompt.");

        Label roleLabel = new Label(toolsComposite, SWT.NONE);
        roleLabel.setText("Role:");
        roleLabel.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        toolsRoleCombo = new Combo(toolsComposite, SWT.DROP_DOWN | SWT.READ_ONLY);
        toolsRoleCombo.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        toolsRoleCombo.setToolTipText("Who these tools are for.");
        toolsRoleCombo.addSelectionListener(new SelectionAdapter() {
            @Override
            public void widgetSelected(SelectionEvent e) {
                onToolsRoleSelected();
            }
        });

        Label taskLabel = new Label(toolsComposite, SWT.NONE);
        taskLabel.setText("Task:");
        taskLabel.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        toolsTaskCombo = new Combo(toolsComposite, SWT.DROP_DOWN | SWT.READ_ONLY);
        toolsTaskCombo.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        toolsTaskCombo.setToolTipText("Tasks for the selected role.");
        toolsTaskCombo.addSelectionListener(new SelectionAdapter() {
            @Override
            public void widgetSelected(SelectionEvent e) {
                onToolsTaskSelected();
            }
        });

        populateToolsRoleCombo();
        populateToolsTaskCombo();

        Label chosenPromptLabel = new Label(toolsComposite, SWT.NONE);
        chosenPromptLabel.setText("Chosen prompt:");
        chosenPromptLabel.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        toolsPromptPreview = new Text(toolsComposite, SWT.BORDER | SWT.MULTI | SWT.WRAP | SWT.V_SCROLL);
        GridData toolsPromptData = new GridData(SWT.FILL, SWT.FILL, true, true);
        toolsPromptData.minimumHeight = 80;
        toolsPromptData.heightHint = 100;
        toolsPromptPreview.setLayoutData(toolsPromptData);
        toolsPromptPreview.setMessage("Select a role and task to see its prompt here.");
        toolsPromptPreview.setToolTipText("This is the prompt that will be sent from the Tools tab. You can edit it. Press Enter to send (Shift+Enter for a new line). It does not change the ArchiGPT tab.");
        bindEnterToSend(toolsPromptPreview, true);

        toolsSendButton = createAskButton(toolsComposite, true);

        Label toolsResponseLabel = new Label(toolsComposite, SWT.NONE);
        toolsResponseLabel.setText("Response:");
        toolsResponseLabel.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        toolsResponseText = new Text(toolsComposite, SWT.BORDER | SWT.MULTI | SWT.WRAP | SWT.V_SCROLL | SWT.READ_ONLY);
        GridData toolsResponseData = new GridData(SWT.FILL, SWT.FILL, true, true);
        toolsResponseData.minimumHeight = 120;
        toolsResponseData.heightHint = 140;
        toolsResponseText.setLayoutData(toolsResponseData);

        // ---- Settings tab: URL, model, context ----
        CTabItem serverTab = new CTabItem(tabFolder, SWT.NONE);
        serverTab.setText("Settings");
        Composite serverComposite = new Composite(tabFolder, SWT.NONE);
        serverTab.setControl(serverComposite);
        GridLayout serverLayout = new GridLayout(1, false);
        serverLayout.marginWidth = 10;
        serverLayout.marginHeight = 10;
        serverLayout.verticalSpacing = 10;
        serverComposite.setLayout(serverLayout);

        serverStatusLabel = new Label(serverComposite, SWT.WRAP);
        serverStatusLabel.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        serverStatusLabel.setToolTipText("Current Ollama model, server URL, and context size.");

        Label serverLabel = new Label(serverComposite, SWT.NONE);
        serverLabel.setText("Ollama server:");
        serverLabel.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        Composite serverRow = new Composite(serverComposite, SWT.NONE);
        serverRow.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        GridLayout serverRowLayout = new GridLayout(2, false);
        serverRowLayout.marginWidth = 0;
        serverRowLayout.marginHeight = 0;
        serverRowLayout.horizontalSpacing = 8;
        serverRow.setLayout(serverRowLayout);

        ollamaBaseUrlText = new Text(serverRow, SWT.BORDER);
        ollamaBaseUrlText.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        ollamaBaseUrlText.setMessage(OllamaClient.DEFAULT_BASE_URL);
        ollamaBaseUrlText.setText(ArchiGPTPreferences.getBaseUrl());
        ollamaBaseUrlText.setToolTipText("Ollama API URL, e.g. http://192.168.1.10:11434. Leave as localhost for Ollama on this machine.");
        if (LlmContextConfig.hasExplicitOllamaBaseUrl()) {
            ollamaBaseUrlText.setEnabled(false);
            ollamaBaseUrlText.setToolTipText("Server URL is fixed by -D" + LlmContextConfig.PROP_OLLAMA_BASE_URL + "="
                    + System.getProperty(LlmContextConfig.PROP_OLLAMA_BASE_URL).trim());
        } else {
            ollamaBaseUrlText.addFocusListener(new FocusAdapter() {
                @Override
                public void focusLost(FocusEvent e) {
                    persistOllamaBaseUrlFromField();
                }
            });
            ollamaBaseUrlText.addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent e) {
                    if (e.keyCode == SWT.CR || e.keyCode == SWT.KEYPAD_CR) {
                        persistOllamaBaseUrlFromField();
                        scheduleRefreshOllamaModelList(true);
                    }
                }
            });
        }

        Button settingsButton = new Button(serverRow, SWT.PUSH);
        settingsButton.setText("Preferences…");
        settingsButton.setLayoutData(new GridData(SWT.END, SWT.CENTER, false, false));
        settingsButton.addSelectionListener(new SelectionAdapter() {
            @Override
            public void widgetSelected(SelectionEvent e) {
                openOllamaSettings();
            }
        });

        Label modelLabel = new Label(serverComposite, SWT.NONE);
        modelLabel.setText("Ollama model:");
        modelLabel.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        Composite modelRow = new Composite(serverComposite, SWT.NONE);
        modelRow.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        GridLayout modelRowLayout = new GridLayout(2, false);
        modelRowLayout.marginWidth = 0;
        modelRowLayout.marginHeight = 0;
        modelRowLayout.horizontalSpacing = 8;
        modelRow.setLayout(modelRowLayout);

        ollamaModelCombo = new Combo(modelRow, SWT.DROP_DOWN);
        GridData comboData = new GridData(SWT.FILL, SWT.CENTER, true, false);
        ollamaModelCombo.setLayoutData(comboData);
        String initialModel = persistedOllamaModel != null && !persistedOllamaModel.trim().isEmpty()
                ? persistedOllamaModel.trim()
                : OllamaClient.DEFAULT_MODEL;
        if (LlmContextConfig.hasExplicitOllamaModel()) {
            initialModel = System.getProperty(LlmContextConfig.PROP_OLLAMA_MODEL).trim();
        }
        ollamaModelCombo.setItems(new String[] { initialModel });
        ollamaModelCombo.setText(initialModel);
        if (LlmContextConfig.hasExplicitOllamaModel()) {
            ollamaModelCombo.setEnabled(false);
            ollamaModelCombo.setToolTipText("Model is fixed by -D" + LlmContextConfig.PROP_OLLAMA_MODEL + "="
                    + System.getProperty(LlmContextConfig.PROP_OLLAMA_MODEL).trim());
        }

        refreshOllamaModelsButton = new Button(modelRow, SWT.PUSH);
        refreshOllamaModelsButton.setText("Refresh list");
        refreshOllamaModelsButton.setLayoutData(new GridData(SWT.END, SWT.CENTER, false, false));
        refreshOllamaModelsButton.setEnabled(!LlmContextConfig.hasExplicitOllamaModel());
        refreshOllamaModelsButton.addSelectionListener(new SelectionAdapter() {
            @Override
            public void widgetSelected(SelectionEvent e) {
                persistOllamaBaseUrlFromField();
                scheduleRefreshOllamaModelList(false);
            }
        });

        ollamaModelCombo.addSelectionListener(new SelectionAdapter() {
            @Override
            public void widgetSelected(SelectionEvent e) {
                scheduleFetchReportedContext(0);
                refreshServerStatusLine();
            }
        });
        ollamaModelCombo.addModifyListener(e -> {
            scheduleFetchReportedContext(400);
            refreshServerStatusLine();
        });

        Label contextLabel = new Label(serverComposite, SWT.NONE);
        contextLabel.setText("Context size:");
        contextLabel.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        Composite contextRow = new Composite(serverComposite, SWT.NONE);
        contextRow.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        GridLayout contextRowLayout = new GridLayout(2, false);
        contextRowLayout.marginWidth = 0;
        contextRowLayout.marginHeight = 0;
        contextRowLayout.horizontalSpacing = 8;
        contextRow.setLayout(contextRowLayout);

        contextSizeText = new Text(contextRow, SWT.BORDER);
        GridData contextSizeData = new GridData(SWT.FILL, SWT.CENTER, true, false);
        contextSizeText.setLayoutData(contextSizeData);
        customNumCtx = ArchiGPTPreferences.getNumCtx();
        contextSizeText.setText(Integer.toString(customNumCtx));
        contextSizeText.setToolTipText(
                "Tokens sent as Ollama num_ctx (KV cache size for this request). Uncheck Use model max to type a smaller window.");
        contextSizeText.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                persistNumCtxFromField();
            }
        });
        contextSizeText.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.keyCode == SWT.CR || e.keyCode == SWT.KEYPAD_CR) {
                    persistNumCtxFromField();
                }
            }
        });

        Label tokensLabel = new Label(contextRow, SWT.NONE);
        tokensLabel.setText("tokens");

        contextMaxLabel = new Label(serverComposite, SWT.WRAP);
        contextMaxLabel.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        contextMaxLabel.setText("Ollama max: …");
        contextMaxLabel.setToolTipText(
                "Largest context_length / num_ctx reported by this Ollama server for the selected model (POST /api/show). "
                        + "That is the architecture limit, not a recommended request size.");

        useModelMaxButton = new Button(serverComposite, SWT.CHECK);
        useModelMaxButton.setText("Use model max");
        useModelMaxButton.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        useModelMaxButton.setToolTipText(
                "Request this model's full architecture context from Ollama. That allocates a KV cache of that size and can "
                        + "fail or take many minutes if VRAM is insufficient — even on a large GPU.");
        useModelMaxButton.setSelection(ArchiGPTPreferences.isUseModelMaxCtx());
        useModelMaxButton.addSelectionListener(new SelectionAdapter() {
            @Override
            public void widgetSelected(SelectionEvent e) {
                onUseModelMaxToggled();
            }
        });
        applyContextFieldEnabledState();

        Label contextHint = new Label(serverComposite, SWT.WRAP);
        GridData contextHintData = new GridData(SWT.FILL, SWT.TOP, true, false);
        contextHintData.widthHint = 400;
        contextHint.setLayoutData(contextHintData);
        contextHint.setText("Ollama max comes from this server (POST /api/show), not from ArchiGPT. "
                + "It is the model's architecture limit. Sending that as num_ctx makes Ollama allocate a KV cache of that "
                + "size for every request; if calls time out or return a memory error, uncheck Use model max and try 32768 or 65536.");

        scheduleRefreshOllamaModelList(true);
        scheduleFetchReportedContext(0);
        refreshServerStatusLine();

        // ---- Debug tab: version, what was sent, model XML ----
        CTabItem debugTab = new CTabItem(tabFolder, SWT.NONE);
        debugTab.setText("Debug");
        Composite debugComposite = new Composite(tabFolder, SWT.NONE);
        debugTab.setControl(debugComposite);
        GridLayout debugLayout = new GridLayout(1, false);
        debugLayout.marginWidth = 10;
        debugLayout.marginHeight = 10;
        debugLayout.verticalSpacing = 8;
        debugComposite.setLayout(debugLayout);

        buildLabel = new Label(debugComposite, SWT.NONE);
        buildLabel.setText("ArchiGPT " + getBuildVersion());
        buildLabel.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        whatWasSentLabel = new Label(debugComposite, SWT.NONE);
        whatWasSentLabel.setText("What was sent to the LLM (last request):");
        whatWasSentLabel.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        whatWasSentSummaryText = new Text(debugComposite, SWT.BORDER | SWT.MULTI | SWT.WRAP | SWT.V_SCROLL | SWT.READ_ONLY);
        GridData whatWasSentData = new GridData(SWT.FILL, SWT.FILL, true, false);
        whatWasSentData.minimumHeight = 100;
        whatWasSentData.heightHint = 120;
        whatWasSentSummaryText.setLayoutData(whatWasSentData);
        whatWasSentSummaryText.setMessage("(Prompt, selection, and XML length appear here when you click Ask ArchiGPT)");

        xmlPreviewLabel = new Label(debugComposite, SWT.NONE);
        xmlPreviewLabel.setText("Model XML sent to LLM (exact payload):");
        xmlPreviewLabel.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

        xmlPreviewText = new Text(debugComposite, SWT.BORDER | SWT.MULTI | SWT.WRAP | SWT.V_SCROLL | SWT.READ_ONLY);
        GridData xmlPreviewData = new GridData(SWT.FILL, SWT.FILL, true, true);
        xmlPreviewData.minimumHeight = 200;
        xmlPreviewData.heightHint = 200;
        xmlPreviewText.setLayoutData(xmlPreviewData);
        xmlPreviewText.setMessage("(XML sent to the LLM appears here when you click Ask ArchiGPT)");

        tabFolder.setSelection(0);

        selectionListener = (part, selection) -> {
            if (selection instanceof IStructuredSelection
                    && SelectionContextBuilder.isModelSelection(selection)) {
                lastModelSelection = SelectionContextBuilder.unwrapStructuredSelection(
                        (IStructuredSelection) selection);
            }
        };
        getViewSite().getPage().addSelectionListener(selectionListener);
    }

    /**
     * Fetches installed Ollama model tags from {@code /api/tags} and fills the combo. When {@code silent} is true,
     * connection errors are ignored (used on view startup).
     */
    private void scheduleRefreshOllamaModelList(final boolean silent) {
        reportedCtxCache.clear();
        if (LlmContextConfig.hasExplicitOllamaModel()) {
            scheduleFetchReportedContext(0);
            return;
        }
        final String baseUrl = currentOllamaBaseUrl();
        Job job = new Job("ArchiGPT – Ollama models") {
            @Override
            protected IStatus run(IProgressMonitor monitor) {
                try {
                    List<String> names = new OllamaClient(baseUrl, OllamaClient.DEFAULT_MODEL).fetchInstalledModelNames();
                    Display.getDefault().asyncExec(() -> {
                        if (ollamaModelCombo == null || ollamaModelCombo.isDisposed()) {
                            return;
                        }
                        String keep = ollamaModelCombo.getText();
                        if (keep == null) {
                            keep = "";
                        }
                        keep = keep.trim();
                        List<String> items = OllamaModelList.fromServerNames(names);
                        ollamaModelCombo.setItems(items.toArray(new String[0]));
                        String select = OllamaModelList.selectionAfterRefresh(items, keep);
                        int idx = OllamaModelList.indexOfModel(items, select);
                        if (idx >= 0) {
                            ollamaModelCombo.select(idx);
                        } else {
                            ollamaModelCombo.setText(select);
                        }
                        scheduleFetchReportedContext(0);
                    });
                } catch (IOException e) {
                    if (!silent) {
                        Display.getDefault().asyncExec(() -> {
                            if (ollamaModelCombo == null || ollamaModelCombo.isDisposed()) {
                                return;
                            }
                            org.eclipse.swt.widgets.Shell sh = getViewSite() != null ? getViewSite().getShell() : null;
                            if (sh != null && !sh.isDisposed()) {
                                org.eclipse.swt.widgets.MessageBox box = new org.eclipse.swt.widgets.MessageBox(sh,
                                        SWT.ICON_INFORMATION | SWT.OK);
                                box.setText("Ollama models");
                                box.setMessage("Could not list models from " + baseUrl + ": "
                                        + (e.getMessage() != null ? e.getMessage() : e.toString())
                                        + "\n\nEnsure Ollama is running and the server URL is correct. You can still type a model name in the field.");
                                box.open();
                            }
                        });
                    }
                }
                return Status.OK_STATUS;
            }
        };
        job.setSystem(true);
        job.schedule();
    }

    private String currentOllamaBaseUrl() {
        String fromField = (ollamaBaseUrlText != null && !ollamaBaseUrlText.isDisposed())
                ? ollamaBaseUrlText.getText() : "";
        return LlmContextConfig.resolveOllamaBaseUrl(fromField);
    }

    private void persistOllamaBaseUrlFromField() {
        if (LlmContextConfig.hasExplicitOllamaBaseUrl()) {
            return;
        }
        if (ollamaBaseUrlText == null || ollamaBaseUrlText.isDisposed()) {
            return;
        }
        String normalized = currentOllamaBaseUrl();
        if (!normalized.equals(ollamaBaseUrlText.getText().trim())) {
            ollamaBaseUrlText.setText(normalized);
        }
        try {
            ArchiGPTPreferences.setBaseUrl(normalized);
        } catch (Exception ignored) {
        }
        refreshServerStatusLine();
    }

    private void onUseModelMaxToggled() {
        boolean useMax = useModelMaxButton != null && !useModelMaxButton.isDisposed()
                && useModelMaxButton.getSelection();
        if (useMax) {
            int parsed = parseContextSizeField();
            if (parsed >= LlmContextConfig.OLLAMA_NUM_CTX_MIN) {
                customNumCtx = Math.min(parsed, LlmContextConfig.OLLAMA_NUM_CTX_MAX);
                try {
                    ArchiGPTPreferences.setNumCtx(customNumCtx);
                } catch (Exception ignored) {
                }
            }
        }
        try {
            ArchiGPTPreferences.setUseModelMaxCtx(useMax);
        } catch (Exception ignored) {
        }
        applyContextFieldEnabledState();
        updatingContextUi = true;
        try {
            if (useMax) {
                if (lastReportedCtx >= LlmContextConfig.OLLAMA_NUM_CTX_MIN && contextSizeText != null
                        && !contextSizeText.isDisposed()) {
                    contextSizeText.setText(Integer.toString(lastReportedCtx));
                } else {
                    scheduleFetchReportedContext(0);
                }
            } else if (contextSizeText != null && !contextSizeText.isDisposed()) {
                contextSizeText.setText(Integer.toString(customNumCtx));
            }
        } finally {
            updatingContextUi = false;
        }
        refreshServerStatusLine();
    }

    private void applyContextFieldEnabledState() {
        boolean jvmOverride = LlmContextConfig.hasExplicitOllamaNumCtx();
        if (useModelMaxButton != null && !useModelMaxButton.isDisposed()) {
            useModelMaxButton.setEnabled(!jvmOverride);
        }
        if (contextSizeText == null || contextSizeText.isDisposed()) {
            return;
        }
        boolean useMax = useModelMaxButton != null && !useModelMaxButton.isDisposed()
                && useModelMaxButton.getSelection();
        contextSizeText.setEnabled(!jvmOverride && !useMax);
        if (jvmOverride) {
            updatingContextUi = true;
            try {
                contextSizeText.setText(Integer.toString(LlmContextConfig.ollamaNumCtx()));
            } finally {
                updatingContextUi = false;
            }
            contextSizeText.setToolTipText("Context size is fixed by -D" + LlmContextConfig.PROP_OLLAMA_NUM_CTX + "="
                    + System.getProperty(LlmContextConfig.PROP_OLLAMA_NUM_CTX).trim());
        } else {
            contextSizeText.setToolTipText(
                    "Tokens sent as Ollama num_ctx. Uncheck Use model max to type a smaller window.");
        }
    }

    private void persistNumCtxFromField() {
        if (LlmContextConfig.hasExplicitOllamaNumCtx()) {
            return;
        }
        if (useModelMaxButton != null && !useModelMaxButton.isDisposed() && useModelMaxButton.getSelection()) {
            return;
        }
        if (contextSizeText == null || contextSizeText.isDisposed() || updatingContextUi) {
            return;
        }
        int parsed = parseContextSizeField();
        if (parsed < LlmContextConfig.OLLAMA_NUM_CTX_MIN) {
            parsed = customNumCtx;
        }
        customNumCtx = Math.min(parsed, LlmContextConfig.OLLAMA_NUM_CTX_MAX);
        updatingContextUi = true;
        try {
            contextSizeText.setText(Integer.toString(customNumCtx));
        } finally {
            updatingContextUi = false;
        }
        try {
            ArchiGPTPreferences.setNumCtx(customNumCtx);
        } catch (Exception ignored) {
        }
        refreshServerStatusLine();
    }

    private int parseContextSizeField() {
        if (contextSizeText == null || contextSizeText.isDisposed()) {
            return customNumCtx;
        }
        try {
            return Integer.parseInt(contextSizeText.getText().trim());
        } catch (NumberFormatException e) {
            return customNumCtx;
        }
    }

    private boolean isUseModelMaxSelected() {
        return useModelMaxButton != null && !useModelMaxButton.isDisposed() && useModelMaxButton.getSelection();
    }

    /**
     * Asks Ollama {@code /api/show} for the selected model's maximum context and updates the view.
     */
    private void scheduleFetchReportedContext(int delayMs) {
        if (Display.getCurrent() == null) {
            Display.getDefault().asyncExec(() -> scheduleFetchReportedContext(delayMs));
            return;
        }
        if (ollamaModelCombo == null || ollamaModelCombo.isDisposed()) {
            return;
        }
        final String baseUrl = currentOllamaBaseUrl();
        final String model = LlmContextConfig.resolveOllamaModel(ollamaModelCombo.getText());
        final String cacheKey = baseUrl + "\0" + model;
        Integer cached = reportedCtxCache.get(cacheKey);
        if (cached != null) {
            applyReportedContext(cached.intValue());
            return;
        }
        if (contextFetchJob != null) {
            contextFetchJob.cancel();
        }
        if (contextMaxLabel != null && !contextMaxLabel.isDisposed()) {
            contextMaxLabel.setText("Ollama max: …");
        }
        Job job = new Job("ArchiGPT – model context") {
            @Override
            protected IStatus run(IProgressMonitor monitor) {
                if (monitor.isCanceled()) {
                    return Status.CANCEL_STATUS;
                }
                int reported = 0;
                try {
                    reported = new OllamaClient(baseUrl, model).fetchReportedContextTokens();
                } catch (IOException ignored) {
                }
                if (monitor.isCanceled()) {
                    return Status.CANCEL_STATUS;
                }
                final int reportedFinal = reported;
                Display.getDefault().asyncExec(() -> {
                    if (ollamaModelCombo == null || ollamaModelCombo.isDisposed()) {
                        return;
                    }
                    String currentModel = LlmContextConfig.resolveOllamaModel(ollamaModelCombo.getText());
                    if (!model.equals(currentModel) || !baseUrl.equals(currentOllamaBaseUrl())) {
                        return;
                    }
                    if (reportedFinal >= LlmContextConfig.OLLAMA_NUM_CTX_MIN) {
                        reportedCtxCache.put(cacheKey, Integer.valueOf(reportedFinal));
                    }
                    applyReportedContext(reportedFinal);
                });
                return Status.OK_STATUS;
            }
        };
        job.setSystem(true);
        contextFetchJob = job;
        job.schedule(Math.max(0, delayMs));
    }

    private void applyReportedContext(int reported) {
        lastReportedCtx = reported;
        if (contextMaxLabel != null && !contextMaxLabel.isDisposed()) {
            if (reported >= LlmContextConfig.OLLAMA_NUM_CTX_MIN) {
                contextMaxLabel.setText("Ollama max: " + reported);
            } else {
                contextMaxLabel.setText("Ollama max: unknown");
            }
        }
        if (isUseModelMaxSelected() && reported >= LlmContextConfig.OLLAMA_NUM_CTX_MIN
                && contextSizeText != null && !contextSizeText.isDisposed()) {
            updatingContextUi = true;
            try {
                contextSizeText.setText(Integer.toString(reported));
            } finally {
                updatingContextUi = false;
            }
        }
        refreshServerStatusLine();
    }

    private void refreshServerStatusLine() {
        if (serverStatusLabel == null || serverStatusLabel.isDisposed()) {
            return;
        }
        String model = ollamaModelCombo != null && !ollamaModelCombo.isDisposed()
                ? LlmContextConfig.resolveOllamaModel(ollamaModelCombo.getText())
                : OllamaClient.DEFAULT_MODEL;
        String url = currentOllamaBaseUrl();
        int ctx = parseContextSizeField();
        if (isUseModelMaxSelected() && lastReportedCtx >= LlmContextConfig.OLLAMA_NUM_CTX_MIN) {
            ctx = lastReportedCtx;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Ollama: ").append(model).append(" @ ").append(url);
        sb.append("  ·  ").append(ctx).append(" tokens");
        if (lastReportedCtx >= LlmContextConfig.OLLAMA_NUM_CTX_MIN) {
            sb.append(" (server max ").append(lastReportedCtx).append(")");
        }
        serverStatusLabel.setText(sb.toString());
    }

    private void openOllamaSettings() {
        persistOllamaBaseUrlFromField();
        org.eclipse.swt.widgets.Shell shell = getViewSite() != null ? getViewSite().getShell() : null;
        ArchiGPTPreferencePage.openDialog(shell);
        if (ollamaBaseUrlText != null && !ollamaBaseUrlText.isDisposed()
                && !LlmContextConfig.hasExplicitOllamaBaseUrl()) {
            ollamaBaseUrlText.setText(ArchiGPTPreferences.getBaseUrl());
        }
        scheduleRefreshOllamaModelList(true);
        scheduleFetchReportedContext(0);
    }

    @Override
    public void dispose() {
        if (contextFetchJob != null) {
            contextFetchJob.cancel();
            contextFetchJob = null;
        }
        if (selectionListener != null && getViewSite() != null && getViewSite().getPage() != null) {
            getViewSite().getPage().removeSelectionListener(selectionListener);
            selectionListener = null;
        }
        super.dispose();
    }

    private static String getBuildVersion() {
        try {
            return "v" + FrameworkUtil.getBundle(ArchiGPTView.class).getVersion().toString();
        } catch (Exception e) {
            return "build unknown";
        }
    }

    private void setRequestInProgress(boolean inProgress) {
        if (promptText == null || promptText.isDisposed()) return;
        Runnable update = () -> {
            if (promptText.isDisposed()) return;
            boolean toolsInFlight = inProgress && inFlightResponseText == toolsResponseText;
            boolean mainInFlight = inProgress && !toolsInFlight;
            promptText.setEditable(!mainInFlight);
            promptText.setForeground(promptText.getDisplay().getSystemColor(
                    mainInFlight ? SWT.COLOR_DARK_GRAY : SWT.COLOR_WIDGET_FOREGROUND));
            if (sendButton != null && !sendButton.isDisposed()) {
                sendButton.setText(mainInFlight ? "Stop ArchiGPT" : "Ask ArchiGPT");
            }
            if (toolsSendButton != null && !toolsSendButton.isDisposed()) {
                toolsSendButton.setText(toolsInFlight ? "Stop ArchiGPT" : "Ask ArchiGPT");
            }
            if (toolsPromptPreview != null && !toolsPromptPreview.isDisposed()) {
                toolsPromptPreview.setEditable(!toolsInFlight);
            }
            if (toolsRoleCombo != null && !toolsRoleCombo.isDisposed()) {
                toolsRoleCombo.setEnabled(!toolsInFlight);
            }
            if (toolsTaskCombo != null && !toolsTaskCombo.isDisposed()) {
                toolsTaskCombo.setEnabled(!toolsInFlight);
            }
        };
        if (Display.getCurrent() != null) {
            update.run();
        } else {
            Display.getDefault().asyncExec(update);
        }
    }

    /** Collect folders to put first in the XML (selected folder or the folder containing the selected element); only for {@code model}. */
    private static List<IFolder> getPriorityFoldersFromSelection(IStructuredSelection selection, IArchimateModel model) {
        if (selection == null || selection.isEmpty() || model == null) return new ArrayList<>();
        Set<IFolder> seen = new LinkedHashSet<>();
        List<IFolder> list = new ArrayList<>();
        for (Iterator<?> it = selection.iterator(); it.hasNext(); ) {
            Object obj = SelectionContextBuilder.toModelObject(it.next());
            if (obj instanceof IFolder) {
                IFolder f = (IFolder) obj;
                if (model.equals(f.getArchimateModel()) && !seen.contains(f)) {
                    seen.add(f);
                    list.add(f);
                }
            } else if (obj instanceof IArchimateConcept) {
                Object container = ((IArchimateConcept) obj).eContainer();
                if (container instanceof IFolder) {
                    IFolder f = (IFolder) container;
                    if (model.equals(f.getArchimateModel()) && !seen.contains(f)) {
                        seen.add(f);
                        list.add(f);
                    }
                }
            } else if (obj instanceof IDiagramModelArchimateObject) {
                IArchimateElement el = ((IDiagramModelArchimateObject) obj).getArchimateElement();
                if (el != null) {
                    Object container = el.eContainer();
                    if (container instanceof IFolder) {
                        IFolder f = (IFolder) container;
                        if (model.equals(f.getArchimateModel()) && !seen.contains(f)) {
                            seen.add(f);
                            list.add(f);
                        }
                    }
                }
            }
        }
        return list;
    }

    /** Collect diagrams to put first in the XML (selected view, diagram canvas selection, or views that contain the selected element). */
    private static List<IArchimateDiagramModel> getPriorityDiagramsFromSelection(IStructuredSelection selection, IArchimateModel model) {
        if (selection == null || selection.isEmpty() || model == null) return new ArrayList<>();
        Set<IArchimateDiagramModel> seen = new LinkedHashSet<>();
        List<IArchimateDiagramModel> list = new ArrayList<>();
        for (Iterator<?> it = selection.iterator(); it.hasNext(); ) {
            Object obj = SelectionContextBuilder.toModelObject(it.next());
            if (obj instanceof IArchimateDiagramModel) {
                IArchimateDiagramModel dm = (IArchimateDiagramModel) obj;
                if (model.equals(dm.getArchimateModel()) && !seen.contains(dm)) {
                    seen.add(dm);
                    list.add(dm);
                }
            } else if (obj instanceof IDiagramModelArchimateObject) {
                IDiagramModel dm = ((IDiagramModelArchimateObject) obj).getDiagramModel();
                if (dm instanceof IArchimateDiagramModel) {
                    IArchimateDiagramModel adm = (IArchimateDiagramModel) dm;
                    if (model.equals(adm.getArchimateModel()) && !seen.contains(adm)) {
                        seen.add(adm);
                        list.add(adm);
                    }
                }
            } else if (obj instanceof IDiagramModelConnection) {
                IDiagramModel dm = ((IDiagramModelConnection) obj).getDiagramModel();
                if (dm instanceof IArchimateDiagramModel) {
                    IArchimateDiagramModel adm = (IArchimateDiagramModel) dm;
                    if (model.equals(adm.getArchimateModel()) && !seen.contains(adm)) {
                        seen.add(adm);
                        list.add(adm);
                    }
                }
            } else if (obj instanceof IArchimateConcept) {
                for (IArchimateDiagramModel dm : ModelContextToXml.getDiagramsContaining(model, (IArchimateConcept) obj)) {
                    if (!seen.contains(dm)) { seen.add(dm); list.add(dm); }
                }
            }
        }
        return list;
    }

    private static IFolder resolveTargetFolder(IStructuredSelection selection, IArchimateModel model) {
        if (selection == null || selection.isEmpty() || model == null) return null;
        Object first = SelectionContextBuilder.toModelObject(selection.getFirstElement());
        if (first instanceof IFolder) {
            IFolder f = (IFolder) first;
            return model.equals(f.getArchimateModel()) ? f : null;
        }
        if (first instanceof IArchimateConcept) {
            Object container = ((IArchimateConcept) first).eContainer();
            if (container instanceof IFolder) {
                IFolder f = (IFolder) container;
                return model.equals(f.getArchimateModel()) ? f : null;
            }
        }
        if (first instanceof IDiagramModelArchimateObject) {
            IArchimateElement el = ((IDiagramModelArchimateObject) first).getArchimateElement();
            if (el != null && el.eContainer() instanceof IFolder) {
                IFolder f = (IFolder) el.eContainer();
                return model.equals(f.getArchimateModel()) ? f : null;
            }
        }
        return null;
    }

    private static IArchimateDiagramModel resolveTargetDiagram(IStructuredSelection selection, IArchimateModel model, IWorkbenchWindow window) {
        if (model == null) return null;
        if (selection != null && !selection.isEmpty()) {
            Object first = SelectionContextBuilder.toModelObject(selection.getFirstElement());
            if (first instanceof IArchimateDiagramModel && model.equals(((IArchimateDiagramModel) first).getArchimateModel())) {
                return (IArchimateDiagramModel) first;
            }
            if (first instanceof IDiagramModelArchimateObject) {
                IDiagramModel dm = ((IDiagramModelArchimateObject) first).getDiagramModel();
                if (dm instanceof IArchimateDiagramModel) {
                    IArchimateDiagramModel adm = (IArchimateDiagramModel) dm;
                    if (model.equals(adm.getArchimateModel())) return adm;
                }
            }
            if (first instanceof IDiagramModelConnection) {
                IDiagramModel dm = ((IDiagramModelConnection) first).getDiagramModel();
                if (dm instanceof IArchimateDiagramModel) {
                    IArchimateDiagramModel adm = (IArchimateDiagramModel) dm;
                    if (model.equals(adm.getArchimateModel())) return adm;
                }
            }
        }
        try {
            if (window != null && window.getActivePage() != null) {
                IEditorPart editor = window.getActivePage().getActiveEditor();
                if (editor != null) {
                    Object adapter = editor.getAdapter(IDiagramModel.class);
                    if (adapter instanceof IArchimateDiagramModel) {
                        IArchimateDiagramModel diagram = (IArchimateDiagramModel) adapter;
                        if (model.equals(diagram.getArchimateModel())) return diagram;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /**
     * Resolves the ArchiMate model for the given editor. Diagram editors often adapt {@link IDiagramModel} or
     * {@link IArchimateDiagramModel} but not {@link IArchimateModel} directly; without this, we fall back to a
     * stale tree selection and send the wrong XML when several models are open.
     */
    private static IArchimateModel tryGetArchimateModelFromEditor(IEditorPart editor) {
        if (editor == null) return null;
        try {
            IArchimateModel m = editor.getAdapter(IArchimateModel.class);
            if (m != null) return m;
            IArchimateDiagramModel adm = editor.getAdapter(IArchimateDiagramModel.class);
            if (adm != null) return adm.getArchimateModel();
            Object dm = editor.getAdapter(IDiagramModel.class);
            if (dm instanceof IArchimateDiagramModel) {
                return ((IArchimateDiagramModel) dm).getArchimateModel();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /**
     * Prefer the model for the active Archi editor; otherwise infer from selection (tree or diagram canvas);
     * then cached model-tree selection; finally the first open model. Avoids sending the wrong model when several are open.
     */
    private static IArchimateModel resolveActiveModel(IWorkbenchWindow window, IStructuredSelection workbenchSelection,
            IStructuredSelection cachedModelSelection, List<IArchimateModel> openModels) {
        if (openModels == null || openModels.isEmpty()) return null;
        try {
            if (window != null && window.getActivePage() != null) {
                IEditorPart editor = window.getActivePage().getActiveEditor();
                IArchimateModel fromEditor = tryGetArchimateModelFromEditor(editor);
                if (fromEditor != null && isInOpenList(fromEditor, openModels)) {
                    return fromEditor;
                }
            }
        } catch (Exception ignored) {
        }
        IArchimateModel fromSelection = getModelFromStructuredSelection(workbenchSelection);
        if (fromSelection != null && isInOpenList(fromSelection, openModels)) {
            return fromSelection;
        }
        fromSelection = getModelFromStructuredSelection(cachedModelSelection);
        if (fromSelection != null && isInOpenList(fromSelection, openModels)) {
            return fromSelection;
        }
        return openModels.get(0);
    }

    private static boolean isInOpenList(IArchimateModel model, List<IArchimateModel> openModels) {
        if (model == null) return false;
        for (IArchimateModel m : openModels) {
            if (m == model) return true;
        }
        return false;
    }

    private static IArchimateModel getModelFromStructuredSelection(IStructuredSelection selection) {
        if (selection == null || selection.isEmpty()) return null;
        for (Iterator<?> it = selection.iterator(); it.hasNext(); ) {
            Object obj = SelectionContextBuilder.toModelObject(it.next());
            if (obj instanceof IArchimateModelObject) {
                IArchimateModel m = ((IArchimateModelObject) obj).getArchimateModel();
                if (m != null) return m;
            }
            if (obj instanceof IArchimateDiagramModel) {
                IArchimateModel m = ((IArchimateDiagramModel) obj).getArchimateModel();
                if (m != null) return m;
            }
            if (obj instanceof IFolder) {
                IArchimateModel m = ((IFolder) obj).getArchimateModel();
                if (m != null) return m;
            }
            if (obj instanceof IDiagramModelArchimateObject) {
                IDiagramModel dm = ((IDiagramModelArchimateObject) obj).getDiagramModel();
                if (dm instanceof IArchimateDiagramModel) {
                    IArchimateModel m = ((IArchimateDiagramModel) dm).getArchimateModel();
                    if (m != null) return m;
                }
            }
            if (obj instanceof IDiagramModelConnection) {
                IDiagramModel dm = ((IDiagramModelConnection) obj).getDiagramModel();
                if (dm instanceof IArchimateDiagramModel) {
                    IArchimateModel m = ((IArchimateDiagramModel) dm).getArchimateModel();
                    if (m != null) return m;
                }
            }
        }
        return null;
    }

    /**
     * Views whose names appear in the prompt (case-insensitive), longest names first to reduce false matches.
     */
    private static List<IArchimateDiagramModel> diagramsMentionedInPrompt(IArchimateModel model, String prompt) {
        if (model == null || prompt == null) return new ArrayList<>();
        String pl = prompt.trim().toLowerCase(Locale.ROOT);
        if (pl.isEmpty()) return new ArrayList<>();
        List<IArchimateDiagramModel> all = new ArrayList<>(ModelContextToXml.getAllDiagramModels(model));
        all.sort((a, b) -> Integer.compare(diagramNameLen(b), diagramNameLen(a)));
        Set<IArchimateDiagramModel> seen = new LinkedHashSet<>();
        List<IArchimateDiagramModel> out = new ArrayList<>();
        for (IArchimateDiagramModel dm : all) {
            String n = dm.getName();
            if (n == null) continue;
            String nl = n.trim().toLowerCase(Locale.ROOT);
            if (nl.length() < 4) continue;
            if (pl.contains(nl) && seen.add(dm)) {
                out.add(dm);
            }
        }
        return out;
    }

    private static int diagramNameLen(IArchimateDiagramModel d) {
        return d != null && d.getName() != null ? d.getName().length() : 0;
    }

    /**
     * Order diagrams for capped XML: open editor diagram first, then selection, then names explicitly
     * mentioned in the prompt. Prompt substring matches must not override what the user is viewing
     * (otherwise the first views in XML can be the wrong ones and fill the context limit).
     */
    private static List<IArchimateDiagramModel> mergeDiagramPriorities(IArchimateModel model, String prompt,
            List<IArchimateDiagramModel> fromSelection, IArchimateDiagramModel activeEditorDiagram) {
        List<IArchimateDiagramModel> fromPrompt = diagramsMentionedInPrompt(model, prompt);
        Set<IArchimateDiagramModel> seen = new LinkedHashSet<>();
        List<IArchimateDiagramModel> merged = new ArrayList<>();
        if (activeEditorDiagram != null && model != null && model.equals(activeEditorDiagram.getArchimateModel())) {
            if (seen.add(activeEditorDiagram)) {
                merged.add(activeEditorDiagram);
            }
        }
        if (fromSelection != null) {
            for (IArchimateDiagramModel d : fromSelection) {
                if (d != null && seen.add(d)) {
                    merged.add(d);
                }
            }
        }
        for (IArchimateDiagramModel d : fromPrompt) {
            if (d != null && model != null && model.equals(d.getArchimateModel()) && seen.add(d)) {
                merged.add(d);
            }
        }
        return merged;
    }

    private void bindEnterToSend(Text text, final boolean fromTools) {
        text.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.keyCode == SWT.CR || e.keyCode == SWT.KEYPAD_CR) {
                    if ((e.stateMask & SWT.SHIFT) == 0) {
                        e.doit = false;
                        onAskOrStop(fromTools);
                    }
                }
            }
        });
    }

    private Button createAskButton(Composite parent, final boolean fromTools) {
        Button button = new Button(parent, SWT.PUSH);
        button.setText("Ask ArchiGPT");
        button.setLayoutData(new GridData(SWT.END, SWT.CENTER, true, false));
        button.addSelectionListener(new SelectionAdapter() {
            @Override
            public void widgetSelected(SelectionEvent e) {
                onAskOrStop(fromTools);
            }
        });
        return button;
    }

    /** Stop only if this tab started the in-flight request; otherwise send from this tab when idle. */
    private void onAskOrStop(boolean fromTools) {
        if (currentJob != null) {
            boolean inFlightFromTools = inFlightResponseText == toolsResponseText;
            if (fromTools == inFlightFromTools) {
                onStopRequest();
            }
            return;
        }
        onSendPrompt(fromTools);
    }

    private void populateToolsRoleCombo() {
        if (toolsRoleCombo == null || toolsRoleCombo.isDisposed()) {
            return;
        }
        toolsRoleCombo.removeAll();
        String[] labels = ToolsCatalogSelection.roleLabels();
        for (int i = 0; i < labels.length; i++) {
            toolsRoleCombo.add(labels[i]);
        }
        toolsRoleCombo.select(0);
        toolsCatalog.selectRole(0);
        toolsRoleCombo.setToolTipText(toolsCatalog.role().tooltip());
    }

    private void populateToolsTaskCombo() {
        if (toolsTaskCombo == null || toolsTaskCombo.isDisposed()) {
            return;
        }
        toolsTaskCombo.removeAll();
        List<String> labels = toolsCatalog.taskLabels();
        for (int i = 0; i < labels.size(); i++) {
            toolsTaskCombo.add(labels.get(i));
        }
        toolsTaskCombo.select(toolsCatalog.taskIndex());
        toolsTaskCombo.setToolTipText(toolsCatalog.role().tooltip());
        if (toolsRoleCombo != null && !toolsRoleCombo.isDisposed()) {
            toolsRoleCombo.setToolTipText(toolsCatalog.role().tooltip());
        }
    }

    private PromptLibrary.Entry selectedPromptLibraryEntry() {
        return toolsCatalog.selectedTask();
    }

    private void onToolsRoleSelected() {
        int i = toolsRoleCombo != null && !toolsRoleCombo.isDisposed() ? toolsRoleCombo.getSelectionIndex() : 0;
        toolsCatalog.selectRole(i);
        populateToolsTaskCombo();
        setToolsPrompt(toolsCatalog.chosenPrompt());
    }

    private void onToolsTaskSelected() {
        int i = toolsTaskCombo != null && !toolsTaskCombo.isDisposed() ? toolsTaskCombo.getSelectionIndex() : 0;
        toolsCatalog.selectTask(i);
        setToolsPrompt(toolsCatalog.chosenPrompt());
    }

    private void setToolsPrompt(String text) {
        String t = text != null ? text : "";
        if (toolsPromptPreview != null && !toolsPromptPreview.isDisposed()) {
            toolsPromptPreview.setText(t);
        }
    }

    private void onStopRequest() {
        userRequestedCancel = true;
        Text dest = activeResponseWidget();
        if (dest != null && !dest.isDisposed()) {
            dest.setText("Cancelling…");
        }
        if (currentJob != null) {
            currentJob.cancel();
        }
        HttpURLConnection conn = currentConnectionRef != null ? currentConnectionRef.get() : null;
        if (conn != null) {
            try {
                conn.disconnect();
            } catch (Exception ignored) {
            }
        }
    }

    private static String truncate(String s, int maxLen) {
        if (s == null) return "";
        if (s.length() <= maxLen) return s;
        return s.substring(0, maxLen) + "\n\n... (truncated)";
    }

    /** True if the response text contains a full ArchiMate Open Exchange model XML document. */
    private static boolean isFullModelXml(String text) {
        if (text == null) return false;
        return text.contains("<?xml") && text.contains("<model") && (text.contains("archimateModel") || text.contains("archimate"));
    }

    /** Extract the first complete Open Exchange XML document from the response, or return the full text. */
    private static String extractFullModelXml(String response) {
        if (response == null) return "";
        int xmlStart = response.indexOf("<?xml");
        if (xmlStart < 0) return response;
        int modelEnd = response.indexOf("</model>", xmlStart);
        if (modelEnd < 0) return response;
        return response.substring(xmlStart, modelEnd + "</model>".length()).trim();
    }

    private void onSaveAsResponse() {
        if (responseText == null || responseText.isDisposed()) return;
        String content = responseText.getText();
        if (content == null || content.isEmpty()) return;
        String toSave = isFullModelXml(content) ? extractFullModelXml(content) : content;
        org.eclipse.swt.widgets.Shell shell = getViewSite().getShell();
        if (shell == null) return;
        FileDialog dialog = new FileDialog(shell, SWT.SAVE);
        dialog.setFilterNames(new String[] { "ArchiMate model (.archimate)", "XML files (*.xml)", "All files (*.*)" });
        dialog.setFilterExtensions(new String[] { "*.archimate", "*.xml", "*.*" });
        dialog.setFileName("model.archimate");
        String path = dialog.open();
        if (path == null || path.isEmpty()) return;
        try {
            Files.write(new File(path).toPath(), toSave.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            responseText.getDisplay().asyncExec(() -> {
                org.eclipse.swt.widgets.MessageBox box = new org.eclipse.swt.widgets.MessageBox(shell, SWT.ICON_ERROR | SWT.OK);
                box.setMessage("Could not save file: " + e.getMessage());
                box.setText("Save failed");
                box.open();
            });
        }
    }

    private IStructuredSelection resolveModelSelection() {
        try {
            IWorkbenchWindow window = getViewSite() != null ? getViewSite().getWorkbenchWindow() : null;
            if (window != null) {
                if (window.getSelectionService() != null) {
                    ISelection current = window.getSelectionService().getSelection();
                    if (SelectionContextBuilder.isModelSelection(current)) {
                        return SelectionContextBuilder.unwrapStructuredSelection((IStructuredSelection) current);
                    }
                }
                IWorkbenchPage page = window.getActivePage();
                if (page != null) {
                    IEditorPart editor = page.getActiveEditor();
                    if (editor != null && editor.getSite() != null && editor.getSite().getSelectionProvider() != null) {
                        ISelection editorSel = editor.getSite().getSelectionProvider().getSelection();
                        if (SelectionContextBuilder.isModelSelection(editorSel)) {
                            return SelectionContextBuilder.unwrapStructuredSelection((IStructuredSelection) editorSel);
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return lastModelSelection;
    }

    private Text activeResponseWidget() {
        if (inFlightResponseText != null && !inFlightResponseText.isDisposed()) {
            return inFlightResponseText;
        }
        return responseText;
    }

    private void onSendPrompt(boolean fromTools) {
        Text promptWidget = fromTools ? toolsPromptPreview : promptText;
        Text destResponse = fromTools ? toolsResponseText : responseText;
        if (promptWidget == null || promptWidget.isDisposed() || destResponse == null || destResponse.isDisposed()) {
            return;
        }
        String prompt = promptWidget.getText().trim();
        if (prompt.isEmpty()) {
            destResponse.setText(fromTools ? "Select a task or enter a prompt." : "Please enter a prompt.");
            return;
        }
        if (IEditorModelManager.INSTANCE.getModels().isEmpty()) {
            destResponse.setText("Open an ArchiMate model first. ArchiGPT will use it as context.");
            return;
        }
        try {
            LlmClientFactory.validateConfiguration();
        } catch (IllegalArgumentException ex) {
            destResponse.setText(ex.getMessage());
            return;
        }

        IStructuredSelection selectionCandidate = resolveModelSelection();

        IWorkbenchWindow windowEarly = getViewSite() != null ? getViewSite().getWorkbenchWindow() : null;
        List<IArchimateModel> openModels = IEditorModelManager.INSTANCE.getModels();
        IArchimateModel model = resolveActiveModel(windowEarly, selectionCandidate, lastModelSelection, openModels);

        IStructuredSelection selectionToUse = selectionCandidate;
        if (selectionToUse != null) {
            selectionToUse = SelectionContextBuilder.unwrapStructuredSelection(selectionToUse);
        }
        if (selectionToUse != null && model != null) {
            IArchimateModel selModel = getModelFromStructuredSelection(selectionToUse);
            if (selModel != null && !selModel.equals(model)) {
                selectionToUse = null;
                lastModelSelection = null;
            }
        }

        String selectionContextBase = selectionToUse != null ? SelectionContextBuilder.buildFromStructuredSelection(selectionToUse) : "";
        IArchimateDiagramModel activeDiagram = resolveTargetDiagram(selectionToUse, model, windowEarly);

        String selectionContext = selectionContextBase;
        if (activeDiagram != null) {
            String dn = activeDiagram.getName() != null && !activeDiagram.getName().isEmpty()
                    ? activeDiagram.getName() : "(unnamed)";
            String focusLine = "Primary diagram (open in editor): \"" + dn
                    + "\". For questions about \"this\" diagram or view, use that diagram's <view> in the XML above.\n\n";
            selectionContext = focusLine + (selectionContextBase != null && !selectionContextBase.isEmpty() ? selectionContextBase : "");
        }
        final String promptFinal = prompt;
        final PromptLibrary.Entry selectedTool = ToolsCatalogSelection.toolForRequest(fromTools,
                selectedPromptLibraryEntry());
        if (model != null) {
            String findings = CatalogHygiene.findingsFor(model, selectedTool, promptFinal);
            if (findings != null && !findings.isEmpty()) {
                selectionContext = findings + (selectionContext != null && !selectionContext.isEmpty()
                        ? "\n" + selectionContext : "");
            }
        }
        final String selectionContextFinal = selectionContext;
        final String skillBodyFinal = selectedTool != null ? selectedTool.skillBody : "";
        final boolean analysisOnly = selectedTool != null && !selectedTool.analysisOnly
                ? false
                : AnalysisPromptIntent.likelyAnalysisOnly(promptFinal);
        final String ollamaModelResolved = LlmContextConfig.resolveOllamaModel(
                ollamaModelCombo != null && !ollamaModelCombo.isDisposed() ? ollamaModelCombo.getText() : "");
        persistOllamaBaseUrlFromField();
        persistNumCtxFromField();
        final String ollamaBaseUrlResolved = currentOllamaBaseUrl();

        // Ollama: discover context (POST /api/show) unless -Darchigpt.ollamaNumCtx is set; size XML to leave reply headroom.
        // External providers (Window > Preferences > ArchiGPT): use the "estimated context" preference instead.
        final boolean useOllama = ArchiGPTPreferences.isOllama();
        int reportedOllamaCtx = lastReportedCtx;
        if (useOllama) {
            try {
                reportedOllamaCtx = new OllamaClient(ollamaBaseUrlResolved, ollamaModelResolved).fetchReportedContextTokens();
                lastReportedCtx = reportedOllamaCtx;
            } catch (IOException ignored) {
            }
        }
        final boolean useModelMax = isUseModelMaxSelected();
        final int uiNumCtx = parseContextSizeField();
        final int numCtxForOllama = useOllama
                ? LlmContextConfig.resolveOllamaNumCtx(reportedOllamaCtx, uiNumCtx, useModelMax)
                : ArchiGPTPreferences.getEstimatedContextTokens();
        // Ollama takes num_ctx; external APIs take a max output token count.
        final int completionParam = useOllama ? numCtxForOllama : ArchiGPTPreferences.getMaxOutputTokens();
        int overheadEstimate = UserMessageBuilder.estimateNonXmlOverheadChars(selectionContextFinal, promptFinal,
                skillBodyFinal);
        final int maxXmlChars = LlmContextConfig.resolveMaxXmlChars(numCtxForOllama,
                ArchiMateSystemPrompt.SYSTEM_PROMPT.length(), overheadEstimate);

        List<IFolder> priorityFolders = getPriorityFoldersFromSelection(selectionToUse, model);
        List<IArchimateDiagramModel> priorityDiagrams = mergeDiagramPriorities(model, promptFinal,
                getPriorityDiagramsFromSelection(selectionToUse, model), activeDiagram);
        final String fullModelXml = model != null
                ? ModelContextToXml.toXml(model, 0, priorityFolders, priorityDiagrams)
                : "";
        int fullXmlLength = fullModelXml.length();

        boolean useChunkedAnalysis = LlmContextConfig.chunkedAnalysisEnabled()
                && analysisOnly
                && fullXmlLength > maxXmlChars;
        List<ModelContextChunkPlanner.PlannedChunk> plannedChunks = null;
        boolean usedSemanticChunks = false;
        boolean diagramChunkFilterApplied = false;
        if (useChunkedAnalysis && model != null) {
            if (LlmContextConfig.semanticChunkedAnalysisEnabled()) {
                plannedChunks = ModelContextChunkPlanner.plan(model, maxXmlChars, priorityFolders, priorityDiagrams);
                usedSemanticChunks = plannedChunks != null && !plannedChunks.isEmpty();
            }
            if (plannedChunks == null || plannedChunks.isEmpty()) {
                List<String> legacy = ModelXmlChunker.split(fullModelXml, maxXmlChars);
                plannedChunks = new ArrayList<>();
                for (String s : legacy) {
                    plannedChunks.add(new ModelContextChunkPlanner.PlannedChunk("XML excerpt", s));
                }
                usedSemanticChunks = false;
            } else if (plannedChunks.size() > ModelXmlChunker.MAX_CHUNKS) {
                List<String> legacy = ModelXmlChunker.split(fullModelXml, maxXmlChars);
                plannedChunks = new ArrayList<>();
                for (String s : legacy) {
                    plannedChunks.add(new ModelContextChunkPlanner.PlannedChunk("XML excerpt", s));
                }
                usedSemanticChunks = false;
            }
            if (plannedChunks != null && !plannedChunks.isEmpty() && activeDiagram != null) {
                String dname = activeDiagram.getName();
                if (dname != null && !dname.trim().isEmpty()) {
                    int before = plannedChunks.size();
                    List<ModelContextChunkPlanner.PlannedChunk> filtered = ModelContextChunkPlanner
                            .filterChunksForPrimaryDiagram(plannedChunks, activeDiagram);
                    if (filtered.size() < before) {
                        plannedChunks = new ArrayList<>(filtered);
                        diagramChunkFilterApplied = true;
                    }
                }
            }
            if (plannedChunks.size() <= 1) {
                useChunkedAnalysis = false;
                usedSemanticChunks = false;
            }
        }
        ModelContextChunkPlanner.PlannedChunk singleAnalysisChunk = null;
        if (!useChunkedAnalysis && plannedChunks != null && plannedChunks.size() == 1) {
            singleAnalysisChunk = plannedChunks.get(0);
        }
        if (plannedChunks != null && plannedChunks.size() <= 1) {
            plannedChunks = null;
        }
        final boolean chunkedAnalysis = useChunkedAnalysis;
        final List<ModelContextChunkPlanner.PlannedChunk> analysisPlannedChunks = plannedChunks;
        final String analysisModelDigest = chunkedAnalysis && model != null ? ModelContextDigest.toPlainText(model) : "";
        final boolean analysisChunksSemantic = usedSemanticChunks;
        final boolean primaryDiagramChunkFilterApplied = diagramChunkFilterApplied;

        String modelXmlForRequest;
        ModelContextToXml.BudgetedXml budgetedXml = null;
        if (model == null) {
            modelXmlForRequest = "";
        } else if (!chunkedAnalysis) {
            if (singleAnalysisChunk != null) {
                modelXmlForRequest = singleAnalysisChunk.xml;
            } else {
                budgetedXml = ModelContextToXml.toXmlWithinBudget(model, maxXmlChars, priorityFolders, priorityDiagrams);
                modelXmlForRequest = budgetedXml.xml;
            }
        } else if (analysisPlannedChunks != null && !analysisPlannedChunks.isEmpty()) {
            modelXmlForRequest = analysisPlannedChunks.get(0).xml;
        } else {
            modelXmlForRequest = "";
        }

        // Show exactly what we send in the GUI so the user can verify the model is included
        int xmlLen = modelXmlForRequest != null ? modelXmlForRequest.length() : 0;
        final String truncationWarning = budgetedXml != null ? budgetedXml.warningText() : "";
        StringBuilder summary = new StringBuilder();
        if (!truncationWarning.isEmpty()) {
            summary.append(truncationWarning).append("\n\n");
        }
        summary.append("Payload order: model XML first (views before folders within the cap), then your request.\n\n");
        if (model != null) {
            summary.append("Active model sent to Ollama: \"").append(model.getName() != null ? model.getName() : "").append("\"\n\n");
        }
        summary.append("Prompt: ").append(promptFinal).append("\n\n");
        if (selectedTool != null) {
            summary.append("Tool: ").append(selectedTool.comboLabel()).append(" (").append(selectedTool.id)
                    .append(selectedTool.analysisOnly ? ", report only" : ", apply to model").append(")\n\n");
        }
        summary.append("Selection context: ").append(selectionContextFinal != null && !selectionContextFinal.isEmpty() ? selectionContextFinal.trim() : "(none)").append("\n\n");
        if (!useOllama) {
            summary.append("LLM provider: ").append(ArchiGPTPreferences.providerDisplayName())
                    .append(". Model: ").append(ArchiGPTPreferences.getProviderModel())
                    .append(". Estimated input context (for XML cap): ").append(numCtxForOllama).append(" tokens")
                    .append(". Max output tokens: ").append(completionParam).append(".\n")
                    .append("Your prompts and model XML are sent to this external service (change it in Window → Preferences → ArchiGPT).\n\n");
        } else {
        summary.append("Ollama server: ").append(ollamaBaseUrlResolved);
        if (LlmContextConfig.hasExplicitOllamaBaseUrl()) {
            summary.append(" (from -D").append(LlmContextConfig.PROP_OLLAMA_BASE_URL).append("; overrides the view field)");
        }
        summary.append("\nOllama model: ").append(ollamaModelResolved);
        if (LlmContextConfig.hasExplicitOllamaModel()) {
            summary.append(" (from -D").append(LlmContextConfig.PROP_OLLAMA_MODEL).append("; overrides the view field)");
        }
        summary.append("\n\nOllama: ");
        if (LlmContextConfig.hasExplicitOllamaNumCtx()) {
            summary.append("num_ctx=").append(numCtxForOllama).append(" (manual -D").append(LlmContextConfig.PROP_OLLAMA_NUM_CTX).append(")");
        } else if (reportedOllamaCtx > 0) {
            summary.append("/api/show reports ").append(reportedOllamaCtx).append(" max context tokens; requesting num_ctx=")
                    .append(numCtxForOllama);
            if (reportedOllamaCtx > numCtxForOllama) {
                if (useModelMax) {
                    summary.append(" (clamped to ArchiGPT maximum of ").append(LlmContextConfig.OLLAMA_NUM_CTX_MAX)
                            .append(")");
                } else {
            summary.append(" (below Ollama max; enable Use model max on the Settings tab or type a larger Context size)");
                }
            }
        } else {
            summary.append("could not read context from /api/show; using num_ctx=").append(numCtxForOllama)
                    .append(" (set Context size on the Settings tab, or -D").append(LlmContextConfig.PROP_OLLAMA_NUM_CTX)
                    .append(" to override)");
        }
        }
        summary.append(useOllama ? ". Max model XML chars=" : "Max model XML chars=").append(maxXmlChars);
        if (LlmContextConfig.hasExplicitMaxXmlChars()) {
            summary.append(" (-D").append(LlmContextConfig.PROP_MAX_XML_CHARS).append(")");
        } else {
            summary.append(" (auto: context minus system prompt, wrappers, and ~").append(LlmContextBudget.DEFAULT_REPLY_RESERVE_TOKENS)
                    .append(" token reply reserve)");
        }
        if (useOllama) {
        int ollamaReadTimeoutMs = LlmContextConfig.resolveOllamaReadTimeoutMs(numCtxForOllama);
        summary.append("\nOllama HTTP read timeout: ");
        if (ollamaReadTimeoutMs == 0) {
            summary.append("unlimited (-D").append(LlmContextConfig.PROP_OLLAMA_READ_TIMEOUT_MS).append("=0)");
        } else {
            summary.append(ollamaReadTimeoutMs / 1000).append(" s");
            if (!LlmContextConfig.hasExplicitOllamaReadTimeout()) {
                if (numCtxForOllama > LlmContextConfig.DEFAULT_OLLAMA_REPORTED_CTX_CAP) {
                    summary.append(" (scaled with num_ctx; override with -D")
                            .append(LlmContextConfig.PROP_OLLAMA_READ_TIMEOUT_MS).append(")");
                } else {
                    summary.append(" (default). If you see \"Read timed out\", increase -D")
                            .append(LlmContextConfig.PROP_OLLAMA_READ_TIMEOUT_MS).append(" in Archi.ini vmargs.");
                }
            } else {
                summary.append(" (-D").append(LlmContextConfig.PROP_OLLAMA_READ_TIMEOUT_MS).append(")");
            }
        }
        }
        if (chunkedAnalysis && analysisPlannedChunks != null) {
            summary.append("\nChunked analysis: ").append(analysisPlannedChunks.size()).append(" sequential requests (plain text only)");
            if (analysisChunksSemantic) {
                summary.append("; chunks by folder/view; full-model digest prepended to each request");
            } else {
                summary.append("; chunks by fixed-size splits of the full XML (folder/view chunking disabled or unavailable)");
            }
            summary.append(". A model digest is prepended to each chunked request.");
            if (primaryDiagramChunkFilterApplied) {
                summary.append("\nA diagram was open in the editor: excerpts were limited to chunk(s) that contain that view, so the model is not asked about diagram content on folder-only XML.");
            }
            summary.append("\nDebug XML preview: lists the full user message for every excerpt (same system prompt each time).");
        }
        summary.append("\n\nModel XML: ");
        if (chunkedAnalysis) {
            summary.append("excerpt 1/").append(analysisPlannedChunks != null ? analysisPlannedChunks.size() : 0)
                    .append(" also at start of debug transcript below (").append(xmlLen).append(" chars; full serialized model ")
                    .append(fullXmlLength).append(" chars). ");
        } else {
            summary.append(xmlLen).append(" characters sent (see box below). ");
        }
        if (xmlLen > 0 && modelXmlForRequest != null) {
            String preview = modelXmlForRequest.length() > 120 ? modelXmlForRequest.substring(0, 120) + "…" : modelXmlForRequest;
            summary.append("Starts with: ").append(preview.replace("\n", " "));
        } else if (!chunkedAnalysis) {
            summary.append("(No model open or model empty — open an ArchiMate model so its XML is sent to the LLM.)");
        }
        if (!chunkedAnalysis && fullXmlLength > xmlLen) {
            summary.append("\n[Full model is ").append(fullXmlLength).append(" chars; single-request cap ").append(maxXmlChars)
                    .append(" — use analysis-style prompt for multi-excerpt pass, or -D").append(LlmContextConfig.PROP_MAX_XML_CHARS).append(".]");
        }
        if (xmlPreviewText != null && !xmlPreviewText.isDisposed()) {
            if (chunkedAnalysis && analysisPlannedChunks != null && !analysisPlannedChunks.isEmpty()) {
                xmlPreviewText.setText(buildChunkedOllamaDebugPreview(analysisModelDigest, analysisPlannedChunks,
                        selectionContextFinal, promptFinal, skillBodyFinal, MAX_CHUNKED_DEBUG_PREVIEW_CHARS));
            } else {
                xmlPreviewText.setText(modelXmlForRequest != null ? modelXmlForRequest : "");
            }
        }
        final IFolder targetFolder = resolveTargetFolder(selectionToUse, model);
        final IArchimateDiagramModel targetDiagram = activeDiagram;
        final IArchimateModel modelForImport = model;

        final String userMessage = chunkedAnalysis ? ""
                : UserMessageBuilder.buildUserMessage(selectionContextFinal, modelXmlForRequest, promptFinal,
                        skillBodyFinal);
        if (!chunkedAnalysis && useOllama) {
            summary.append(LlmContextConfig.contextPerformanceWarning(fullXmlLength, xmlLen, userMessage.length(),
                    ArchiMateSystemPrompt.SYSTEM_PROMPT.length(), numCtxForOllama));
        }
        if (whatWasSentSummaryText != null && !whatWasSentSummaryText.isDisposed()) {
            whatWasSentSummaryText.setText(summary.toString());
        }

        final Text responseWidget = destResponse;
        inFlightResponseText = destResponse;
        userRequestedCancel = false;
        currentConnectionRef = new AtomicReference<>();
        setRequestInProgress(true);
        destResponse.setText("Connecting to " + ArchiGPTPreferences.providerDisplayName() + "…");

        currentJob = new Job("ArchiGPT – " + ArchiGPTPreferences.providerDisplayName()) {
            private void updateStatus(String message) {
                Display.getDefault().asyncExec(() -> {
                    if (responseWidget != null && !responseWidget.isDisposed()) {
                        responseWidget.setText(message);
                    }
                });
            }

            private void finishRequest(String message) {
                final String shown = truncationWarning.isEmpty() || message == null || message.startsWith("Cancelled")
                        ? message
                        : truncationWarning + "\n\n" + message;
                Display.getDefault().asyncExec(() -> {
                    if (responseWidget != null && !responseWidget.isDisposed()) {
                        responseWidget.setText(shown);
                    }
                    if (saveAsButton != null && !saveAsButton.isDisposed()) {
                        boolean fromMainTab = responseWidget == responseText;
                        saveAsButton.setEnabled(fromMainTab && isFullModelXml(message));
                    }
                    setRequestInProgress(false);
                    currentJob = null;
                    inFlightResponseText = null;
                });
            }

            @Override
            protected IStatus run(IProgressMonitor monitor) {
                String raw = null;
                String toShow = "";
                try {
                    LLMClient client = useOllama ? new OllamaClient(ollamaBaseUrlResolved, ollamaModelResolved)
                            : LlmClientFactory.createClient();
                    if (!client.checkConnection()) {
                        finishRequest(useOllama
                                ? "Cannot reach Ollama at " + ollamaBaseUrlResolved
                                        + ". Is Ollama running and reachable? For a LAN server, set the URL in Settings and ensure that host listens on the network (e.g. OLLAMA_HOST=0.0.0.0)."
                                : "Cannot reach " + client.endpointSummary()
                                        + ". Check Window → Preferences → ArchiGPT (base URL, API key, model).");
                        return Status.OK_STATUS;
                    }
                    updateStatus("Connection OK. Sending request to " + ArchiGPTPreferences.providerDisplayName()
                            + ". Waiting for response (this may take a minute)…");
                    try {
                        if (analysisPlannedChunks != null && !analysisPlannedChunks.isEmpty()) {
                            StringBuilder acc = new StringBuilder();
                            for (int i = 0; i < analysisPlannedChunks.size(); i++) {
                                if (userRequestedCancel || monitor.isCanceled()) {
                                    finishRequest("Cancelled.");
                                    return Status.CANCEL_STATUS;
                                }
                                ModelContextChunkPlanner.PlannedChunk pc = analysisPlannedChunks.get(i);
                                String scope = pc.title != null && !pc.title.isEmpty() ? " — " + pc.title : "";
                                updateStatus("Analysis excerpt " + (i + 1) + "/" + analysisPlannedChunks.size() + scope + " — Ollama…");
                                String chunkUser = ChunkAnalysisPrompt.buildChunkUserMessage(analysisModelDigest, pc.title, pc.xml,
                                        i + 1, analysisPlannedChunks.size(), selectionContextFinal, promptFinal, skillBodyFinal);
                                String part = client.generateWithSystemPrompt(ChunkAnalysisPrompt.SYSTEM_PROMPT, chunkUser,
                                        currentConnectionRef, completionParam);
                                acc.append("--- Excerpt ").append(i + 1).append("/").append(analysisPlannedChunks.size());
                                if (pc.title != null && !pc.title.isEmpty()) {
                                    acc.append(" (").append(pc.title).append(")");
                                }
                                acc.append(" ---\n\n").append(part).append("\n\n");
                            }
                            String combined = acc.toString().trim();
                            finishRequest("Analysis result (" + analysisPlannedChunks.size()
                                    + " excerpts; large model sent in multiple passes):\n\n" + combined);
                            return Status.OK_STATUS;
                        }
                        raw = client.generateWithSystemPrompt(ArchiMateSystemPrompt.SYSTEM_PROMPT, userMessage, currentConnectionRef,
                                completionParam);
                    } catch (IOException e) {
                        if (userRequestedCancel || monitor.isCanceled()) {
                            finishRequest("Cancelled. Ollama request stopped.");
                            return Status.CANCEL_STATUS;
                        }
                        throw e;
                    }
                    if (userRequestedCancel || monitor.isCanceled()) {
                        finishRequest("Cancelled.");
                        return Status.CANCEL_STATUS;
                    }
                    updateStatus("Response received. Parsing and validating…");
                    ArchiMateLLMResult parsed = ArchiMateLLMResultParser.parse(raw);
                    boolean hasDiagram = parsed.getDiagram() != null && parsed.getDiagram().getName() != null && !parsed.getDiagram().getName().isEmpty();
                    boolean hasImportData = !parsed.getElements().isEmpty() || !parsed.getRelationships().isEmpty()
                            || !parsed.getRemoveElementIds().isEmpty() || !parsed.getRemoveRelationshipIds().isEmpty()
                            || !parsed.getRemoveDiagramNames().isEmpty()
                            || !parsed.getRemoveElementFromDiagramIds().isEmpty() || !parsed.getRemoveRelationshipFromDiagramIds().isEmpty()
                            || hasDiagram;
                    if (parsed.getError() != null && !parsed.getError().isEmpty()) {
                        toShow = "LLM reported: " + parsed.getError() + "\n\nRaw LLM response:\n" + truncate(raw, 4000);
                    } else if (!hasImportData) {
                        toShow = "Analysis result:\n\n" + raw;
                    } else {
                        List<String> errors = ArchiMateSchemaValidator.validate(parsed);
                        if (!errors.isEmpty()) {
                            toShow = "Validation failed (ArchiMate 3.2 schema):\n\n" + String.join("\n", errors)
                                    + "\n\nRaw LLM response:\n" + truncate(raw, 4000);
                        } else {
                            final ArchiMateLLMResult resultToImport = parsed;
                            final String[] importMessage = new String[1];
                            Display.getDefault().syncExec(() -> {
                                List<IArchimateModel> open = IEditorModelManager.INSTANCE.getModels();
                                if (open.isEmpty()) {
                                    int addEl = resultToImport.getElements().size(), addRel = resultToImport.getRelationships().size();
                                    int remEl = resultToImport.getRemoveElementIds().size(), remRel = resultToImport.getRemoveRelationshipIds().size();
                                    int remDiag = resultToImport.getRemoveDiagramNames().size();
                                    int remFromDiagEl = resultToImport.getRemoveElementFromDiagramIds().size();
                                    int remFromDiagRel = resultToImport.getRemoveRelationshipFromDiagramIds().size();
                                    importMessage[0] = "No open model to import into.\n\nParsed: " + addEl + " elements, " + addRel + " relationships to add; " + remEl + " elements, " + remRel + " relationships to remove from model; " + remFromDiagEl + " elements, " + remFromDiagRel + " relationships to remove from diagram only; " + remDiag + " diagrams to remove.";
                                } else if (modelForImport == null || !isInOpenList(modelForImport, open)) {
                                    importMessage[0] = "The ArchiMate model used for this request is no longer open; import skipped. Open the model and run the request again.";
                                } else {
                                    IArchimateModel model = modelForImport;
                                    boolean droppedLlmDiagram = DiagramCreationIntent.retargetDiagramToOpenView(
                                            resultToImport, targetDiagram, promptFinal);
                                    ArchiMateLLMImporter.ImportStats stats = ArchiMateLLMImporter.importIntoModel(resultToImport, model, targetFolder, targetDiagram);
                                    StringBuilder where = new StringBuilder();
                                    if (targetFolder != null) {
                                        where.append(" into selected folder \"").append(targetFolder.getName()).append("\"");
                                    }
                                    if (targetDiagram != null) {
                                        if (where.length() > 0) where.append(" and");
                                        where.append(" added to view \"").append(targetDiagram.getName()).append("\"");
                                    }
                                    if (!droppedLlmDiagram && resultToImport.getDiagram() != null
                                            && resultToImport.getDiagram().getName() != null) {
                                        if (where.length() > 0) where.append(".");
                                        where.append(" Created new view \"").append(resultToImport.getDiagram().getName()).append("\"");
                                    }
                                    if (where.length() > 0) where.insert(0, " ");
                                    int addEl = stats.getCreatedElements(), addRel = stats.getCreatedRelationships();
                                    int renamedEl = stats.getRenamedElements();
                                    int renamedRel = stats.getRenamedRelationships();
                                    int documented = stats.getUpdatedDocumentation();
                                    int addedToView = stats.getAddedToView();
                                    int remEl = resultToImport.getRemoveElementIds().size(), remRel = resultToImport.getRemoveRelationshipIds().size();
                                    int remDiag = resultToImport.getRemoveDiagramNames().size();
                                    int remFromDiagEl = resultToImport.getRemoveElementFromDiagramIds().size();
                                    int remFromDiagRel = resultToImport.getRemoveRelationshipFromDiagramIds().size();
                                    String action = "Imported into model \"" + model.getName() + "\"" + where;
                                    if (droppedLlmDiagram) {
                                        action += " The reply included a new \"diagram\" block; it was applied to the open view instead of creating another canvas.";
                                    }
                                    boolean named = renamedEl > 0 || renamedRel > 0;
                                    if (renamedEl > 0) action += ": renamed " + renamedEl + " element(s).";
                                    if (renamedRel > 0) action += (renamedEl > 0 ? " " : ": ") + "renamed " + renamedRel + " relationship(s).";
                                    if (addEl > 0 || addRel > 0) action += (named ? " " : ": ") + addEl + " elements, " + addRel + " relationships added.";
                                    if (addedToView > 0) action += (named || addEl > 0 || addRel > 0 ? " " : ": ") + "placed " + addedToView + " item(s) on the view.";
                                    if (documented > 0) action += (named || addEl > 0 || addRel > 0 || addedToView > 0 ? " " : ": ") + "updated documentation on " + documented + " concept(s).";
                                    if (remEl > 0 || remRel > 0) action += (named || addEl > 0 || addRel > 0 || addedToView > 0 || documented > 0 ? " " : ": ") + "Removed " + remEl + " elements, " + remRel + " relationships from model.";
                                    if (remFromDiagEl > 0 || remFromDiagRel > 0) action += (named || addEl > 0 || addRel > 0 || addedToView > 0 || documented > 0 || remEl > 0 || remRel > 0 ? " " : ": ") + "Removed " + remFromDiagEl + " element(s), " + remFromDiagRel + " relationship(s) from diagram only.";
                                    if (remDiag > 0) action += (named || addEl > 0 || addRel > 0 || addedToView > 0 || documented > 0 || remEl > 0 || remRel > 0 || remFromDiagEl > 0 || remFromDiagRel > 0 ? " " : ": ") + "Removed " + remDiag + " diagram(s).";
                                    boolean diagramCreated = !droppedLlmDiagram && resultToImport.getDiagram() != null
                                            && resultToImport.getDiagram().getName() != null
                                            && !resultToImport.getDiagram().getName().isEmpty();
                                    importMessage[0] = (named || addEl > 0 || addRel > 0 || addedToView > 0 || documented > 0 || remEl > 0 || remRel > 0 || remDiag > 0 || remFromDiagEl > 0 || remFromDiagRel > 0 || diagramCreated) ? action : "No changes applied.";
                                }
                            });
                            toShow = importMessage[0] + "\n\nRaw LLM response:\n" + truncate(raw, 4000);
                        }
                    }
                } catch (IOException e) {
                    if (userRequestedCancel || monitor.isCanceled()) {
                        finishRequest("Cancelled. Ollama request stopped.");
                        return Status.CANCEL_STATUS;
                    }
                    String err = e.getMessage() != null ? e.getMessage() : "";
                    String errLower = err.toLowerCase(Locale.ROOT);
                    if (!useOllama) {
                        toShow = "Error: " + err + "\n\nCheck Window → Preferences → ArchiGPT: API key, HTTPS base URL, and model id. HTTP 401 usually means an invalid API key.";
                        if (errLower.contains("timed out")) {
                            toShow += "\n\nYou can raise -D" + LlmContextConfig.PROP_OLLAMA_READ_TIMEOUT_MS + " in Archi.ini (vmargs) for longer completions.";
                        }
                    } else {
                    toShow = "Error: " + err + "\n\nEnsure Ollama is running (e.g. ollama serve) and the model is available (e.g. ollama run " + ollamaModelResolved + ").";
                    if (errLower.contains("timed out")) {
                        toShow += "\n\nLarge num_ctx (" + numCtxForOllama
                                + ") makes Ollama allocate a KV cache of that size before it starts generating, which often exceeds a short HTTP timeout. "
                                + "On the Settings tab, uncheck Use model max or type a smaller Context size (32768 or 65536). "
                                + "Ollama max is the model's architecture limit from this server, not a size that always fits in VRAM. "
                                + "To wait longer, set -D" + LlmContextConfig.PROP_OLLAMA_READ_TIMEOUT_MS + "=0 in Archi.ini (vmargs).";
                    } else if (errLower.contains("memory") || errLower.contains("out of mem") || errLower.contains("cuda")) {
                        toShow += "\n\nOllama could not allocate num_ctx=" + numCtxForOllama
                                + " for this model. That value is the architecture maximum from /api/show. Uncheck Use model max on the Settings tab and try 32768 or 65536.";
                    }
                    }
                    if (raw != null) {
                        toShow += "\n\nRaw LLM response:\n" + truncate(raw, 4000);
                    }
                } catch (Throwable t) {
                    toShow = "Error while parsing or importing: " + t.getMessage()
                            + (raw != null ? "\n\nRaw LLM response:\n" + truncate(raw, 4000) : "");
                }
                String responseOnly = toShow != null ? toShow : "";
                finishRequest(responseOnly);
                return Status.OK_STATUS;
            }
        };
        currentJob.schedule();
    }

    /**
     * Full user message for each chunked analysis call (matches what is sent to Ollama) for the Debug XML preview.
     */
    private static String buildChunkedOllamaDebugPreview(String digest,
            List<ModelContextChunkPlanner.PlannedChunk> chunks, String selectionContext, String prompt,
            String skillBody, int maxChars) {
        if (chunks == null || chunks.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Each Ollama request uses the same system prompt (ChunkAnalysisPrompt.SYSTEM_PROMPT in plugin source).\n\n");
        int n = chunks.size();
        for (int i = 0; i < n; i++) {
            String header = "════════ USER MESSAGE — excerpt " + (i + 1) + "/" + n + " ════════\n";
            if (sb.length() + header.length() > maxChars - 64) {
                sb.append("\n… [preview truncated at ").append(maxChars).append(" characters]\n");
                break;
            }
            sb.append(header);
            ModelContextChunkPlanner.PlannedChunk pc = chunks.get(i);
            String um = ChunkAnalysisPrompt.buildChunkUserMessage(digest, pc.title, pc.xml, i + 1, n, selectionContext,
                    prompt, skillBody);
            if (sb.length() + um.length() > maxChars) {
                int take = maxChars - sb.length() - 32;
                if (take > 0) {
                    sb.append(um, 0, take);
                }
                sb.append("\n… [truncated]\n");
                break;
            }
            sb.append(um).append("\n\n");
        }
        return sb.toString();
    }

    @Override
    public void setFocus() {
        if (promptText != null && !promptText.isDisposed()) {
            promptText.setFocus();
        }
    }
}
