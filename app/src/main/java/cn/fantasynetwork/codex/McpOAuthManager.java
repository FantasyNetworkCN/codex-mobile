package cn.fantasynetwork.codex;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

final class McpOAuthManager {
    private static final String PENDING_KEY = "codex_mcp_oauth_pending";
    private static final String REDIRECT_URI = "codex://mcp/oauth";

    private McpOAuthManager() {
    }

    static Intent begin(Context context, McpServerConfig config) throws Exception {
        JSONObject metadata = discoverMetadata(config.url);
        String authorizationEndpoint = metadata.optString("authorization_endpoint");
        String tokenEndpoint = metadata.optString("token_endpoint");
        if (authorizationEndpoint.isEmpty() || tokenEndpoint.isEmpty()) {
            throw new IllegalStateException("MCP 服务未提供 OAuth 端点");
        }
        if (config.oauthClientId.isEmpty()) {
            String registrationEndpoint = metadata.optString("registration_endpoint");
            if (registrationEndpoint.isEmpty()) {
                throw new IllegalStateException("MCP 服务未提供动态客户端注册端点");
            }
            JSONObject registration = new JSONObject()
                    .put("client_name", "Codex Mobile")
                    .put("redirect_uris", new JSONArray().put(REDIRECT_URI))
                    .put("grant_types", new JSONArray()
                            .put("authorization_code").put("refresh_token"))
                    .put("response_types", new JSONArray().put("code"))
                    .put("token_endpoint_auth_method", "none");
            JSONObject registered = requestJson(
                    registrationEndpoint,
                    "POST",
                    "application/json",
                    registration.toString().getBytes(StandardCharsets.UTF_8),
                    null
            );
            config.oauthClientId = registered.optString("client_id");
            config.oauthClientSecret = registered.optString("client_secret");
            if (config.oauthClientId.isEmpty()) {
                throw new IllegalStateException("MCP 动态客户端注册失败");
            }
        }
        config.oauthTokenEndpoint = tokenEndpoint;
        McpServerConfig.upsert(context, config);

        String verifier = randomToken();
        String challenge = base64Url(MessageDigest.getInstance("SHA-256")
                .digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        String state = UUID.randomUUID().toString();
        JSONObject pending = new JSONObject()
                .put("server", config.name)
                .put("state", state)
                .put("verifier", verifier)
                .put("token_endpoint", tokenEndpoint)
                .put("client_id", config.oauthClientId)
                .put("client_secret", config.oauthClientSecret)
                .put("redirect_uri", REDIRECT_URI);
        new SecureStore(context).write(PENDING_KEY, pending.toString());

        StringBuilder url = new StringBuilder(authorizationEndpoint)
                .append(authorizationEndpoint.contains("?") ? "&" : "?")
                .append("response_type=code")
                .append("&client_id=").append(encode(config.oauthClientId))
                .append("&redirect_uri=").append(encode(REDIRECT_URI))
                .append("&state=").append(encode(state))
                .append("&code_challenge=").append(encode(challenge))
                .append("&code_challenge_method=S256");
        if (!config.oauthResource.isEmpty()) {
            url.append("&resource=").append(encode(config.oauthResource));
        }
        if (!config.oauthScopes.isEmpty()) {
            url.append("&scope=").append(encode(String.join(" ", config.oauthScopes)));
        }
        return new Intent(Intent.ACTION_VIEW, Uri.parse(url.toString()));
    }

    static boolean complete(Context context, Uri callback) throws Exception {
        String code = callback.getQueryParameter("code");
        String state = callback.getQueryParameter("state");
        String error = callback.getQueryParameter("error");
        if (error != null) {
            throw new IllegalStateException(callback.getQueryParameter("error_description"));
        }
        if (code == null || state == null) {
            return false;
        }
        SecureStore secure = new SecureStore(context);
        String stored = secure.read(PENDING_KEY);
        if (stored == null) {
            throw new IllegalStateException("MCP OAuth 请求已过期");
        }
        JSONObject pending = new JSONObject(stored);
        if (!state.equals(pending.optString("state"))) {
            throw new IllegalStateException("MCP OAuth state 校验失败");
        }
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "authorization_code");
        form.put("code", code);
        form.put("redirect_uri", pending.optString("redirect_uri"));
        form.put("client_id", pending.optString("client_id"));
        form.put("code_verifier", pending.optString("verifier"));
        if (!pending.optString("client_secret").isEmpty()) {
            form.put("client_secret", pending.optString("client_secret"));
        }
        JSONObject token = requestJson(
                pending.optString("token_endpoint"),
                "POST",
                "application/x-www-form-urlencoded",
                formEncode(form).getBytes(StandardCharsets.UTF_8),
                null
        );
        String serverName = pending.optString("server");
        for (McpServerConfig server : McpServerConfig.load(context)) {
            if (server.name.equals(serverName)) {
                server.oauthAccessToken = token.optString("access_token");
                server.oauthRefreshToken = token.optString("refresh_token");
                server.oauthTokenEndpoint = pending.optString("token_endpoint");
                server.oauthExpiresAt = System.currentTimeMillis()
                        + token.optLong("expires_in", 3600L) * 1000L;
                McpServerConfig.upsert(context, server);
                break;
            }
        }
        secure.clear(PENDING_KEY);
        return true;
    }

    static String accessToken(McpServerConfig config) {
        if (config.oauthAccessToken.isEmpty()
                || config.oauthExpiresAt > System.currentTimeMillis() + 60_000L) {
            return config.oauthAccessToken;
        }
        if (config.oauthRefreshToken.isEmpty() || config.oauthTokenEndpoint.isEmpty()) {
            return config.oauthAccessToken;
        }
        try {
            Map<String, String> form = new LinkedHashMap<>();
            form.put("grant_type", "refresh_token");
            form.put("refresh_token", config.oauthRefreshToken);
            form.put("client_id", config.oauthClientId);
            if (!config.oauthClientSecret.isEmpty()) {
                form.put("client_secret", config.oauthClientSecret);
            }
            JSONObject token = requestJson(
                    config.oauthTokenEndpoint,
                    "POST",
                    "application/x-www-form-urlencoded",
                    formEncode(form).getBytes(StandardCharsets.UTF_8),
                    null
            );
            config.oauthAccessToken = token.optString("access_token", config.oauthAccessToken);
            config.oauthRefreshToken = token.optString(
                    "refresh_token", config.oauthRefreshToken
            );
            config.oauthExpiresAt = System.currentTimeMillis()
                    + token.optLong("expires_in", 3600L) * 1000L;
            return config.oauthAccessToken;
        } catch (Exception ignored) {
            return config.oauthAccessToken;
        }
    }

    private static JSONObject discoverMetadata(String serverUrl) throws Exception {
        URI uri = URI.create(serverUrl);
        String origin = uri.getScheme() + "://" + uri.getAuthority();
        String[] paths = {
                origin + "/.well-known/oauth-authorization-server",
                origin + "/.well-known/openid-configuration"
        };
        Exception last = null;
        for (String path : paths) {
            try {
                JSONObject value = requestJson(path, "GET", null, null, null);
                if (!value.optString("authorization_endpoint").isEmpty()) {
                    return value;
                }
            } catch (Exception error) {
                last = error;
            }
        }
        throw last == null ? new IllegalStateException("无法发现 MCP OAuth 元数据") : last;
    }

    private static JSONObject requestJson(
            String endpoint,
            String method,
            String contentType,
            byte[] body,
            String bearer
    ) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint).openConnection();
        try {
            connection.setRequestMethod(method);
            connection.setConnectTimeout(15_000);
            connection.setReadTimeout(25_000);
            connection.setRequestProperty("Accept", "application/json");
            if (contentType != null) {
                connection.setRequestProperty("Content-Type", contentType);
            }
            if (bearer != null) {
                connection.setRequestProperty("Authorization", "Bearer " + bearer);
            }
            if (body != null) {
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(body.length);
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(body);
                }
            }
            int status = connection.getResponseCode();
            String response = read(status >= 400
                    ? connection.getErrorStream()
                    : connection.getInputStream());
            if (status < 200 || status >= 300) {
                throw new IllegalStateException("OAuth 请求失败（HTTP " + status + "）");
            }
            return new JSONObject(response);
        } finally {
            connection.disconnect();
        }
    }

    private static String formEncode(Map<String, String> values) throws Exception {
        StringBuilder result = new StringBuilder();
        for (Map.Entry<String, String> entry : values.entrySet()) {
            if (result.length() > 0) {
                result.append('&');
            }
            result.append(encode(entry.getKey())).append('=').append(encode(entry.getValue()));
        }
        return result.toString();
    }

    private static String encode(String value) throws Exception {
        return URLEncoder.encode(value, StandardCharsets.UTF_8.name());
    }

    private static String randomToken() {
        byte[] bytes = new byte[48];
        new SecureRandom().nextBytes(bytes);
        return base64Url(bytes);
    }

    private static String base64Url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String read(InputStream input) throws Exception {
        if (input == null) {
            return "";
        }
        try (InputStream stream = input;
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = stream.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
            return output.toString(StandardCharsets.UTF_8.name());
        }
    }
}
