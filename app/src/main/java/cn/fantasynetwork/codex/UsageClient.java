package cn.fantasynetwork.codex;

import android.content.Context;

import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

final class UsageClient {
    private static final String USAGE_URL = "https://chatgpt.com/backend-api/wham/usage";
    private static final String RESET_CREDITS_URL =
            "https://chatgpt.com/backend-api/wham/rate-limit-reset-credits";

    private UsageClient() {
    }

    static UsageSnapshot fetch(Context context) throws IOException {
        OpenAiAuthManager authManager = OpenAiAuthManager.get(context);
        AuthSession session = authManager.validSession();
        HttpTransport.Response response = getUsage(session);
        if (response.status == 401) {
            session = authManager.refreshAfterUnauthorized();
            response = getUsage(session);
        }
        if (!response.isSuccessful()) {
            throw new IOException(readError(response.body, "无法读取用量"));
        }
        try {
            return UsageSnapshot.fromJson(new JSONObject(response.body));
        } catch (Exception error) {
            throw new IOException("无法解析用量响应", error);
        }
    }

    static ResetResult reset(Context context) throws IOException {
        OpenAiAuthManager authManager = OpenAiAuthManager.get(context);
        AuthSession session = authManager.validSession();
        HttpTransport.Response response = postReset(session);
        if (response.status == 401) {
            session = authManager.refreshAfterUnauthorized();
            response = postReset(session);
        }
        if (!response.isSuccessful()) {
            throw new IOException(readError(response.body, "重置失败"));
        }
        try {
            JSONObject json = new JSONObject(response.body);
            return new ResetResult(
                    json.optString("code"),
                    json.optInt("windows_reset")
            );
        } catch (Exception error) {
            throw new IOException("无法解析重置响应", error);
        }
    }

    private static HttpTransport.Response getUsage(AuthSession session) throws IOException {
        Map<String, String> headers = authHeaders(session);
        return HttpTransport.request(USAGE_URL, "GET", headers, null, 15_000, 20_000);
    }

    private static HttpTransport.Response postReset(AuthSession session) throws IOException {
        Map<String, String> headers = authHeaders(session);
        headers.put("Content-Type", "application/json");
        String body = "{\"redeem_request_id\":\"" + UUID.randomUUID() + "\"}";
        return HttpTransport.request(
                RESET_CREDITS_URL + "/consume",
                "POST",
                headers,
                body.getBytes(StandardCharsets.UTF_8),
                15_000,
                25_000
        );
    }

    private static Map<String, String> authHeaders(AuthSession session) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", "Bearer " + session.accessToken);
        headers.put("Accept", "application/json");
        headers.put("User-Agent", OpenAiAuthManager.USER_AGENT);
        headers.put("Originator", "codex_cli_rs");
        if (!session.accountId.isEmpty()) {
            headers.put("chatgpt-account-id", session.accountId);
        }
        return headers;
    }

    private static String readError(String body, String fallback) {
        try {
            JSONObject json = new JSONObject(body);
            JSONObject error = json.optJSONObject("error");
            if (error != null) {
                String message = error.optString("message");
                if (!message.isEmpty()) {
                    return fallback + "：" + message;
                }
            }
            String detail = json.optString("detail");
            if (!detail.isEmpty()) {
                return fallback + "：" + detail;
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }

    static final class UsageSnapshot {
        final String planType;
        final UsageWindow primary;
        final UsageWindow secondary;
        final int availableResets;
        final boolean rateLimitReached;

        UsageSnapshot(
                String planType,
                UsageWindow primary,
                UsageWindow secondary,
                int availableResets,
                boolean rateLimitReached
        ) {
            this.planType = planType;
            this.primary = primary;
            this.secondary = secondary;
            this.availableResets = availableResets;
            this.rateLimitReached = rateLimitReached;
        }

        static UsageSnapshot fromJson(JSONObject root) {
            JSONObject rateLimit = root.optJSONObject("rate_limit");
            UsageWindow primary = UsageWindow.fromJson(
                    rateLimit == null ? null : rateLimit.optJSONObject("primary_window")
            );
            UsageWindow secondary = UsageWindow.fromJson(
                    rateLimit == null ? null : rateLimit.optJSONObject("secondary_window")
            );
            JSONObject resetCredits = root.optJSONObject("rate_limit_reset_credits");
            int resets = resetCredits == null
                    ? 0
                    : resetCredits.optInt("available_count", 0);
            boolean reached = rateLimit != null && !rateLimit.optBoolean("allowed", true);
            return new UsageSnapshot(
                    root.optString("plan_type"),
                    primary,
                    secondary,
                    resets,
                    reached
            );
        }
    }

    static final class UsageWindow {
        final double usedPercent;
        final long windowMinutes;
        final long resetsAt;

        UsageWindow(double usedPercent, long windowMinutes, long resetsAt) {
            this.usedPercent = usedPercent;
            this.windowMinutes = windowMinutes;
            this.resetsAt = resetsAt;
        }

        static UsageWindow fromJson(JSONObject json) {
            if (json == null) {
                return null;
            }
            long seconds = json.optLong("limit_window_seconds", 0L);
            return new UsageWindow(
                    json.optDouble("used_percent", 0d),
                    seconds > 0 ? seconds / 60L : 0L,
                    json.optLong("reset_at", 0L)
            );
        }
    }

    static final class ResetResult {
        final String code;
        final int windowsReset;

        ResetResult(String code, int windowsReset) {
            this.code = code;
            this.windowsReset = windowsReset;
        }

        boolean succeeded() {
            return "reset".equals(code);
        }
    }
}
