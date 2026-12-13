package cn.fantasynetwork.codex;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class McpServerConfig {
    static final String TRANSPORT_STDIO = "stdio";
    static final String TRANSPORT_HTTP = "streamable_http";
    private static final String STORE_KEY = "codex_mcp_servers";

    String name = "";
    boolean enabled = true;
    String transport = TRANSPORT_STDIO;
    String command = "";
    List<String> args = new ArrayList<>();
    Map<String, String> env = new LinkedHashMap<>();
    List<String> envVars = new ArrayList<>();
    String cwd = "";
    int startupTimeoutSec = 20;
    String url = "";
    String bearerTokenEnvVar = "";
    String bearerToken = "";
    Map<String, String> httpHeaders = new LinkedHashMap<>();
    Map<String, String> envHttpHeaders = new LinkedHashMap<>();
    String oauthClientId = "";
    String oauthClientSecret = "";
    String oauthResource = "";
    List<String> oauthScopes = new ArrayList<>();
    String oauthAccessToken = "";
    String oauthRefreshToken = "";
    String oauthTokenEndpoint = "";
    long oauthExpiresAt;
    Map<String, String> toolApproval = new LinkedHashMap<>();

    static List<McpServerConfig> load(Context context) {
        String stored = null;
        try {
            stored = SettingsFileStore.read(context, SettingsFileStore.MCP);
        } catch (Exception ignored) {
        }
        if (stored == null || stored.isEmpty()) {
            String legacy = new SecureStore(context).read(STORE_KEY);
            if (legacy == null || legacy.isEmpty()) {
                return new ArrayList<>();
            }
            try {
                JSONArray values = new JSONObject(legacy).optJSONArray("servers");
                List<McpServerConfig> migrated = new ArrayList<>();
                if (values != null) {
                    for (int index = 0; index < values.length(); index++) {
                        JSONObject value = values.optJSONObject(index);
                        if (value != null) {
                            McpServerConfig server = fromJson(value);
                            server.bearerToken = value.optString("bearer_token");
                            server.oauthClientSecret = value.optString("oauth_client_secret");
                            server.oauthAccessToken = value.optString("oauth_access_token");
                            server.oauthRefreshToken = value.optString("oauth_refresh_token");
                            migrated.add(server);
                        }
                    }
                }
                save(context, migrated);
                new SecureStore(context).clear(STORE_KEY);
                return migrated;
            } catch (Exception ignored) {
                return new ArrayList<>();
            }
        }
        try {
            JSONArray values = new JSONObject(stored).optJSONArray("servers");
            List<McpServerConfig> result = new ArrayList<>();
            if (values != null) {
                for (int index = 0; index < values.length(); index++) {
                    JSONObject value = values.optJSONObject(index);
                    if (value != null) {
                        McpServerConfig server = fromJson(value);
                        applySecrets(context, server);
                        result.add(server);
                    }
                }
            }
            return result;
        } catch (Exception ignored) {
            return new ArrayList<>();
        }
    }

    static void save(Context context, List<McpServerConfig> servers) {
        try {
            JSONArray values = new JSONArray();
            for (McpServerConfig server : servers) {
                values.put(server.toJson());
            }
            SettingsFileStore.write(
                    context,
                    SettingsFileStore.MCP,
                    new JSONObject().put("servers", values).toString()
            );
            SecureStore secure = new SecureStore(context);
            for (McpServerConfig server : servers) {
                saveSecrets(secure, server);
            }
        } catch (Exception error) {
            throw new IllegalStateException("无法保存 MCP 设置", error);
        }
    }

    static void upsert(Context context, McpServerConfig server) {
        List<McpServerConfig> servers = load(context);
        boolean replaced = false;
        for (int index = 0; index < servers.size(); index++) {
            if (servers.get(index).name.equalsIgnoreCase(server.name)) {
                servers.set(index, server);
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            servers.add(server);
        }
        save(context, servers);
    }

    static void delete(Context context, String name) {
        List<McpServerConfig> servers = load(context);
        servers.removeIf(server -> server.name.equalsIgnoreCase(name));
        save(context, servers);
    }

    boolean isHttp() {
        return TRANSPORT_HTTP.equals(transport);
    }

    boolean isValid() {
        if (name.trim().isEmpty()) {
            return false;
        }
        if (isHttp()) {
            try {
                URI uri = URI.create(url.trim());
                String host = uri.getHost();
                boolean secure = "https".equalsIgnoreCase(uri.getScheme());
                boolean loopback = "http".equalsIgnoreCase(uri.getScheme())
                        && ("127.0.0.1".equals(host)
                        || "localhost".equalsIgnoreCase(host)
                        || "::1".equals(host));
                return (secure || loopback) && host != null && !host.isEmpty();
            } catch (Exception ignored) {
                return false;
            }
        }
        return !command.trim().isEmpty();
    }

    String slug() {
        String value = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]+", "_");
        if (value.isEmpty()) {
            value = "server";
        }
        return value.length() > 20 ? value.substring(0, 20) : value;
    }

    boolean requiresApproval(String toolName) {
        String mode = toolApproval.get(toolName);
        return !"approve".equals(mode) && !"never".equals(mode);
    }

    JSONObject toJson() {
        try {
            return new JSONObject()
                    .put("name", name)
                    .put("enabled", enabled)
                    .put("transport", transport)
                    .put("command", command)
                    .put("args", new JSONArray(args))
                    .put("env", new JSONObject(env))
                    .put("env_vars", new JSONArray(envVars))
                    .put("cwd", cwd)
                    .put("startup_timeout_sec", startupTimeoutSec)
                    .put("url", url)
                    .put("bearer_token_env_var", bearerTokenEnvVar)
                    .put("http_headers", new JSONObject(httpHeaders))
                    .put("env_http_headers", new JSONObject(envHttpHeaders))
                    .put("oauth_client_id", oauthClientId)
                    .put("oauth_resource", oauthResource)
                    .put("oauth_scopes", new JSONArray(oauthScopes))
                    .put("oauth_token_endpoint", oauthTokenEndpoint)
                    .put("oauth_expires_at", oauthExpiresAt)
                    .put("tool_approval", new JSONObject(toolApproval));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    static McpServerConfig fromJson(JSONObject json) {
        McpServerConfig value = new McpServerConfig();
        value.name = json.optString("name");
        value.enabled = json.optBoolean("enabled", true);
        value.transport = json.optString("transport", TRANSPORT_STDIO);
        value.command = json.optString("command");
        value.args = strings(json.optJSONArray("args"));
        value.env = stringMap(json.optJSONObject("env"));
        value.envVars = strings(json.optJSONArray("env_vars"));
        value.cwd = json.optString("cwd");
        value.startupTimeoutSec = Math.max(
                1,
                Math.min(120, json.optInt("startup_timeout_sec", 20))
        );
        value.url = json.optString("url");
        value.bearerTokenEnvVar = json.optString("bearer_token_env_var");
        value.httpHeaders = stringMap(json.optJSONObject("http_headers"));
        value.envHttpHeaders = stringMap(json.optJSONObject("env_http_headers"));
        value.oauthClientId = json.optString("oauth_client_id");
        value.oauthResource = json.optString("oauth_resource");
        value.oauthScopes = strings(json.optJSONArray("oauth_scopes"));
        value.oauthTokenEndpoint = json.optString("oauth_token_endpoint");
        value.oauthExpiresAt = json.optLong("oauth_expires_at");
        value.toolApproval = stringMap(json.optJSONObject("tool_approval"));
        return value;
    }

    private static void applySecrets(Context context, McpServerConfig server) {
        SecureStore secure = new SecureStore(context);
        String prefix = "mcp_" + server.slug() + "_";
        server.bearerToken = valueOrEmpty(secure.read(prefix + "bearer"));
        server.oauthClientSecret = valueOrEmpty(secure.read(prefix + "client_secret"));
        server.oauthAccessToken = valueOrEmpty(secure.read(prefix + "access_token"));
        server.oauthRefreshToken = valueOrEmpty(secure.read(prefix + "refresh_token"));
    }

    private static void saveSecrets(SecureStore secure, McpServerConfig server) {
        String prefix = "mcp_" + server.slug() + "_";
        writeOrClear(secure, prefix + "bearer", server.bearerToken);
        writeOrClear(secure, prefix + "client_secret", server.oauthClientSecret);
        writeOrClear(secure, prefix + "access_token", server.oauthAccessToken);
        writeOrClear(secure, prefix + "refresh_token", server.oauthRefreshToken);
    }

    private static void writeOrClear(SecureStore secure, String key, String value) {
        if (value == null || value.isEmpty()) {
            secure.clear(key);
        } else {
            secure.write(key, value);
        }
    }

    private static String valueOrEmpty(String value) {
        return value == null ? "" : value;
    }

    private static List<String> strings(JSONArray array) {
        List<String> values = new ArrayList<>();
        if (array != null) {
            for (int index = 0; index < array.length(); index++) {
                String value = array.optString(index).trim();
                if (!value.isEmpty()) {
                    values.add(value);
                }
            }
        }
        return values;
    }

    private static Map<String, String> stringMap(JSONObject object) {
        Map<String, String> values = new LinkedHashMap<>();
        if (object == null) {
            return values;
        }
        Iterator<String> keys = object.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            values.put(key, object.optString(key));
        }
        return values;
    }
}
