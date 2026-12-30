package com.k7sunny.nexv1;

import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import androidx.recyclerview.widget.RecyclerView;
import java.util.List;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.slider.Slider;
import java.io.File;

public class SettingsActivity extends AppCompatActivity {

    private PreferenceManager preferenceManager;
    private ModelManager modelManager;
    private ModelDownloadCoordinator downloadCoordinator;
    private AIManager aiManager;
    private ModelDownloadCoordinator.Status lastHandledDownloadStatus = ModelDownloadCoordinator.Status.IDLE;
    private final ModelDownloadCoordinator.Listener downloadListener = this::onDownloadStateChanged;

    private ModelAdapter modelAdapter;

    // UI elements for download status
    private MaterialCardView cardDownloadManager;
    private TextView tvDownloadTitle;
    private TextView tvDownloadStatus;
    private LinearProgressIndicator pbDownloadProgress;
    private MaterialButton btnActionDownload;
    private MaterialButton btnCancelDownload;

    private static final String TAG_DOWNLOAD = "SettingsDownload";

    private TextView tvPersonaSummary;
    private TextView tvMaxTokensVal;
    private Slider sliderMaxTokens;
    private TextView tvTemperatureVal;
    private Slider sliderTemperature;
    private TextView tvContextWindowVal;
    private Slider sliderContextWindow;
    private TextView tvThinkingModeVal;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_settings);

        preferenceManager = new PreferenceManager(this);
        modelManager = new ModelManager(this);
        if (getApplication() instanceof NexApplication) {
            NexApplication app = (NexApplication) getApplication();
            downloadCoordinator = app.getDownloadCoordinator();
            aiManager = app.getAiManager();
        } else {
            downloadCoordinator = new ModelDownloadCoordinator(this);
            aiManager = null;
        }

        tvPersonaSummary = findViewById(R.id.tv_persona_summary);
        tvMaxTokensVal = findViewById(R.id.tv_max_tokens_val);
        sliderMaxTokens = findViewById(R.id.slider_max_tokens);
        tvTemperatureVal = findViewById(R.id.tv_temperature_val);
        sliderTemperature = findViewById(R.id.slider_temperature);
        tvContextWindowVal = findViewById(R.id.tv_context_window_val);
        sliderContextWindow = findViewById(R.id.slider_context_window);
        tvThinkingModeVal = findViewById(R.id.tv_thinking_mode_val);
        View layoutThinkingMode = findViewById(R.id.layout_thinking_mode);
        if (layoutThinkingMode != null) {
            layoutThinkingMode.setOnClickListener(v -> showThinkingModeDialog());
        }

        // Set up model selection RecyclerView
        RecyclerView recyclerModels = findViewById(R.id.recycler_settings_models);
        recyclerModels.setLayoutManager(new androidx.recyclerview.widget.LinearLayoutManager(this));

        List<ModelItem> modelItems = modelManager.getAvailableModels();

        modelAdapter = new ModelAdapter(modelItems, preferenceManager.getSelectedModel(), item -> {
            selectModel(item.getKey());
        }, modelManager, item -> {
            confirmDeleteModel(item);
        });
        recyclerModels.setAdapter(modelAdapter);

        // Bind download views
        cardDownloadManager = findViewById(R.id.card_download_manager);
        tvDownloadTitle = findViewById(R.id.tv_download_title);
        tvDownloadStatus = findViewById(R.id.tv_download_status);
        pbDownloadProgress = findViewById(R.id.pb_download_progress);
        btnActionDownload = findViewById(R.id.btn_action_download);
        btnCancelDownload = findViewById(R.id.btn_cancel_download);

        btnActionDownload.setOnClickListener(v -> {
            if (!downloadCoordinator.isAnyDownloadActive()) {
                startModelDownload();
            } else {
                Toast.makeText(this, "Download already in progress", Toast.LENGTH_SHORT).show();
            }
        });

        if (btnCancelDownload != null) {
            btnCancelDownload.setOnClickListener(v -> {
                downloadCoordinator.cancelActiveDownload();
                Toast.makeText(this, "Download cancelled", Toast.LENGTH_SHORT).show();
            });
        }

        sliderMaxTokens.addOnChangeListener((slider, value, fromUser) -> {
            int val = Math.round(value);
            tvMaxTokensVal.setText(String.valueOf(val));
            preferenceManager.setMaxTokens(val);
        });

        sliderTemperature.addOnChangeListener((slider, value, fromUser) -> {
            tvTemperatureVal.setText(String.format(java.util.Locale.US, "%.2f", value));
            preferenceManager.setTemperature(value);
        });

        if (sliderContextWindow != null) {
            sliderContextWindow.addOnChangeListener((slider, value, fromUser) -> {
                int val = Math.round(value);
                if (tvContextWindowVal != null) {
                    tvContextWindowVal.setText(val + " messages");
                }
                preferenceManager.setContextWindow(val);
            });
        }

        com.google.android.material.materialswitch.MaterialSwitch switchWifiOnly = findViewById(R.id.switch_wifi_only);
        View layoutWifiOnly = findViewById(R.id.layout_wifi_only);
        if (switchWifiOnly != null) {
            switchWifiOnly.setChecked(preferenceManager.isDownloadWifiOnly());
            switchWifiOnly.setOnCheckedChangeListener((btn, isChecked) -> {
                preferenceManager.setDownloadWifiOnly(isChecked);
            });
            if (layoutWifiOnly != null) {
                layoutWifiOnly.setOnClickListener(v -> switchWifiOnly.toggle());
            }
        }

        com.google.android.material.materialswitch.MaterialSwitch switchHaptic = findViewById(R.id.switch_haptic);
        View layoutHaptic = findViewById(R.id.layout_haptic_feedback);
        if (switchHaptic != null) {
            switchHaptic.setChecked(preferenceManager.isHapticFeedbackEnabled());
            switchHaptic.setOnCheckedChangeListener((btn, isChecked) -> {
                preferenceManager.setHapticFeedbackEnabled(isChecked);
            });
            if (layoutHaptic != null) {
                layoutHaptic.setOnClickListener(v -> switchHaptic.toggle());
            }
        }

        View root = findViewById(R.id.settings_root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, 0, systemBars.right, systemBars.bottom);
            
            View toolbar = findViewById(R.id.toolbar);
            if (toolbar != null) {
                toolbar.setPadding(0, systemBars.top, 0, 0);
            }
            return WindowInsetsCompat.CONSUMED;
        });

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setDisplayShowTitleEnabled(false);
        }
        toolbar.setNavigationOnClickListener(v -> finish());

        downloadCoordinator.addListener(downloadListener);
        downloadCoordinator.syncState();

        updateUI();

        findViewById(R.id.btn_edit_persona).setOnClickListener(v -> showPersonaEditDialog());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (downloadCoordinator != null) {
            downloadCoordinator.syncState();
        }
        updateDownloadCardUI();
    }

    private void updateUI() {
        String personaKey = preferenceManager.getSelectedPersonaKey();
        String personaName = preferenceManager.getPersonaName(personaKey);
        tvPersonaSummary.setText(personaName);

        int maxTokens = preferenceManager.getMaxTokens();
        float temperature = preferenceManager.getTemperature();

        if (tvMaxTokensVal != null) tvMaxTokensVal.setText(String.valueOf(maxTokens));
        if (sliderMaxTokens != null) sliderMaxTokens.setValue((float) maxTokens);

        if (tvTemperatureVal != null) {
            tvTemperatureVal.setText(String.format(java.util.Locale.US, "%.2f", temperature));
        }
        if (sliderTemperature != null) sliderTemperature.setValue(temperature);

        int contextWindow = preferenceManager.getContextWindow();
        if (tvContextWindowVal != null) {
            tvContextWindowVal.setText(contextWindow + " messages");
        }
        if (sliderContextWindow != null) {
            sliderContextWindow.setValue((float) contextWindow);
        }

        if (tvThinkingModeVal != null) {
            tvThinkingModeVal.setText(preferenceManager.getThinkingModeLabel(preferenceManager.getThinkingMode()));
        }

        updateModelSelectionUI();
        updateDownloadCardUI();
    }

    private void selectModel(String modelKey) {
        if (aiManager != null && aiManager.isGenerating()) {
            Toast.makeText(this, "Stop generation before changing models.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (downloadCoordinator.isAnyDownloadActive()) {
            Toast.makeText(this, "Cannot change model while download is in progress.", Toast.LENGTH_SHORT).show();
            return;
        }

        preferenceManager.setSelectedModel(modelKey);
        updateModelSelectionUI();
        updateDownloadCardUI();
    }

    private void confirmDeleteModel(ModelItem item) {
        if (aiManager != null && aiManager.isGenerating()) {
            Toast.makeText(this, "Stop generation before deleting models.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (downloadCoordinator.isAnyDownloadActive()) {
            Toast.makeText(this, "Cannot delete while a download is in progress.", Toast.LENGTH_SHORT).show();
            return;
        }

        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Delete " + item.getName())
                .setMessage("Are you sure you want to delete this AI model (" + item.getSize() + ") from device storage? You can download it again anytime.")
                .setPositiveButton(R.string.delete, (dialog, which) -> {
                    // Unload from native RAM first if this model is currently loaded
                    if (aiManager != null) {
                        File modelFile = modelManager.getModelFile(item.getKey());
                        if (modelFile != null) {
                            aiManager.unloadIfMatches(modelFile.getName());
                        }
                    }
                    boolean deleted = modelManager.deleteModel(item.getKey());
                    if (deleted) {
                        Toast.makeText(this, item.getName() + " deleted from storage.", Toast.LENGTH_SHORT).show();
                        if (modelAdapter != null) {
                            modelAdapter.notifyDataSetChanged();
                        }
                        updateDownloadCardUI();
                    } else {
                        Toast.makeText(this, "Failed to delete model file.", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void updateModelSelectionUI() {
        if (modelAdapter != null) {
            modelAdapter.updateSelection(preferenceManager.getSelectedModel());
        }
    }

    private void updateDownloadCardUI() {
        if (downloadCoordinator.isAnyDownloadActive()) {
            onDownloadStateChanged(downloadCoordinator.getState());
            return;
        }

        if (btnCancelDownload != null) {
            btnCancelDownload.setVisibility(View.GONE);
        }

        String currentModel = preferenceManager.getSelectedModel();
        boolean downloaded = modelManager.isModelDownloadedFast(currentModel);

        if (downloaded) {
            if (!modelManager.isMmprojDownloadedFast(currentModel)) {
                if (modelManager.isMmprojFilePresentWithCorrectSize(currentModel) && !modelManager.isMmprojVerified(currentModel)) {
                    downloadCoordinator.verifyExistingAsset(currentModel, ModelDownloadCoordinator.ASSET_MMPROJ);
                    return;
                }
                cardDownloadManager.setVisibility(View.VISIBLE);
                pbDownloadProgress.setVisibility(View.GONE);
                btnActionDownload.setEnabled(true);
                btnActionDownload.setText("Enable Vision");
                tvDownloadTitle.setText("Vision Projector Available");
                tvDownloadStatus.setText("Download the companion vision projector (" + modelManager.getMmprojSize(currentModel) + ") to enable offline image analysis & OCR.");
            } else {
                cardDownloadManager.setVisibility(View.GONE);
            }
        } else if (modelManager.isModelFilePresentWithCorrectSize(currentModel) && !modelManager.isModelVerified(currentModel)) {
            downloadCoordinator.verifyExistingAsset(currentModel, ModelDownloadCoordinator.ASSET_MODEL);
        } else {
            cardDownloadManager.setVisibility(View.VISIBLE);
            pbDownloadProgress.setVisibility(View.GONE);
            btnActionDownload.setEnabled(true);
            btnActionDownload.setText("Download");

            String sizeStr = modelManager.getModelSize(currentModel);
            File modelFile = modelManager.getModelFile(currentModel);
            if (modelFile != null && modelFile.exists() && !modelManager.isModelFilePresentWithCorrectSize(currentModel)) {
                tvDownloadTitle.setText("Incomplete Model Detected");
                tvDownloadStatus.setText("The existing file is incomplete or corrupted. Tap below to delete and download a clean copy (" + sizeStr + ").");
                btnActionDownload.setText("Clean & Download");
            } else {
                tvDownloadTitle.setText("Model Download Required");
                tvDownloadStatus.setText("Download the core AI engine (" + sizeStr + ") to use this model offline.");
            }
        }
    }

    private void onDownloadStateChanged(ModelDownloadCoordinator.DownloadState state) {
        if (isFinishing() || isDestroyed()) return;
        ModelDownloadCoordinator.Status previous = lastHandledDownloadStatus;
        lastHandledDownloadStatus = state.status;

        switch (state.status) {
            case DOWNLOADING:
            case PAUSED:
                cardDownloadManager.setVisibility(View.VISIBLE);
                pbDownloadProgress.setVisibility(View.VISIBLE);
                pbDownloadProgress.setIndeterminate(state.indeterminate);
                if (!state.indeterminate) {
                    pbDownloadProgress.setMax(100);
                    pbDownloadProgress.setProgress(state.progressPercent);
                }
                btnActionDownload.setEnabled(false);
                if (state.isMmproj()) {
                    tvDownloadTitle.setText(state.status == ModelDownloadCoordinator.Status.PAUSED
                            ? "Vision Download Paused"
                            : "Downloading Vision Projector");
                    btnActionDownload.setText(state.status == ModelDownloadCoordinator.Status.PAUSED ? "Paused" : "Downloading Vision...");
                } else {
                    tvDownloadTitle.setText(state.status == ModelDownloadCoordinator.Status.PAUSED
                            ? "Model Download Paused"
                            : "Downloading " + modelManager.getModelDisplayName(state.modelKey));
                    btnActionDownload.setText(state.status == ModelDownloadCoordinator.Status.PAUSED ? "Paused" : "Downloading...");
                }
                if (btnCancelDownload != null) {
                    btnCancelDownload.setVisibility(View.VISIBLE);
                }
                tvDownloadStatus.setText(state.message);
                break;

            case VERIFYING:
                cardDownloadManager.setVisibility(View.VISIBLE);
                pbDownloadProgress.setVisibility(View.VISIBLE);
                pbDownloadProgress.setIndeterminate(true);
                btnActionDownload.setEnabled(false);
                btnActionDownload.setText("Verifying...");
                if (btnCancelDownload != null) {
                    btnCancelDownload.setVisibility(View.GONE);
                }
                tvDownloadTitle.setText("Verifying Integrity");
                tvDownloadStatus.setText(state.message);
                break;

            case SUCCEEDED:
                if (modelAdapter != null) {
                    modelAdapter.notifyDataSetChanged();
                }
                if (previous != ModelDownloadCoordinator.Status.SUCCEEDED && state.message != null && !state.message.isEmpty()) {
                    Toast.makeText(this, state.message, Toast.LENGTH_SHORT).show();
                }
                updateDownloadCardUI();
                break;

            case FAILED:
                if (previous != ModelDownloadCoordinator.Status.FAILED && state.message != null && !state.message.isEmpty()) {
                    Toast.makeText(this, state.message, Toast.LENGTH_LONG).show();
                }
                updateDownloadCardUI();
                if (state.message != null && !state.message.isEmpty()) {
                    tvDownloadStatus.setText(state.message);
                }
                break;

            case CANCELLED:
            case IDLE:
            default:
                updateDownloadCardUI();
                break;
        }
    }

    private void startModelDownload() {
        String currentModel = preferenceManager.getSelectedModel();
        if (!downloadCoordinator.startModelDownload(currentModel)) {
            ModelDownloadCoordinator.DownloadState state = downloadCoordinator.getState();
            if (state.status == ModelDownloadCoordinator.Status.FAILED) {
                tvDownloadStatus.setText(state.message);
            }
        }
    }

    private void showThinkingModeDialog() {
        final String[] keys = {
            PreferenceManager.THINKING_OFF,
            PreferenceManager.THINKING_AUTO,
            PreferenceManager.THINKING_ON
        };
        final String[] labels = {
            "Off (Fastest) — Skip reasoning tokens",
            "Auto (Smart) — Think only on hard prompts",
            "Always On — Deep reasoning every reply"
        };
        String current = preferenceManager.getThinkingMode();
        int checked = 0;
        for (int i = 0; i < keys.length; i++) {
            if (keys[i].equals(current)) {
                checked = i;
                break;
            }
        }
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Thinking Mode")
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    preferenceManager.setThinkingMode(keys[which]);
                    if (tvThinkingModeVal != null) {
                        tvThinkingModeVal.setText(preferenceManager.getThinkingModeLabel(keys[which]));
                    }
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showPersonaEditDialog() {
        BottomSheetDialog dialog = new BottomSheetDialog(this, R.style.CustomBottomSheetDialogTheme);
        View view = getLayoutInflater().inflate(R.layout.bottom_sheet_persona_selection, null);
        dialog.setContentView(view);

        View cardGeneral = view.findViewById(R.id.card_persona_general);
        View cardCode = view.findViewById(R.id.card_persona_code);
        View cardWriter = view.findViewById(R.id.card_persona_writer);
        View cardTutor = view.findViewById(R.id.card_persona_tutor);
        View cardSummarizer = view.findViewById(R.id.card_persona_summarizer);
        View cardCustom = view.findViewById(R.id.card_persona_custom);

        ImageView checkGeneral = view.findViewById(R.id.iv_check_general);
        ImageView checkCode = view.findViewById(R.id.iv_check_code);
        ImageView checkWriter = view.findViewById(R.id.iv_check_writer);
        ImageView checkTutor = view.findViewById(R.id.iv_check_tutor);
        ImageView checkSummarizer = view.findViewById(R.id.iv_check_summarizer);
        ImageView checkCustom = view.findViewById(R.id.iv_check_custom);

        View layoutCustom = view.findViewById(R.id.layout_custom_prompt_editor);
        EditText etCustom = view.findViewById(R.id.et_custom_persona_prompt);

        final String[] activeKey = {preferenceManager.getSelectedPersonaKey()};

        if (etCustom != null) {
            etCustom.setText(preferenceManager.getCustomPersona());
        }

        Runnable updateDialogSelection = () -> {
            String key = activeKey[0];
            if (checkGeneral != null) checkGeneral.setVisibility(PreferenceManager.PERSONA_GENERAL.equals(key) ? View.VISIBLE : View.GONE);
            if (checkCode != null) checkCode.setVisibility(PreferenceManager.PERSONA_CODE.equals(key) ? View.VISIBLE : View.GONE);
            if (checkWriter != null) checkWriter.setVisibility(PreferenceManager.PERSONA_WRITER.equals(key) ? View.VISIBLE : View.GONE);
            if (checkTutor != null) checkTutor.setVisibility(PreferenceManager.PERSONA_TUTOR.equals(key) ? View.VISIBLE : View.GONE);
            if (checkSummarizer != null) checkSummarizer.setVisibility(PreferenceManager.PERSONA_SUMMARIZER.equals(key) ? View.VISIBLE : View.GONE);
            if (checkCustom != null) checkCustom.setVisibility(PreferenceManager.PERSONA_CUSTOM.equals(key) ? View.VISIBLE : View.GONE);

            if (layoutCustom != null) {
                layoutCustom.setVisibility(PreferenceManager.PERSONA_CUSTOM.equals(key) ? View.VISIBLE : View.GONE);
            }
        };

        updateDialogSelection.run();

        if (cardGeneral != null) cardGeneral.setOnClickListener(v -> { activeKey[0] = PreferenceManager.PERSONA_GENERAL; updateDialogSelection.run(); });
        if (cardCode != null) cardCode.setOnClickListener(v -> { activeKey[0] = PreferenceManager.PERSONA_CODE; updateDialogSelection.run(); });
        if (cardWriter != null) cardWriter.setOnClickListener(v -> { activeKey[0] = PreferenceManager.PERSONA_WRITER; updateDialogSelection.run(); });
        if (cardTutor != null) cardTutor.setOnClickListener(v -> { activeKey[0] = PreferenceManager.PERSONA_TUTOR; updateDialogSelection.run(); });
        if (cardSummarizer != null) cardSummarizer.setOnClickListener(v -> { activeKey[0] = PreferenceManager.PERSONA_SUMMARIZER; updateDialogSelection.run(); });
        if (cardCustom != null) cardCustom.setOnClickListener(v -> { activeKey[0] = PreferenceManager.PERSONA_CUSTOM; updateDialogSelection.run(); });

        View btnCancel = view.findViewById(R.id.btn_cancel_persona);
        if (btnCancel != null) btnCancel.setOnClickListener(v -> dialog.dismiss());

        View btnSave = view.findViewById(R.id.btn_save_persona);
        if (btnSave != null) {
            btnSave.setOnClickListener(v -> {
                String key = activeKey[0];
                if (PreferenceManager.PERSONA_CUSTOM.equals(key)) {
                    String customText = (etCustom != null && etCustom.getText() != null) ? etCustom.getText().toString().trim() : "";
                    if (customText.isEmpty()) {
                        preferenceManager.resetSystemPersona();
                        // Toast.makeText(this, "Reset to General Assistant", Toast.LENGTH_SHORT).show();
                    } else {
                        preferenceManager.setCustomPersona(customText);
                        // Toast.makeText(this, "Custom Persona saved", Toast.LENGTH_SHORT).show();
                    }
                } else {
                    preferenceManager.setSelectedPersonaKey(key);
                    // Toast.makeText(this, preferenceManager.getPersonaName(key) + " active", Toast.LENGTH_SHORT).show();
                }
                updateUI();
                dialog.dismiss();
            });
        }

        dialog.show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (downloadCoordinator != null) {
            downloadCoordinator.removeListener(downloadListener);
        }
    }
}
