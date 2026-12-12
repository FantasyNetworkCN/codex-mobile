package cn.fantasynetwork.codex;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewStub;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedDispatcher;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity implements OpenAiAuthManager.Listener {
    private final ExecutorService workExecutor = Executors.newSingleThreadExecutor(run -> {
        Thread thread = new Thread(run, "codex-work");
        thread.setDaemon(true);
        return thread;
    });
    private final List<CompatibleApiClient.Message> conversation = new ArrayList<>();

    private OpenAiAuthManager authManager;
    private ViewStub usageSheetStub;
    private ViewStub modelPickerStub;
    private View drawerScrim;
    private LinearLayout drawer;
    private View usageScrim;
    private LinearLayout usageSheet;
    private EditText promptInput;
    private ImageButton sendButton;
    private View emptyState;
    private LinearLayout messageList;
    private ScrollView conversationScroll;
    private TextView modelNameText;
    private TextView modelEffortText;
    private ImageView modelFastIndicator;
    private TextView usageAccountTitle;
    private TextView usageAccountDetail;
    private LinearLayout usageLoginPanel;
    private TextView usageLoginButton;
    private TextView usageLoginStatus;
    private ProgressBar usageLoading;
    private LinearLayout usageContent;
    private TextView usagePrimaryPercent;
    private ProgressBar usagePrimaryProgress;
    private TextView usagePrimaryReset;
    private LinearLayout usageSecondaryGroup;
    private TextView usageSecondaryPercent;
    private ProgressBar usageSecondaryProgress;
    private TextView usageSecondaryReset;
    private TextView usageResetCount;
    private TextView usageRefreshButton;
    private TextView usageResetButton;
    private TextView usageError;
    private View modelPickerOverlay;
    private LinearLayout modelPickerCard;
    private LinearLayout modelPickerEffortPanel;
    private LinearLayout modelPickerListPanel;
    private LinearLayout modelListContainer;
    private TextView modelEffortTitle;
    private TextView modelPickerModelName;
    private TextView modelResetButton;
    private ImageButton modelFastButton;
    private TextView modelListBack;
    private EffortSliderView modelEffortSlider;
    private ProgressBar modelPickerLoading;

    private boolean drawerOpen;
    private boolean usageSheetOpen;
    private boolean modelPickerOpen;
    private boolean usageLoadingInFlight;
    private boolean sendingMessage;
    private boolean modelLoadingInFlight;
    private boolean scrollScheduled;
    private int chatGeneration;
    private String lastRenderedEmail = "";
    private ProviderConfig modelPickerConfig;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        authManager = OpenAiAuthManager.get(this);
        authManager.addListener(this);
        bindViews();
        bindActions();
        bindComposer();
        renderAccount(authManager.currentSession());
        renderLoginProgress();
        updateModelName();
        handleDeepLink(getIntent());

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    this::handleBack
            );
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleDeepLink(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateModelName();
        AuthSession session = authManager.currentSession();
        renderAccount(session);
        renderLoginProgress();
        if (usageSheetOpen && session != null && !usageLoadingInFlight
                && !session.email.equals(lastRenderedEmail)) {
            fetchUsage();
        }
    }

    @Override
    protected void onDestroy() {
        authManager.removeListener(this);
        chatGeneration++;
        workExecutor.shutdownNow();
        super.onDestroy();
    }

    private void bindViews() {
        drawerScrim = findViewById(R.id.drawer_scrim);
        drawer = findViewById(R.id.drawer);
        usageSheetStub = findViewById(R.id.usage_sheet_stub);
        modelPickerStub = findViewById(R.id.model_picker_stub);
        promptInput = findViewById(R.id.prompt_input);
        sendButton = findViewById(R.id.send_button);
        emptyState = findViewById(R.id.empty_state);
        messageList = findViewById(R.id.message_list);
        conversationScroll = findViewById(R.id.conversation_scroll);
        modelNameText = findViewById(R.id.model_name_text);
        modelEffortText = findViewById(R.id.model_effort_text);
        modelFastIndicator = findViewById(R.id.model_fast_indicator);
    }

    private void bindActions() {
        findViewById(R.id.menu_button).setOnClickListener(view -> {
            if (drawerOpen) {
                closeDrawer();
            } else {
                openDrawer();
            }
        });
        findViewById(R.id.close_drawer_button).setOnClickListener(view -> closeDrawer());
        drawerScrim.setOnClickListener(view -> closeDrawer());
        findViewById(R.id.new_chat_button).setOnClickListener(view -> startNewChat());
        findViewById(R.id.search_button).setOnClickListener(view -> focusComposer());
        findViewById(R.id.plus_button).setOnClickListener(view -> focusComposer());
        findViewById(R.id.notifications_button).setOnClickListener(view -> openUsageSheet());
        findViewById(R.id.settings_button).setOnClickListener(view -> {
            closeDrawer();
            startActivity(new Intent(this, SettingsActivity.class));
        });
        modelNameText.setOnClickListener(view -> openModelPicker());
        findViewById(R.id.model_chevron).setOnClickListener(view -> openModelPicker());

    }

    private void bindComposer() {
        promptInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence text, int start, int before, int count) {
                updateSendButton();
            }

            @Override
            public void afterTextChanged(Editable text) {
            }
        });

        sendButton.setOnClickListener(view -> submitMessage());
        promptInput.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submitMessage();
                return true;
            }
            return false;
        });
        updateSendButton();
    }

    private void updateSendButton() {
        boolean canSend = !sendingMessage
                && !promptInput.getText().toString().trim().isEmpty();
        sendButton.setEnabled(canSend);
        sendButton.setImageResource(
                canSend ? R.drawable.ic_arrow_up_dark : R.drawable.ic_arrow_up_light
        );
    }

    private void updateModelName() {
        ProviderConfig config = ProviderConfig.load(this);
        modelNameText.setText(config.model);
        modelEffortText.setText(displayEffort(config));
        modelFastIndicator.setVisibility(
                config.effectiveFastEnabled() ? View.VISIBLE : View.GONE
        );
        modelFastIndicator.setColorFilter(getColor(R.color.codex_accent));
    }

    private void openModelPicker() {
        if (modelLoadingInFlight) {
            return;
        }
        ProviderConfig config = ProviderConfig.load(this);
        if (!config.isConfigured()) {
            Toast.makeText(this, R.string.configure_api_key, Toast.LENGTH_LONG).show();
            startActivity(new Intent(this, SettingsActivity.class));
            return;
        }
        hideKeyboard();
        closeDrawer();
        closeUsageSheet();
        ensureModelPicker();
        modelPickerConfig = config;
        modelPickerOpen = true;
        showEffortPanel();
        renderModelPicker(config);
        modelPickerOverlay.setVisibility(View.VISIBLE);
        modelPickerCard.setAlpha(0f);
        modelPickerCard.setScaleX(0.98f);
        modelPickerCard.setScaleY(0.98f);
        modelPickerCard.setTranslationY(dp(10));
        modelPickerCard.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(220)
                .setInterpolator(new DecelerateInterpolator())
                .start();
        if (config.models.isEmpty()) {
            fetchModelsForPicker(config, false);
        }
    }

    private void fetchModelsForPicker(ProviderConfig config, boolean showListAfterLoad) {
        modelLoadingInFlight = true;
        if (modelPickerLoading != null) {
            modelPickerLoading.setVisibility(View.VISIBLE);
            modelResetButton.setAlpha(0.5f);
        } else {
            modelNameText.setText(R.string.loading_models);
        }
        workExecutor.execute(() -> {
            try {
                List<String> models = CompatibleApiClient.listModels(config);
                ProviderConfig updated = config.withModels(models);
                updated.save(this);
                runOnUiThread(() -> {
                    modelLoadingInFlight = false;
                    modelPickerConfig = updated;
                    updateModelName();
                    if (modelPickerLoading != null) {
                        modelPickerLoading.setVisibility(View.GONE);
                        modelResetButton.setAlpha(1f);
                    }
                    renderModelPicker(updated);
                    if (showListAfterLoad && modelPickerOpen) {
                        showModelListPanel();
                    }
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    modelLoadingInFlight = false;
                    updateModelName();
                    if (modelPickerLoading != null) {
                        modelPickerLoading.setVisibility(View.GONE);
                        modelResetButton.setAlpha(1f);
                    }
                    Toast.makeText(
                            this,
                            error.getMessage() == null ? "无法获取模型列表" : error.getMessage(),
                            Toast.LENGTH_LONG
                    ).show();
                });
            }
        });
    }

    private void submitMessage() {
        if (sendingMessage) {
            return;
        }
        String message = promptInput.getText().toString().trim();
        if (message.isEmpty()) {
            return;
        }

        emptyState.setVisibility(View.GONE);
        conversationScroll.setVisibility(View.VISIBLE);
        addUserMessage(message);
        conversation.add(new CompatibleApiClient.Message("user", message));
        promptInput.setText("");
        scrollToBottom();

        ProviderConfig config = ProviderConfig.load(this);
        if (!config.isConfigured()) {
            addStaticAssistantMessage(getString(R.string.configure_api_key), false);
            return;
        }

        int generation = ++chatGeneration;
        sendingMessage = true;
        updateSendButton();
        AssistantStreamView assistantView = addStreamingAssistant();
        List<CompatibleApiClient.Message> snapshot = new ArrayList<>(conversation);
        workExecutor.execute(() -> {
            try {
                CompatibleApiClient.stream(config, snapshot, new CompatibleApiClient.StreamListener() {
                    @Override
                    public void onReasoning(String text) {
                        runOnUiThread(() -> {
                            if (generation == chatGeneration) {
                                assistantView.appendReasoning(text);
                                scheduleScroll();
                            }
                        });
                    }

                    @Override
                    public void onContent(String text) {
                        runOnUiThread(() -> {
                            if (generation == chatGeneration) {
                                assistantView.appendContent(text);
                                scheduleScroll();
                            }
                        });
                    }
                });
                runOnUiThread(() -> finishAssistantMessage(
                        assistantView,
                        "",
                        generation,
                        true
                ));
            } catch (Exception error) {
                runOnUiThread(() -> finishAssistantMessage(
                        assistantView,
                        error.getMessage() == null ? "请求失败" : error.getMessage(),
                        generation,
                        false
                ));
            }
        });
    }

    private void finishAssistantMessage(
            AssistantStreamView view,
            String text,
            int generation,
            boolean success
    ) {
        if (generation != chatGeneration) {
            return;
        }
        view.finish(text, success);
        String finalContent = view.content();
        if (success && !finalContent.isEmpty()) {
            conversation.add(new CompatibleApiClient.Message("assistant", finalContent));
        }
        sendingMessage = false;
        updateSendButton();
        scheduleScroll();
    }

    private void addUserMessage(String message) {
        TextView bubble = new TextView(this);
        bubble.setText(message);
        bubble.setTextColor(getColor(R.color.codex_text_primary));
        bubble.setTextSize(15);
        bubble.setLineSpacing(dp(3), 1f);
        bubble.setBackgroundResource(R.drawable.bg_message_user);

        int horizontalPadding = dp(14);
        bubble.setPadding(horizontalPadding, dp(10), horizontalPadding, dp(10));
        bubble.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.84f));

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        params.gravity = Gravity.END;
        params.setMargins(0, dp(8), 0, dp(8));
        messageList.addView(bubble, params);
    }

    private TextView addStaticAssistantMessage(String message, boolean pending) {
        TextView text = new TextView(this);
        text.setText(message);
        text.setTextColor(getColor(
                pending ? R.color.codex_text_secondary : R.color.codex_text_primary
        ));
        text.setTextSize(15);
        text.setLineSpacing(dp(4), 1f);
        text.setPadding(dp(4), dp(10), dp(4), dp(10));

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        params.setMargins(0, dp(7), 0, dp(7));
        messageList.addView(text, params);
        return text;
    }

    private AssistantStreamView addStreamingAssistant() {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(4), dp(7), dp(4), dp(7));

        LinearLayout reasoningHeader = new LinearLayout(this);
        reasoningHeader.setOrientation(LinearLayout.HORIZONTAL);
        reasoningHeader.setGravity(Gravity.CENTER_VERTICAL);
        reasoningHeader.setPadding(0, dp(4), 0, dp(4));
        reasoningHeader.setVisibility(View.GONE);

        TextView reasoningLabel = new TextView(this);
        reasoningLabel.setText(R.string.reasoning_process);
        reasoningLabel.setTextColor(getColor(R.color.codex_text_secondary));
        reasoningLabel.setTextSize(12);
        reasoningHeader.addView(reasoningLabel, new LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
        ));

        ImageView reasoningChevron = new ImageView(this);
        reasoningChevron.setImageResource(R.drawable.ic_chevron_up);
        LinearLayout.LayoutParams chevronParams = new LinearLayout.LayoutParams(dp(14), dp(14));
        reasoningHeader.addView(reasoningChevron, chevronParams);

        TextView reasoningText = new TextView(this);
        reasoningText.setTextColor(getColor(R.color.codex_text_secondary));
        reasoningText.setTextSize(13);
        reasoningText.setLineSpacing(dp(3), 1f);
        reasoningText.setBackgroundResource(R.drawable.bg_reasoning);
        reasoningText.setPadding(dp(12), dp(10), dp(12), dp(10));
        reasoningText.setVisibility(View.GONE);

        TextView contentText = new TextView(this);
        contentText.setText(R.string.thinking);
        contentText.setTextColor(getColor(R.color.codex_text_secondary));
        contentText.setTextSize(15);
        contentText.setLineSpacing(dp(4), 1f);
        contentText.setPadding(0, dp(7), 0, dp(7));

        container.addView(reasoningHeader);
        LinearLayout.LayoutParams reasoningParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        reasoningParams.setMargins(0, 0, 0, dp(6));
        container.addView(reasoningText, reasoningParams);
        container.addView(contentText);
        messageList.addView(container, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        return new AssistantStreamView(
                reasoningHeader,
                reasoningLabel,
                reasoningChevron,
                reasoningText,
                contentText
        );
    }

    private void scheduleScroll() {
        if (scrollScheduled) {
            return;
        }
        scrollScheduled = true;
        conversationScroll.post(() -> {
            scrollScheduled = false;
            conversationScroll.fullScroll(View.FOCUS_DOWN);
        });
    }

    private void startNewChat() {
        chatGeneration++;
        sendingMessage = false;
        conversation.clear();
        messageList.removeAllViews();
        conversationScroll.setVisibility(View.GONE);
        emptyState.setVisibility(View.VISIBLE);
        promptInput.setText("");
        updateSendButton();
        closeDrawer();
        focusComposer();
    }

    private void scrollToBottom() {
        conversationScroll.post(() -> conversationScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void focusComposer() {
        promptInput.requestFocus();
        promptInput.postDelayed(() -> {
            InputMethodManager keyboard = getSystemService(InputMethodManager.class);
            if (keyboard != null) {
                keyboard.showSoftInput(promptInput, InputMethodManager.SHOW_IMPLICIT);
            }
        }, 180);
    }

    private void hideKeyboard() {
        View focused = getCurrentFocus();
        if (focused == null) {
            return;
        }
        InputMethodManager keyboard = getSystemService(InputMethodManager.class);
        if (keyboard != null) {
            keyboard.hideSoftInputFromWindow(focused.getWindowToken(), 0);
        }
    }

    private void openUsageSheet() {
        if (usageSheetOpen) {
            return;
        }
        closeModelPicker();
        ensureUsageSheet();
        closeDrawer();
        hideKeyboard();
        usageSheetOpen = true;
        usageScrim.setAlpha(0f);
        usageScrim.setVisibility(View.VISIBLE);
        usageSheet.setVisibility(View.VISIBLE);
        usageSheet.post(() -> {
            usageSheet.setTranslationY(usageSheet.getHeight());
            usageSheet.animate().translationY(0f).setDuration(220).start();
            usageScrim.animate().alpha(1f).setDuration(220).start();
        });
        renderAccount(authManager.currentSession());
        renderLoginProgress();
        if (authManager.currentSession() != null) {
            fetchUsage();
        } else {
            showUsageLoggedOutState();
        }
    }

    private void closeUsageSheet() {
        if (!usageSheetOpen) {
            return;
        }
        usageSheetOpen = false;
        usageSheet.animate()
                .translationY(usageSheet.getHeight())
                .setDuration(180)
                .withEndAction(() -> usageSheet.setVisibility(View.GONE))
                .start();
        usageScrim.animate()
                .alpha(0f)
                .setDuration(180)
                .withEndAction(() -> usageScrim.setVisibility(View.GONE))
                .start();
    }

    private void fetchUsage() {
        if (usageLoadingInFlight || authManager.currentSession() == null) {
            return;
        }
        usageLoadingInFlight = true;
        usageError.setVisibility(View.GONE);
        usageLoading.setVisibility(View.VISIBLE);
        usageRefreshButton.setEnabled(false);
        usageRefreshButton.setAlpha(0.6f);
        workExecutor.execute(() -> {
            try {
                UsageClient.UsageSnapshot snapshot = UsageClient.fetch(this);
                runOnUiThread(() -> {
                    usageLoadingInFlight = false;
                    usageLoading.setVisibility(View.GONE);
                    usageRefreshButton.setEnabled(true);
                    usageRefreshButton.setAlpha(1f);
                    renderUsage(snapshot);
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    usageLoadingInFlight = false;
                    usageLoading.setVisibility(View.GONE);
                    usageRefreshButton.setEnabled(true);
                    usageRefreshButton.setAlpha(1f);
                    usageContent.setVisibility(View.GONE);
                    usageError.setText(getString(
                            R.string.usage_load_failed,
                            error.getMessage() == null ? "未知错误" : error.getMessage()
                    ));
                    usageError.setVisibility(View.VISIBLE);
                    if (authManager.currentSession() == null) {
                        renderAccount(null);
                        showUsageLoggedOutState();
                    }
                });
            }
        });
    }

    private void renderUsage(UsageClient.UsageSnapshot snapshot) {
        AuthSession session = authManager.currentSession();
        renderAccount(session);
        usageLoginPanel.setVisibility(View.GONE);
        usageContent.setVisibility(View.VISIBLE);
        usageError.setVisibility(View.GONE);

        if (snapshot.primary == null) {
            usagePrimaryPercent.setText(R.string.limit_available);
            usagePrimaryProgress.setProgress(0);
            usagePrimaryReset.setText(R.string.reset_at_unknown);
        } else {
            int percent = clampPercent(snapshot.primary.usedPercent);
            usagePrimaryPercent.setText(
                    snapshot.rateLimitReached
                            ? getString(R.string.limit_reached)
                            : getString(R.string.used_percent, percent)
            );
            usagePrimaryProgress.setProgress(percent);
            usagePrimaryReset.setText(formatResetTime(snapshot.primary.resetsAt));
        }

        if (snapshot.secondary == null) {
            usageSecondaryGroup.setVisibility(View.GONE);
        } else {
            usageSecondaryGroup.setVisibility(View.VISIBLE);
            int percent = clampPercent(snapshot.secondary.usedPercent);
            usageSecondaryPercent.setText(getString(R.string.used_percent, percent));
            usageSecondaryProgress.setProgress(percent);
            usageSecondaryReset.setText(formatResetTime(snapshot.secondary.resetsAt));
        }

        usageResetCount.setText(snapshot.availableResets > 0
                ? getString(R.string.reset_available_count, snapshot.availableResets)
                : getString(R.string.reset_none_available));
        boolean canReset = snapshot.availableResets > 0;
        usageResetButton.setEnabled(canReset);
        usageResetButton.setAlpha(canReset ? 1f : 0.45f);
        lastRenderedEmail = session == null ? "" : session.email;
    }

    private void confirmResetUsage() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.confirm_reset_title)
                .setMessage(R.string.confirm_reset_message)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.confirm_reset, (dialog, which) -> resetUsage())
                .show();
    }

    private void resetUsage() {
        usageLoadingInFlight = true;
        usageLoading.setVisibility(View.VISIBLE);
        usageResetButton.setEnabled(false);
        usageRefreshButton.setEnabled(false);
        workExecutor.execute(() -> {
            try {
                UsageClient.ResetResult result = UsageClient.reset(this);
                runOnUiThread(() -> {
                    usageLoadingInFlight = false;
                    usageLoading.setVisibility(View.GONE);
                    usageRefreshButton.setEnabled(true);
                    Toast.makeText(
                            this,
                            resetMessage(result.code),
                            Toast.LENGTH_LONG
                    ).show();
                    fetchUsage();
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    usageLoadingInFlight = false;
                    usageLoading.setVisibility(View.GONE);
                    usageRefreshButton.setEnabled(true);
                    usageResetButton.setEnabled(true);
                    usageResetButton.setAlpha(1f);
                    Toast.makeText(
                            this,
                            getString(
                                    R.string.reset_failed,
                                    error.getMessage() == null ? "" : error.getMessage()
                            ),
                            Toast.LENGTH_LONG
                    ).show();
                });
            }
        });
    }

    private int resetMessage(String code) {
        if ("reset".equals(code)) {
            return R.string.reset_succeeded;
        }
        if ("nothing_to_reset".equals(code)) {
            return R.string.reset_nothing;
        }
        if ("no_credit".equals(code)) {
            return R.string.reset_no_credit;
        }
        if ("already_redeemed".equals(code)) {
            return R.string.reset_already_redeemed;
        }
        return R.string.reset_failed;
    }

    private void confirmLogout() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.confirm_logout_title)
                .setMessage(R.string.confirm_logout_message)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.logout, (dialog, which) -> {
                    authManager.logout();
                    closeUsageSheet();
                })
                .show();
    }

    private void renderAccount(AuthSession session) {
        if (usageAccountTitle == null) {
            return;
        }
        if (session == null) {
            usageAccountTitle.setText(R.string.not_signed_in);
            usageAccountDetail.setText(R.string.openai_account);
            usageLoginPanel.setVisibility(View.VISIBLE);
            usageContent.setVisibility(View.GONE);
            usageResetButton.setEnabled(false);
            return;
        }

        if (session.email.isEmpty()) {
            usageAccountTitle.setText(R.string.openai_account);
        } else {
            usageAccountTitle.setText(session.email);
        }
        usageAccountDetail.setText(session.planType.isEmpty()
                ? getString(R.string.openai_account)
                : getString(R.string.account_plan, displayPlan(session.planType)));
        usageLoginPanel.setVisibility(View.GONE);
    }

    private void renderLoginProgress() {
        if (usageLoginButton == null) {
            return;
        }
        boolean waiting = authManager.isLoginInProgress();
        usageLoginButton.setEnabled(true);
        usageLoginButton.setText(waiting ? R.string.cancel_login : R.string.sign_in_with_chatgpt);
        usageLoginButton.setAlpha(1f);
        usageLoginStatus.setVisibility(waiting ? View.VISIBLE : View.GONE);
        usageLoginStatus.setText(waiting
                ? getString(R.string.waiting_for_browser)
                : "");
    }

    private void showUsageLoggedOutState() {
        if (usageContent == null) {
            return;
        }
        usageContent.setVisibility(View.GONE);
        usageLoginPanel.setVisibility(View.VISIBLE);
        usageLoading.setVisibility(View.GONE);
        usageError.setVisibility(View.GONE);
        renderLoginProgress();
    }

    private void handleDeepLink(Intent intent) {
        Uri data = intent == null ? null : intent.getData();
        if (data != null
                && "codex".equals(data.getScheme())
                && "auth".equals(data.getHost())
                && "/complete".equals(data.getPath())) {
            openUsageSheet();
            if (authManager.currentSession() != null) {
                fetchUsage();
            }
        }
    }

    private void ensureUsageSheet() {
        if (usageSheet != null) {
            return;
        }
        View overlay = usageSheetStub.inflate();
        usageScrim = overlay.findViewById(R.id.usage_scrim);
        usageSheet = overlay.findViewById(R.id.usage_sheet);
        usageAccountTitle = overlay.findViewById(R.id.usage_account_title);
        usageAccountDetail = overlay.findViewById(R.id.usage_account_detail);
        usageLoginPanel = overlay.findViewById(R.id.usage_login_panel);
        usageLoginButton = overlay.findViewById(R.id.usage_login_button);
        usageLoginStatus = overlay.findViewById(R.id.usage_login_status);
        usageLoading = overlay.findViewById(R.id.usage_loading);
        usageContent = overlay.findViewById(R.id.usage_content);
        usagePrimaryPercent = overlay.findViewById(R.id.usage_primary_percent);
        usagePrimaryProgress = overlay.findViewById(R.id.usage_primary_progress);
        usagePrimaryReset = overlay.findViewById(R.id.usage_primary_reset);
        usageSecondaryGroup = overlay.findViewById(R.id.usage_secondary_group);
        usageSecondaryPercent = overlay.findViewById(R.id.usage_secondary_percent);
        usageSecondaryProgress = overlay.findViewById(R.id.usage_secondary_progress);
        usageSecondaryReset = overlay.findViewById(R.id.usage_secondary_reset);
        usageResetCount = overlay.findViewById(R.id.usage_reset_count);
        usageRefreshButton = overlay.findViewById(R.id.usage_refresh_button);
        usageResetButton = overlay.findViewById(R.id.usage_reset_button);
        usageError = overlay.findViewById(R.id.usage_error);

        usageScrim.setOnClickListener(view -> closeUsageSheet());
        overlay.findViewById(R.id.usage_close_button)
                .setOnClickListener(view -> closeUsageSheet());
        usageLoginButton.setOnClickListener(view -> {
            if (authManager.isLoginInProgress()) {
                authManager.cancelLogin();
            } else {
                authManager.startLogin();
            }
        });
        usageRefreshButton.setOnClickListener(view -> fetchUsage());
        usageResetButton.setOnClickListener(view -> confirmResetUsage());
        overlay.findViewById(R.id.usage_logout_button)
                .setOnClickListener(view -> confirmLogout());
    }

    private void ensureModelPicker() {
        if (modelPickerOverlay != null) {
            return;
        }
        View overlay = modelPickerStub.inflate();
        modelPickerOverlay = overlay;
        modelPickerCard = overlay.findViewById(R.id.model_picker_card);
        modelPickerEffortPanel = overlay.findViewById(R.id.model_picker_effort_panel);
        modelPickerListPanel = overlay.findViewById(R.id.model_picker_list_panel);
        modelListContainer = overlay.findViewById(R.id.model_list_container);
        modelEffortTitle = overlay.findViewById(R.id.model_effort_title);
        modelPickerModelName = overlay.findViewById(R.id.model_picker_model_name);
        modelResetButton = overlay.findViewById(R.id.model_reset_button);
        modelFastButton = overlay.findViewById(R.id.model_fast_button);
        modelListBack = overlay.findViewById(R.id.model_list_back);
        modelEffortSlider = overlay.findViewById(R.id.model_effort_slider);
        modelPickerLoading = overlay.findViewById(R.id.model_picker_loading);

        modelPickerOverlay.setOnClickListener(view -> closeModelPicker());
        modelPickerCard.setOnClickListener(view -> {
            // Consume taps inside the popover.
        });
        modelPickerModelName.setOnClickListener(view -> showModelListPanel());
        modelResetButton.setOnClickListener(view -> resetModelToDefault());
        modelListBack.setOnClickListener(view -> showEffortPanel());
        modelEffortSlider.setListener(level -> {
            if (modelPickerConfig == null) {
                return;
            }
            String[] efforts = effortsFor(modelPickerConfig);
            modelPickerConfig = modelPickerConfig.withReasoningEffort(efforts[level]);
            modelPickerConfig.save(this);
            updateModelName();
            renderModelPicker(modelPickerConfig);
        });
        modelFastButton.setOnClickListener(view -> {
            if (modelPickerConfig == null) {
                return;
            }
            modelPickerConfig = modelPickerConfig.withFastEnabled(
                    !modelPickerConfig.effectiveFastEnabled()
            );
            modelPickerConfig.save(this);
            updateModelName();
            renderModelPicker(modelPickerConfig);
            modelFastButton.setScaleX(0.88f);
            modelFastButton.setScaleY(0.88f);
            modelFastButton.animate()
                    .scaleX(1.08f)
                    .scaleY(1.08f)
                    .setDuration(100)
                    .withEndAction(() -> modelFastButton.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(120)
                            .start())
                    .start();
        });
    }

    private void renderModelPicker(ProviderConfig config) {
        if (modelEffortTitle == null) {
            return;
        }
        modelPickerConfig = config;
        modelEffortTitle.setText(displayEffortTitle(config));
        modelPickerModelName.setText(config.model);
        boolean gpt = config.isGptModel();
        modelFastButton.setVisibility(gpt ? View.VISIBLE : View.GONE);
        modelEffortSlider.setLevelCount(gpt ? 6 : 3);
        modelEffortSlider.setLevel(effortLevel(config.reasoningEffort, gpt));
        if (gpt) {
            modelFastButton.setColorFilter(getColor(config.effectiveFastEnabled()
                    ? R.color.codex_accent
                    : R.color.codex_text_secondary));
        }
    }

    private void resetModelToDefault() {
        ProviderConfig current = modelPickerConfig == null
                ? ProviderConfig.load(this)
                : modelPickerConfig;
        ProviderConfig reset = current.withDefaultCodexModel();
        reset.save(this);
        modelPickerConfig = reset;
        updateModelName();
        renderModelPicker(reset);
        showEffortPanel();
        modelResetButton.animate()
                .rotationBy(-360f)
                .setDuration(420)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    private void showEffortPanel() {
        if (modelPickerEffortPanel == null) {
            return;
        }
        switchPanels(modelPickerEffortPanel, modelPickerListPanel);
    }

    private void showModelListPanel() {
        if (modelPickerConfig == null) {
            return;
        }
        if (modelPickerConfig.models.isEmpty()) {
            fetchModelsForPicker(modelPickerConfig, true);
            return;
        }
        switchPanels(modelPickerListPanel, modelPickerEffortPanel);
        modelListContainer.removeAllViews();
        for (String model : modelPickerConfig.models) {
            TextView row = new TextView(this);
            row.setText(model);
            row.setTextSize(13);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), 0, dp(12), 0);
            row.setMinHeight(dp(44));
            row.setTextColor(getColor(model.equals(modelPickerConfig.model)
                    ? R.color.codex_model_picker_blue
                    : R.color.codex_text_primary));
            row.setBackgroundResource(R.drawable.bg_drawer_item);
            row.setOnClickListener(view -> {
                ProviderConfig selected = modelPickerConfig.withModel(model);
                selected.save(this);
                modelPickerConfig = selected;
                updateModelName();
                renderModelPicker(selected);
                showEffortPanel();
            });
            modelListContainer.addView(row, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(44)
            ));
            row.setAlpha(0f);
            row.animate().alpha(1f).setDuration(140).start();
        }
    }

    private void closeModelPicker() {
        if (!modelPickerOpen || modelPickerCard == null) {
            return;
        }
        modelPickerOpen = false;
        modelPickerCard.animate()
                .alpha(0f)
                .scaleX(0.98f)
                .scaleY(0.98f)
                .translationY(dp(12))
                .setDuration(140)
                .withEndAction(() -> modelPickerOverlay.setVisibility(View.GONE))
                .start();
    }

    private void switchPanels(View show, View hide) {
        if (show.getVisibility() == View.VISIBLE) {
            return;
        }
        if (hide.getVisibility() != View.VISIBLE) {
            show.setVisibility(View.VISIBLE);
            return;
        }
        hide.animate()
                .alpha(0f)
                .translationY(dp(-5))
                .setDuration(90)
                .withEndAction(() -> {
                    hide.setVisibility(View.GONE);
                    hide.setAlpha(1f);
                    hide.setTranslationY(0f);
                    show.setAlpha(0f);
                    show.setTranslationY(dp(7));
                    show.setVisibility(View.VISIBLE);
                    show.animate()
                            .alpha(1f)
                            .translationY(0f)
                            .setDuration(150)
                            .setInterpolator(new DecelerateInterpolator())
                            .start();
                })
                .start();
    }

    private String displayEffort(ProviderConfig config) {
        return effortLabel(config.reasoningEffort);
    }

    private String displayEffortTitle(ProviderConfig config) {
        return effortLabel(config.reasoningEffort);
    }

    private String effortLabel(String effort) {
        if ("low".equals(effort)) {
            return getString(R.string.effort_low);
        }
        if ("medium".equals(effort)) {
            return getString(R.string.effort_medium);
        }
        if ("xhigh".equals(effort)) {
            return getString(R.string.effort_xhigh);
        }
        if ("max".equals(effort)) {
            return getString(R.string.effort_max);
        }
        if ("ultra".equals(effort)) {
            return getString(R.string.ultra_mode);
        }
        return getString(R.string.effort_high);
    }

    private static String[] effortsFor(ProviderConfig config) {
        return config.isGptModel()
                ? new String[]{"low", "medium", "high", "xhigh", "max", "ultra"}
                : new String[]{"low", "medium", "high"};
    }

    private static int effortLevel(String effort, boolean gpt) {
        if ("low".equals(effort)) {
            return 0;
        }
        if ("medium".equals(effort)) {
            return 1;
        }
        if ("high".equals(effort)) {
            return 2;
        }
        if ("xhigh".equals(effort) && gpt) {
            return 3;
        }
        if ("max".equals(effort) && gpt) {
            return 4;
        }
        if ("ultra".equals(effort) && gpt) {
            return 5;
        }
        return 2;
    }

    private void handleBack() {
        if (modelPickerOpen) {
            closeModelPicker();
        } else if (usageSheetOpen) {
            closeUsageSheet();
        } else if (drawerOpen) {
            closeDrawer();
        } else {
            finish();
        }
    }

    private void openDrawer() {
        if (drawerOpen) {
            return;
        }
        drawerOpen = true;
        drawerScrim.setAlpha(0f);
        drawerScrim.setVisibility(View.VISIBLE);
        drawer.setVisibility(View.VISIBLE);
        drawer.post(() -> {
            drawer.setTranslationX(-drawer.getWidth());
            drawer.animate().translationX(0f).setDuration(180).start();
            drawerScrim.animate().alpha(1f).setDuration(180).start();
        });
    }

    private void closeDrawer() {
        if (!drawerOpen) {
            return;
        }
        drawerOpen = false;
        drawer.animate()
                .translationX(-drawer.getWidth())
                .setDuration(160)
                .withEndAction(() -> drawer.setVisibility(View.GONE))
                .start();
        drawerScrim.animate()
                .alpha(0f)
                .setDuration(160)
                .withEndAction(() -> drawerScrim.setVisibility(View.GONE))
                .start();
    }

    @Override
    public void onLoginStarted() {
        renderLoginProgress();
        Toast.makeText(this, R.string.waiting_for_browser, Toast.LENGTH_LONG).show();
    }

    @Override
    public void onLoginSucceeded(AuthSession session) {
        renderAccount(session);
        renderLoginProgress();
        Toast.makeText(this, R.string.signed_in, Toast.LENGTH_SHORT).show();
        if (usageSheetOpen) {
            fetchUsage();
        }
    }

    @Override
    public void onLoginFailed(String message) {
        renderLoginProgress();
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    @Override
    public void onLoginCancelled() {
        renderLoginProgress();
    }

    @Override
    public void onAuthChanged(AuthSession session) {
        renderAccount(session);
        if (session == null) {
            showUsageLoggedOutState();
        }
    }

    @Override
    @SuppressLint("GestureBackNavigation")
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        handleBack();
    }

    private static int clampPercent(double percent) {
        return Math.max(0, Math.min(100, (int) Math.round(percent)));
    }

    private static String displayPlan(String rawValue) {
        if ("plus".equalsIgnoreCase(rawValue)) {
            return "Plus";
        }
        if ("pro".equalsIgnoreCase(rawValue)) {
            return "Pro";
        }
        if ("team".equalsIgnoreCase(rawValue)) {
            return "Team";
        }
        if ("business".equalsIgnoreCase(rawValue)) {
            return "Business";
        }
        if ("enterprise".equalsIgnoreCase(rawValue)) {
            return "Enterprise";
        }
        if ("free".equalsIgnoreCase(rawValue)) {
            return "Free";
        }
        return rawValue;
    }

    private String formatResetTime(long epochSeconds) {
        if (epochSeconds <= 0) {
            return getString(R.string.reset_at_unknown);
        }
        String formatted = new SimpleDateFormat(
                "M月d日 HH:mm",
                Locale.CHINA
        ).format(new Date(epochSeconds * 1000L));
        return getString(R.string.resets_at, formatted);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private final class AssistantStreamView {
        private final LinearLayout reasoningHeader;
        private final TextView reasoningLabel;
        private final ImageView reasoningChevron;
        private final TextView reasoningText;
        private final TextView contentText;
        private final StringBuilder reasoning = new StringBuilder();
        private final StringBuilder content = new StringBuilder();
        private boolean reasoningVisible = true;
        private boolean hasReasoning;
        private boolean hasContent;

        AssistantStreamView(
                LinearLayout reasoningHeader,
                TextView reasoningLabel,
                ImageView reasoningChevron,
                TextView reasoningText,
                TextView contentText
        ) {
            this.reasoningHeader = reasoningHeader;
            this.reasoningLabel = reasoningLabel;
            this.reasoningChevron = reasoningChevron;
            this.reasoningText = reasoningText;
            this.contentText = contentText;
            reasoningHeader.setOnClickListener(view -> toggleReasoning());
        }

        void appendReasoning(String delta) {
            if (!hasReasoning) {
                hasReasoning = true;
                reasoningHeader.setVisibility(View.VISIBLE);
                reasoningText.setVisibility(reasoningVisible ? View.VISIBLE : View.GONE);
            }
            reasoning.append(delta);
            reasoningText.setText(reasoning);
        }

        void appendContent(String delta) {
            if (!hasContent) {
                hasContent = true;
                contentText.setText("");
                contentText.setTextColor(getColor(R.color.codex_text_primary));
                if (hasReasoning && reasoningVisible) {
                    reasoningVisible = false;
                    reasoningText.setVisibility(View.GONE);
                    reasoningChevron.setImageResource(R.drawable.ic_chevron_down);
                }
            }
            content.append(delta);
            contentText.setText(content);
        }

        void finish(String errorText, boolean success) {
            if (!success && errorText != null && !errorText.isEmpty()) {
                contentText.setTextColor(getColor(R.color.codex_danger));
                if (content.length() > 0) {
                    content.append("\n\n").append(errorText);
                } else {
                    content.append(errorText);
                }
                contentText.setText(content);
            } else if (!hasContent) {
                if (hasReasoning) {
                    contentText.setText(R.string.reasoning_complete);
                    contentText.setTextColor(getColor(R.color.codex_text_secondary));
                } else {
                    contentText.setText(R.string.request_cancelled);
                }
            }
        }

        String content() {
            return content.toString().trim();
        }

        private void toggleReasoning() {
            if (!hasReasoning) {
                return;
            }
            reasoningVisible = !reasoningVisible;
            reasoningText.setVisibility(reasoningVisible ? View.VISIBLE : View.GONE);
            reasoningChevron.setImageResource(reasoningVisible
                    ? R.drawable.ic_chevron_up
                    : R.drawable.ic_chevron_down);
            reasoningLabel.setText(R.string.reasoning_process);
        }
    }
}
