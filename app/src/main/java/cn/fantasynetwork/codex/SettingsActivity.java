package cn.fantasynetwork.codex;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.view.inputmethod.InputMethodManager;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
    private LinearLayout mcpServerList;
    private LinearLayout skillList;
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
        mcpServerList = findViewById(R.id.mcp_server_list);
        skillList = findViewById(R.id.settings_skill_list);

        findViewById(R.id.settings_close_button).setOnClickListener(view -> finish());
        loginButton.setOnClickListener(view -> {
            if (authManager.isLoginInProgress()) {
                authManager.cancelLogin();
            } else if (authManager.currentSession() == null) {
                authManager.startLogin();
            }
        });
        findViewById(R.id.provider_save_button).setOnClickListener(view -> saveProvider());
        findViewById(R.id.mcp_add_button).setOnClickListener(view -> showMcpTransportPicker(null));
        findViewById(R.id.settings_github).setOnClickListener(view -> startActivity(
                new Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://github.com/FantasyNetworkCN/codex-mobile")
                )
        ));
        handleMcpOAuthIntent(getIntent());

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
        renderMcpServers();
        renderSkills();
    }

    @Override
    protected void onResume() {
        super.onResume();
        renderAccount(authManager.currentSession());
        renderMcpServers();
        renderSkills();
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleMcpOAuthIntent(intent);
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

    private void renderMcpServers() {
        mcpServerList.removeAllViews();
        List<McpServerConfig> servers = McpServerConfig.load(this);
        if (servers.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(R.string.mcp_empty);
            empty.setTextColor(getColor(R.color.codex_text_tertiary));
            empty.setTextSize(13);
            empty.setPadding(0, 8, 0, 8);
            mcpServerList.addView(empty);
            return;
        }
        for (McpServerConfig server : servers) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            row.setBackgroundResource(R.drawable.bg_account_card);
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(view -> showMcpTransportPicker(server));

            TextView title = new TextView(this);
            title.setText(server.name + "  ·  "
                    + getString(server.isHttp() ? R.string.mcp_http : R.string.mcp_stdio));
            title.setTextColor(getColor(R.color.codex_text_primary));
            title.setTextSize(14);
            row.addView(title);

            TextView detail = new TextView(this);
            detail.setText(server.enabled ? R.string.mcp_enabled : R.string.mcp_disabled);
            detail.setTextColor(getColor(server.enabled
                    ? R.color.codex_text_secondary
                    : R.color.codex_text_tertiary));
            detail.setTextSize(12);
            detail.setPadding(0, dp(3), 0, 0);
            row.addView(detail);

            LinearLayout actions = new LinearLayout(this);
            actions.setGravity(Gravity.END);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            TextView test = actionText(R.string.mcp_test);
            test.setOnClickListener(view -> testMcp(server));
            actions.addView(test);
            if (server.isHttp()) {
                TextView oauth = actionText(R.string.mcp_oauth_login);
                oauth.setOnClickListener(view -> startMcpOAuth(server));
                LinearLayout.LayoutParams oauthParams = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                oauthParams.leftMargin = dp(8);
                actions.addView(oauth, oauthParams);
            }
            TextView delete = actionText(R.string.delete);
            delete.setOnClickListener(view -> confirmDeleteMcp(server));
            LinearLayout.LayoutParams deleteParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            deleteParams.leftMargin = dp(8);
            actions.addView(delete, deleteParams);
            row.addView(actions);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            rowParams.topMargin = dp(8);
            mcpServerList.addView(row, rowParams);
        }
    }

    private void renderSkills() {
        if (skillList == null) {
            return;
        }
        skillList.removeAllViews();
        ProjectStore.Project project = ProjectStore.load(this);
        if (project == null) {
            TextView empty = new TextView(this);
            empty.setText(R.string.skills_no_project);
            empty.setTextColor(getColor(R.color.codex_text_tertiary));
            empty.setTextSize(13);
            skillList.addView(empty);
            return;
        }
        List<SkillCatalog.Entry> entries = ProjectSandbox.skillEntries(this, project);
        if (entries.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(R.string.skills_empty);
            empty.setTextColor(getColor(R.color.codex_text_tertiary));
            empty.setTextSize(13);
            skillList.addView(empty);
            return;
        }
        for (SkillCatalog.Entry entry : entries) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(12), dp(9), dp(12), dp(9));
            row.setBackgroundResource(R.drawable.bg_account_card);
            TextView title = new TextView(this);
            title.setText(entry.name);
            title.setTextColor(getColor(R.color.codex_text_primary));
            title.setTextSize(14);
            row.addView(title);
            TextView detail = new TextView(this);
            detail.setText(entry.description);
            detail.setTextColor(getColor(R.color.codex_text_secondary));
            detail.setTextSize(12);
            detail.setPadding(0, dp(3), 0, 0);
            row.addView(detail);
            skillList.addView(row);
        }
    }

    private TextView actionText(int resource) {
        TextView view = new TextView(this);
        view.setText(resource);
        view.setTextColor(getColor(R.color.codex_text_secondary));
        view.setTextSize(12);
        view.setPadding(dp(8), dp(6), dp(8), dp(6));
        view.setBackgroundResource(R.drawable.bg_chip);
        view.setClickable(true);
        view.setFocusable(true);
        return view;
    }

    private void testMcp(McpServerConfig server) {
        Toast.makeText(this, R.string.mcp_testing, Toast.LENGTH_SHORT).show();
        loadExecutor.execute(() -> {
            try {
                McpClient.Discovery discovery = McpClient.discover(server);
                runOnUiThread(() -> Toast.makeText(
                        this,
                        getString(R.string.mcp_test_success, discovery.tools.length()),
                        Toast.LENGTH_LONG
                ).show());
            } catch (Exception error) {
                runOnUiThread(() -> Toast.makeText(
                        this,
                        getString(
                                R.string.mcp_test_failed,
                                error.getMessage() == null ? "未知错误" : error.getMessage()
                        ),
                        Toast.LENGTH_LONG
                ).show());
            }
        });
    }

    private void startMcpOAuth(McpServerConfig server) {
        loadExecutor.execute(() -> {
            try {
                Intent intent = McpOAuthManager.begin(this, server);
                runOnUiThread(() -> startActivity(intent));
            } catch (Exception error) {
                runOnUiThread(() -> Toast.makeText(
                        this,
                        getString(
                                R.string.mcp_test_failed,
                                error.getMessage() == null ? "OAuth 启动失败" : error.getMessage()
                        ),
                        Toast.LENGTH_LONG
                ).show());
            }
        });
    }

    private void handleMcpOAuthIntent(Intent intent) {
        Uri data = intent == null ? null : intent.getData();
        if (data == null || !"codex".equals(data.getScheme())
                || !"mcp".equals(data.getHost())
                || !"/oauth".equals(data.getPath())) {
            return;
        }
        loadExecutor.execute(() -> {
            try {
                boolean completed = McpOAuthManager.complete(this, data);
                runOnUiThread(() -> {
                    renderMcpServers();
                    Toast.makeText(
                            this,
                            completed ? R.string.mcp_oauth_success : R.string.mcp_oauth_cancelled,
                            Toast.LENGTH_LONG
                    ).show();
                });
            } catch (Exception error) {
                runOnUiThread(() -> Toast.makeText(
                        this,
                        getString(
                                R.string.mcp_test_failed,
                                error.getMessage() == null ? "OAuth 完成失败" : error.getMessage()
                        ),
                        Toast.LENGTH_LONG
                ).show());
            }
        });
    }

    private void confirmDeleteMcp(McpServerConfig server) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.mcp_delete_title)
                .setMessage(getString(R.string.mcp_delete_message, server.name))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete, (dialog, which) -> {
                    McpServerConfig.delete(this, server.name);
                    renderMcpServers();
                })
                .show();
    }

    private void showMcpTransportPicker(McpServerConfig existing) {
        if (existing != null) {
            showMcpEditor(existing);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.mcp_servers)
                .setItems(new String[]{
                        getString(R.string.mcp_stdio),
                        getString(R.string.mcp_http)
                }, (dialog, which) -> {
                    McpServerConfig config = new McpServerConfig();
                    config.transport = which == 0
                            ? McpServerConfig.TRANSPORT_STDIO
                            : McpServerConfig.TRANSPORT_HTTP;
                    showMcpEditor(config);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showMcpEditor(McpServerConfig config) {
        ScrollView scroll = new ScrollView(this);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), dp(12));
        scroll.addView(form);

        EditText name = addField(form, R.string.mcp_name, config.name, false);
        EditText command = null;
        EditText args = null;
        EditText env = null;
        EditText envVars = null;
        EditText cwd = null;
        EditText timeout = null;
        EditText url = null;
        EditText bearerEnv = null;
        EditText bearer = null;
        EditText headers = null;
        EditText envHeaders = null;
        EditText oauthId = null;
        EditText oauthSecret = null;
        EditText oauthResource = null;
        EditText scopes = null;
        EditText toolApproval = addField(
                form,
                R.string.mcp_tool_approval,
                mapLines(config.toolApproval, "="),
                true
        );
        if (!config.isHttp()) {
            command = addField(form, R.string.mcp_command, config.command, false);
            args = addField(form, R.string.mcp_arguments, joinLines(config.args), true);
            env = addField(form, R.string.mcp_environment, mapLines(config.env, "="), true);
            envVars = addField(form, R.string.mcp_environment_passthrough,
                    joinLines(config.envVars), true);
            cwd = addField(form, R.string.mcp_working_directory, config.cwd, false);
            timeout = addField(form, R.string.mcp_startup_timeout,
                    Integer.toString(config.startupTimeoutSec), false);
        } else {
            url = addField(form, R.string.mcp_url, config.url, false);
            bearerEnv = addField(form, R.string.mcp_bearer_token_env,
                    config.bearerTokenEnvVar, false);
            bearer = addField(form, R.string.mcp_bearer_token, config.bearerToken, false);
            bearer.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            headers = addField(form, R.string.mcp_headers,
                    mapLines(config.httpHeaders, ": "), true);
            envHeaders = addField(form, R.string.mcp_env_headers,
                    mapLines(config.envHttpHeaders, "="), true);
            oauthId = addField(form, R.string.mcp_oauth_client_id,
                    config.oauthClientId, false);
            oauthSecret = addField(form, R.string.mcp_oauth_client_secret,
                    config.oauthClientSecret, false);
            oauthSecret.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            oauthResource = addField(form, R.string.mcp_oauth_resource,
                    config.oauthResource, false);
            scopes = addField(form, R.string.mcp_oauth_scopes,
                    joinLines(config.oauthScopes), true);
        }

        final EditText commandInput = command;
        final EditText argsInput = args;
        final EditText envInput = env;
        final EditText envVarsInput = envVars;
        final EditText cwdInput = cwd;
        final EditText timeoutInput = timeout;
        final EditText urlInput = url;
        final EditText bearerEnvInput = bearerEnv;
        final EditText bearerInput = bearer;
        final EditText headersInput = headers;
        final EditText envHeadersInput = envHeaders;
        final EditText oauthIdInput = oauthId;
        final EditText oauthSecretInput = oauthSecret;
        final EditText oauthResourceInput = oauthResource;
        final EditText scopesInput = scopes;

        Switch enabled = new Switch(this);
        enabled.setText(R.string.mcp_enabled);
        enabled.setTextColor(getColor(R.color.codex_text_secondary));
        enabled.setChecked(config.enabled);
        form.addView(enabled);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(config.name.isEmpty() ? R.string.mcp_add : R.string.mcp_servers)
                .setView(scroll)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.save, null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(view -> {
                    McpServerConfig updated = new McpServerConfig();
                    updated.name = name.getText().toString().trim();
                    updated.enabled = enabled.isChecked();
                    updated.transport = config.transport;
                    if (!config.isHttp()) {
                        updated.command = text(commandInput);
                        updated.args = lines(text(argsInput));
                        updated.env = parseMap(text(envInput), "=");
                        updated.envVars = lines(text(envVarsInput));
                        updated.cwd = text(cwdInput);
                        updated.startupTimeoutSec = parseTimeout(text(timeoutInput));
                    } else {
                        updated.url = text(urlInput);
                        updated.bearerTokenEnvVar = text(bearerEnvInput);
                        updated.bearerToken = text(bearerInput);
                        updated.httpHeaders = parseMap(text(headersInput), ":");
                        updated.envHttpHeaders = parseMap(text(envHeadersInput), "=");
                        updated.oauthClientId = text(oauthIdInput);
                        updated.oauthClientSecret = text(oauthSecretInput);
                        updated.oauthResource = text(oauthResourceInput);
                        updated.oauthScopes = lines(text(scopesInput));
                    updated.oauthAccessToken = config.oauthAccessToken;
                    updated.oauthRefreshToken = config.oauthRefreshToken;
                    updated.oauthTokenEndpoint = config.oauthTokenEndpoint;
                    updated.oauthExpiresAt = config.oauthExpiresAt;
                    }
                    updated.toolApproval = parseMap(text(toolApproval), "=");
                    if (!updated.isValid()) {
                        Toast.makeText(this, R.string.mcp_invalid, Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (!config.name.isEmpty() && !config.name.equalsIgnoreCase(updated.name)) {
                        McpServerConfig.delete(this, config.name);
                    }
                    McpServerConfig.upsert(this, updated);
                    renderMcpServers();
                    dialog.dismiss();
                }));
        dialog.show();
    }

    private EditText addField(
            LinearLayout form,
            int labelResource,
            String value,
            boolean multiline
    ) {
        TextView label = new TextView(this);
        label.setText(labelResource);
        label.setTextColor(getColor(R.color.codex_text_secondary));
        label.setTextSize(12);
        label.setPadding(0, dp(10), 0, dp(4));
        form.addView(label);
        EditText input = new EditText(this);
        input.setText(value);
        input.setTextColor(getColor(R.color.codex_text_primary));
        input.setHintTextColor(getColor(R.color.codex_text_tertiary));
        input.setBackgroundResource(R.drawable.bg_settings_field);
        input.setPadding(dp(12), dp(8), dp(12), dp(8));
        input.setSingleLine(!multiline);
        if (multiline) {
            input.setMinLines(2);
            input.setGravity(Gravity.TOP | Gravity.START);
            input.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        }
        form.addView(input);
        return input;
    }

    private static String text(EditText input) {
        return input == null ? "" : input.getText().toString().trim();
    }

    private static int parseTimeout(String value) {
        try {
            return Math.max(1, Math.min(120, Integer.parseInt(value.trim())));
        } catch (Exception ignored) {
            return 20;
        }
    }

    private static List<String> lines(String value) {
        List<String> result = new ArrayList<>();
        for (String line : value.split("\\R")) {
            if (!line.trim().isEmpty()) {
                result.add(line.trim());
            }
        }
        return result;
    }

    private static String joinLines(List<String> values) {
        return values == null ? "" : String.join("\n", values);
    }

    private static Map<String, String> parseMap(String value, String separator) {
        Map<String, String> result = new LinkedHashMap<>();
        for (String line : value.split("\\R")) {
            int index = line.indexOf(separator);
            if (index > 0) {
                result.put(
                        line.substring(0, index).trim(),
                        line.substring(index + separator.length()).trim()
                );
            }
        }
        return result;
    }

    private static String mapLines(Map<String, String> values, String separator) {
        StringBuilder result = new StringBuilder();
        for (Map.Entry<String, String> entry : values.entrySet()) {
            if (result.length() > 0) {
                result.append('\n');
            }
            result.append(entry.getKey()).append(separator).append(entry.getValue());
        }
        return result.toString();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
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
