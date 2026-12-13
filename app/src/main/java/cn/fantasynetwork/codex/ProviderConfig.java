package cn.fantasynetwork.codex;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

final class ProviderConfig {
    static final String DEFAULT_BASE_URL = "https://ai.nekocore.cn";
    static final String DEFAULT_MODEL = "deepseek-v4.1-flash";
    static final String DEFAULT_CODEX_MODEL = "gpt-5.6-sol";

    private static final String STORE_KEY = "openai_compatible_provider";
    private static final String API_KEY_STORE_KEY = "openai_compatible_api_key";

    final String baseUrl;
    final String apiKey;
    final String model;
    final List<String> models;
    final String reasoningEffort;
    final boolean fastEnabled;

    ProviderConfig(String baseUrl, String apiKey, String model) {
        this(baseUrl, apiKey, model, Collections.emptyList(), "high", false);
    }

    ProviderConfig(String baseUrl, String apiKey, String model, List<String> models) {
        this(baseUrl, apiKey, model, models, "high", false);
    }

    ProviderConfig(
            String baseUrl,
            String apiKey,
            String model,
            List<String> models,
            String reasoningEffort,
            boolean fastEnabled
    ) {
        this.baseUrl = normalizeBaseUrl(baseUrl);
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = model == null || model.trim().isEmpty()
                ? DEFAULT_MODEL
                : model.trim();
        this.models = models == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(models));
        this.reasoningEffort = normalizeEffort(reasoningEffort, this.model);
        this.fastEnabled = isGptModel() && fastEnabled;
    }

    static ProviderConfig load(Context context) {
        SecureStore secure = new SecureStore(context);
        String stored = null;
        try {
            stored = SettingsFileStore.read(context, SettingsFileStore.PROVIDER);
        } catch (Exception ignored) {
        }
        String apiKey = secure.read(API_KEY_STORE_KEY);
        if (stored == null || stored.isEmpty()) {
            String legacy = secure.read(STORE_KEY);
            if (legacy == null || legacy.isEmpty()) {
                return defaults();
            }
            try {
                JSONObject legacyJson = new JSONObject(legacy);
                apiKey = legacyJson.optString("api_key");
                ProviderConfig migrated = fromJson(legacyJson, apiKey);
                migrated.save(context);
                secure.clear(STORE_KEY);
                return migrated;
            } catch (Exception ignored) {
                return defaults();
            }
        }
        try {
            JSONObject json = new JSONObject(stored);
            return fromJson(json, apiKey);
        } catch (Exception ignored) {
            return defaults();
        }
    }

    private static ProviderConfig fromJson(JSONObject json, String apiKey) {
        try {
            List<String> models = new ArrayList<>();
            JSONArray modelsJson = json.optJSONArray("models");
            if (modelsJson != null) {
                for (int index = 0; index < modelsJson.length(); index++) {
                    String value = modelsJson.optString(index).trim();
                    if (!value.isEmpty()) {
                        models.add(value);
                    }
                }
            }
            return new ProviderConfig(
                    json.optString("base_url", DEFAULT_BASE_URL),
                    apiKey,
                    json.optString("model", DEFAULT_MODEL),
                    models,
                    json.optString("reasoning_effort", "high"),
                    json.optBoolean("fast_enabled", false)
            );
        } catch (Exception ignored) {
            return defaults();
        }
    }

    static ProviderConfig defaults() {
        return new ProviderConfig(DEFAULT_BASE_URL, "", DEFAULT_MODEL);
    }

    void save(Context context) {
        try {
            JSONObject json = new JSONObject()
                    .put("base_url", baseUrl)
                    .put("model", model)
                    .put("models", new JSONArray(models))
                    .put("reasoning_effort", reasoningEffort)
                    .put("fast_enabled", fastEnabled);
            SettingsFileStore.write(context, SettingsFileStore.PROVIDER, json.toString());
            SecureStore secure = new SecureStore(context);
            if (apiKey.isEmpty()) {
                secure.clear(API_KEY_STORE_KEY);
            } else {
                secure.write(API_KEY_STORE_KEY, apiKey);
            }
        } catch (Exception error) {
            throw new IllegalStateException("无法保存 API 设置", error);
        }
    }

    boolean isConfigured() {
        return !apiKey.isEmpty();
    }

    String chatCompletionsUrl() {
        if (baseUrl.endsWith("/chat/completions")) {
            return baseUrl;
        }
        if (baseUrl.endsWith("/v1")) {
            return baseUrl + "/chat/completions";
        }
        return baseUrl + "/v1/chat/completions";
    }

    String modelsUrl() {
        String base = baseUrl;
        if (base.endsWith("/chat/completions")) {
            base = base.substring(0, base.length() - "/chat/completions".length());
        }
        if (base.endsWith("/v1")) {
            return base + "/models";
        }
        return base + "/v1/models";
    }

    ProviderConfig withModel(String value) {
        return new ProviderConfig(
                baseUrl,
                apiKey,
                value,
                models,
                reasoningEffort,
                fastEnabled
        );
    }

    ProviderConfig withModels(List<String> availableModels) {
        if (availableModels == null || availableModels.isEmpty()) {
            return new ProviderConfig(
                    baseUrl,
                    apiKey,
                    model,
                    Collections.emptyList(),
                    reasoningEffort,
                    fastEnabled
            );
        }
        String selected = availableModels.contains(model) ? model : availableModels.get(0);
        return new ProviderConfig(
                baseUrl,
                apiKey,
                selected,
                availableModels,
                reasoningEffort,
                fastEnabled
        );
    }

    ProviderConfig withReasoningEffort(String value) {
        return new ProviderConfig(
                baseUrl,
                apiKey,
                model,
                models,
                value,
                fastEnabled
        );
    }

    ProviderConfig withFastEnabled(boolean enabled) {
        return new ProviderConfig(
                baseUrl,
                apiKey,
                model,
                models,
                reasoningEffort,
                isGptModel() && enabled
        );
    }

    ProviderConfig withDefaultCodexModel() {
        List<String> updatedModels = new ArrayList<>(models);
        if (!updatedModels.contains(DEFAULT_CODEX_MODEL)) {
            updatedModels.add(0, DEFAULT_CODEX_MODEL);
        }
        return new ProviderConfig(
                baseUrl,
                apiKey,
                DEFAULT_CODEX_MODEL,
                updatedModels,
                "low",
                false
        );
    }

    boolean isGptModel() {
        return model.toLowerCase(Locale.ROOT).startsWith("gpt");
    }

    boolean effectiveFastEnabled() {
        return isGptModel() && fastEnabled;
    }

    String effectiveReasoningEffort() {
        return reasoningEffort;
    }

    private static String normalizeEffort(String value, String model) {
        boolean gpt = model.toLowerCase(Locale.ROOT).startsWith("gpt");
        if (gpt && ("xhigh".equals(value) || "max".equals(value) || "ultra".equals(value))) {
            return value;
        }
        if ("low".equals(value) || "medium".equals(value) || "high".equals(value)) {
            return value;
        }
        return "high";
    }

    static String normalizeBaseUrl(String value) {
        String base = value == null ? "" : value.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base.isEmpty() ? DEFAULT_BASE_URL : base;
    }

    static boolean isValidBaseUrl(String value) {
        try {
            URI uri = URI.create(normalizeBaseUrl(value));
            return "https".equalsIgnoreCase(uri.getScheme())
                    && uri.getHost() != null
                    && !uri.getHost().isEmpty();
        } catch (Exception ignored) {
            return false;
        }
    }
}
