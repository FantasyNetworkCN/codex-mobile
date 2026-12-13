package cn.fantasynetwork.codex;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class SettingsActivity extends Activity implements OpenAiAuthManager.Listener {
    private final ExecutorService loadExecutor = Executors.newSingleThreadExecutor(run -> {
        Thread thread = new Thread(run, "codex-model-list");
        thread.setDaemon(true);
        return thread;
    });

    private OpenAiAuthManager authManager;
    private TextView accountTitle;
    private TextView accountDetail;
    private TextView loginButton;
    private EditText baseUrlInput;
    private EditText apiKeyInput;
    private ProgressBar modelsLoading;
    private TextView modelsStatus;
    private TextView modelError;
    private TextView endpointDetail;
    private boolean modelsLoadingInFlight;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        authManager = OpenAiAuthManager.get(this);
        authManager.addListener(this);
        accountTitle = findViewById(R.id.settings_account_title);
        accountDetail = findViewById(R.id.settings_account_detail);
        loginButton = findViewById(R.id.settings_login_button);
        baseUrlInput = findViewById(R.id.provider_base_url);
        apiKeyInput = findViewById(R.id.provider_api_key);
        modelsLoading = findViewById(R.id.provider_models_loading);
        modelsStatus = findViewById(R.id.provider_models_status);
        modelError = findViewById(R.id.provider_model_error);
        endpointDetail = findViewById(R.id.provider_endpoint_detail);

        findViewById(R.id.settings_close_button).setOnClickListener(view -> finish());
        loginButton.setOnClickListener(view -> {
            if (authManager.isLoginInProgress()) {
                authManager.cancelLogin();
            } else if (authManager.currentSession() == null) {
                authManager.startLogin();
            }
        });
        findViewById(R.id.provider_save_button).setOnClickListener(view -> saveProvider());
        findViewById(R.id.settings_github).setOnClickListener(view -> startActivity(
                new Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://github.com/FantasyNetworkCN/codex-mobile")
                )
        ));

        ProviderConfig config = ProviderConfig.load(this);
        baseUrlInput.setText(config.baseUrl);
        apiKeyInput.setText(config.apiKey);
        updateEndpointDetail(config);
        renderAccount(authManager.currentSession());
        if (authManager.isLoginInProgress()) {
            renderLoginStarted();
        }
        if (!config.models.isEmpty()) {
            modelsStatus.setText(getString(R.string.models_fetched_home, config.models.size()));
        }
        if (!config.apiKey.isEmpty() && config.models.isEmpty()) {
            fetchModels(config);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        renderAccount(authManager.currentSession());
    }

    @Override
    protected void onDestroy() {
        authManager.removeListener(this);
        loadExecutor.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onLoginStarted() {
        renderLoginStarted();
    }

    @Override
    public void onLoginSucceeded(AuthSession session) {
        renderAccount(session);
        Toast.makeText(this, R.string.signed_in, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onLoginFailed(String message) {
        renderAccount(authManager.currentSession());
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    @Override
    public void onLoginCancelled() {
        renderAccount(authManager.currentSession());
    }

    @Override
    public void onAuthChanged(AuthSession session) {
        renderAccount(session);
    }

    private void renderLoginStarted() {
        loginButton.setText(R.string.cancel_login);
        loginButton.setEnabled(true);
        loginButton.setAlpha(1f);
    }

    private void renderAccount(AuthSession session) {
        if (session == null) {
            accountTitle.setText(R.string.not_signed_in);
            accountDetail.setText(R.string.settings_account_detail);
            if (authManager.isLoginInProgress()) {
                renderLoginStarted();
            } else {
                loginButton.setText(R.string.sign_in_with_chatgpt);
                loginButton.setEnabled(true);
                loginButton.setAlpha(1f);
            }
            return;
        }

        if (session.email.isEmpty()) {
            accountTitle.setText(R.string.openai_account);
        } else {
            accountTitle.setText(session.email);
        }
        if (session.planType.isEmpty()) {
            accountDetail.setText(R.string.settings_account_detail);
        } else {
            accountDetail.setText(getString(
                    R.string.account_plan,
                    displayPlan(session.planType)
            ));
        }
        loginButton.setText(R.string.signed_in);
        loginButton.setEnabled(false);
        loginButton.setAlpha(0.65f);
    }

    private void saveProvider() {
        String baseUrl = baseUrlInput.getText().toString();
        if (!ProviderConfig.isValidBaseUrl(baseUrl)) {
            baseUrlInput.setError(getString(R.string.invalid_base_url));
            baseUrlInput.requestFocus();
            return;
        }
        hideKeyboard();
        ProviderConfig config = currentInputConfig();
        config.save(this);
        baseUrlInput.setText(config.baseUrl);
        updateEndpointDetail(config);
        Toast.makeText(this, R.string.saved, Toast.LENGTH_SHORT).show();
        if (config.apiKey.isEmpty()) {
            modelsStatus.setText(R.string.models_fetch_home_hint);
            modelError.setText(R.string.api_key_required_for_models);
            modelError.setVisibility(View.VISIBLE);
            return;
        }
        fetchModels(config);
    }

    private void fetchModels(ProviderConfig config) {
        if (modelsLoadingInFlight) {
            return;
        }
        if (config.apiKey.isEmpty()) {
            modelError.setText(R.string.api_key_required_for_models);
            modelError.setVisibility(View.VISIBLE);
            return;
        }

        modelsLoadingInFlight = true;
        modelError.setVisibility(View.GONE);
        modelsStatus.setText(R.string.loading_models);
        modelsLoading.setVisibility(View.VISIBLE);
        loadExecutor.execute(() -> {
            try {
                List<String> models = CompatibleApiClient.listModels(config);
                ProviderConfig updated = config.withModels(models);
                updated.save(this);
                runOnUiThread(() -> {
                    modelsLoadingInFlight = false;
                    modelsLoading.setVisibility(View.GONE);
                    modelsStatus.setText(getString(
                            R.string.models_fetched_home,
                            updated.models.size()
                    ));
                    updateEndpointDetail(updated);
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    modelsLoadingInFlight = false;
                    modelsLoading.setVisibility(View.GONE);
                    modelsStatus.setText(R.string.models_fetch_home_hint);
                    modelError.setText(error.getMessage() == null
                            ? getString(R.string.invalid_base_url)
                            : error.getMessage());
                    modelError.setVisibility(View.VISIBLE);
                });
            }
        });
    }

    private ProviderConfig currentInputConfig() {
        ProviderConfig stored = ProviderConfig.load(this);
        String baseUrl = ProviderConfig.normalizeBaseUrl(
                baseUrlInput.getText().toString()
        );
        String apiKey = apiKeyInput.getText().toString().trim();
        boolean sameEndpoint = stored.baseUrl.equals(baseUrl)
                && stored.apiKey.equals(apiKey);
        return new ProviderConfig(
                baseUrl,
                apiKey,
                stored.model,
                sameEndpoint ? stored.models : java.util.Collections.emptyList(),
                stored.reasoningEffort,
                sameEndpoint && stored.fastEnabled
        );
    }

    private void updateEndpointDetail(ProviderConfig config) {
        endpointDetail.setText(getString(
                R.string.settings_provider_detail,
                config.chatCompletionsUrl()
        ));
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
}
