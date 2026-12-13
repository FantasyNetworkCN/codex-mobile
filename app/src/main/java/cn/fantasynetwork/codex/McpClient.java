package cn.fantasynetwork.codex;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

final class McpClient {
    private static final String PROTOCOL_VERSION = "2025-06-18";
    private static final int MAX_RESPONSE_BYTES = 4 * 1024 * 1024;

    private McpClient() {
    }

    static Discovery discover(McpServerConfig config) throws Exception {
        try (Transport transport = open(config)) {
            JSONObject initialize = transport.initialize(config.startupTimeoutSec * 1000);
            JSONObject initResult = initialize.optJSONObject("result");
            Discovery discovery = new Discovery();
            if (initResult != null) {
                discovery.instructions = initResult.optString("instructions");
            }
            String cursor = "";
            for (int page = 0; page < 20; page++) {
                JSONObject params = new JSONObject();
                if (!cursor.isEmpty()) {
                    params.put("cursor", cursor);
                }
                JSONObject response = transport.request(
                        "tools/list",
                        params,
                        config.startupTimeoutSec * 1000
                );
                JSONObject result = response.optJSONObject("result");
                JSONArray tools = result == null ? null : result.optJSONArray("tools");
                if (tools != null) {
                    for (int index = 0; index < tools.length(); index++) {
                        JSONObject tool = tools.optJSONObject(index);
                        if (tool != null && !tool.optString("name").isEmpty()) {
                            discovery.tools.put(tool);
                        }
                    }
                }
                cursor = result == null ? "" : result.optString("nextCursor");
                if (cursor.isEmpty()) {
                    break;
                }
            }
            return discovery;
        }
    }

    static String call(
            McpServerConfig config,
            String toolName,
            JSONObject arguments
    ) throws Exception {
        try (Transport transport = open(config)) {
            transport.initialize(config.startupTimeoutSec * 1000);
            JSONObject params = new JSONObject()
                    .put("name", toolName)
                    .put("arguments", arguments == null ? new JSONObject() : arguments);
            JSONObject response = transport.request(
                    "tools/call",
                    params,
                    Math.max(30_000, config.startupTimeoutSec * 1000)
            );
            JSONObject error = response.optJSONObject("error");
            if (error != null) {
                throw new IOException(error.optString("message", "MCP 工具调用失败"));
            }
            JSONObject result = response.optJSONObject("result");
            return new JSONObject()
                    .put("ok", result == null || !result.optBoolean("isError", false))
                    .put("server", config.name)
                    .put("tool", toolName)
                    .put("result", response.optJSONObject("result"))
                    .toString();
        } catch (Exception error) {
            throw error instanceof IOException
                    ? (IOException) error
                    : new IOException("MCP 工具调用失败", error);
        }
    }

    static JSONObject operation(
            McpServerConfig config,
            String method,
            JSONObject params
    ) throws Exception {
        try (Transport transport = open(config)) {
            transport.initialize(config.startupTimeoutSec * 1000);
            JSONObject response = transport.request(
                    method,
                    params == null ? new JSONObject() : params,
                    Math.max(30_000, config.startupTimeoutSec * 1000)
            );
            JSONObject error = response.optJSONObject("error");
            if (error != null) {
                throw new IOException(error.optString("message", "MCP 请求失败"));
            }
            return response.optJSONObject("result");
        }
    }

    private static Transport open(McpServerConfig config) throws IOException {
        if (config.isHttp()) {
            return new HttpTransport(config);
        }
        return new StdioTransport(config);
    }

    static final class Discovery {
        final JSONArray tools = new JSONArray();
        String instructions = "";
    }

    private interface Transport extends AutoCloseable {
        JSONObject initialize(int timeoutMs) throws Exception;

        JSONObject request(String method, JSONObject params, int timeoutMs)
                throws Exception;

        @Override
        void close();
    }

    private static final class StdioTransport implements Transport {
        private final McpServerConfig config;
        private Process process;
        private BufferedReader reader;
        private OutputStream writer;
        private int nextId = 1;

        StdioTransport(McpServerConfig config) {
            this.config = config;
        }

        @Override
        public JSONObject initialize(int timeoutMs) throws Exception {
            ProcessBuilder builder = new ProcessBuilder();
            builder.command();
            java.util.List<String> command = new java.util.ArrayList<>();
            command.add(config.command);
            command.addAll(config.args);
            builder.command(command);
            if (!config.cwd.isEmpty()) {
                builder.directory(new java.io.File(config.cwd));
            }
            builder.environment().putAll(config.env);
            for (String name : config.envVars) {
                String value = System.getenv(name);
                if (value != null) {
                    builder.environment().put(name, value);
                }
            }
            builder.redirectErrorStream(true);
            process = builder.start();
            reader = new BufferedReader(new InputStreamReader(
                    process.getInputStream(),
                    StandardCharsets.UTF_8
            ));
            writer = process.getOutputStream();
            JSONObject response = request(
                    "initialize",
                    new JSONObject()
                            .put("protocolVersion", PROTOCOL_VERSION)
                            .put("capabilities", new JSONObject())
                            .put("clientInfo", new JSONObject()
                                    .put("name", "Codex Mobile")
                                    .put("version", "0.2")),
                    timeoutMs
            );
            notify("notifications/initialized", new JSONObject());
            return response;
        }

        @Override
        public JSONObject request(String method, JSONObject params, int timeoutMs)
                throws Exception {
            int id = nextId++;
            JSONObject request = new JSONObject()
                    .put("jsonrpc", "2.0")
                    .put("id", id)
                    .put("method", method)
                    .put("params", params == null ? new JSONObject() : params);
            write(request);
            ExecutorService executor = Executors.newSingleThreadExecutor(run -> {
                Thread thread = new Thread(run, "codex-mcp-stdio");
                thread.setDaemon(true);
                return thread;
            });
            Future<JSONObject> future = executor.submit(() -> readResponse(id));
            try {
                return future.get(Math.max(1000, timeoutMs), TimeUnit.MILLISECONDS);
            } catch (Exception error) {
                future.cancel(true);
                if (process != null) {
                    process.destroy();
                }
                throw new IOException("MCP stdio 请求超时或失败", error);
            } finally {
                executor.shutdownNow();
            }
        }

        private void notify(String method, JSONObject params) throws Exception {
            write(new JSONObject()
                    .put("jsonrpc", "2.0")
                    .put("method", method)
                    .put("params", params));
        }

        private void write(JSONObject value) throws Exception {
            writer.write(value.toString().getBytes(StandardCharsets.UTF_8));
            writer.write('\n');
            writer.flush();
        }

        private JSONObject readResponse(int id) throws IOException {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.trim().isEmpty()) {
                    continue;
                }
                try {
                    JSONObject value = new JSONObject(line);
                    if (value.optInt("id", -1) == id) {
                        return value;
                    }
                } catch (Exception ignored) {
                }
            }
            throw new IOException("MCP stdio 进程已关闭");
        }

        @Override
        public void close() {
            try {
                if (writer != null) {
                    writer.close();
                }
            } catch (Exception ignored) {
            }
            try {
                if (reader != null) {
                    reader.close();
                }
            } catch (Exception ignored) {
            }
            if (process != null) {
                process.destroy();
            }
        }
    }

    private static final class HttpTransport implements Transport {
        private final McpServerConfig config;
        private String sessionId = "";
        private int nextId = 1;

        HttpTransport(McpServerConfig config) {
            this.config = config;
        }

        @Override
        public JSONObject initialize(int timeoutMs) throws Exception {
            JSONObject response = request(
                    "initialize",
                    new JSONObject()
                            .put("protocolVersion", PROTOCOL_VERSION)
                            .put("capabilities", new JSONObject())
                            .put("clientInfo", new JSONObject()
                                    .put("name", "Codex Mobile")
                                    .put("version", "0.2")),
                    timeoutMs
            );
            notify("notifications/initialized", new JSONObject());
            return response;
        }

        @Override
        public JSONObject request(String method, JSONObject params, int timeoutMs)
                throws Exception {
            int id = nextId++;
            JSONObject response = post(new JSONObject()
                    .put("jsonrpc", "2.0")
                    .put("id", id)
                    .put("method", method)
                    .put("params", params == null ? new JSONObject() : params), timeoutMs);
            JSONObject error = response.optJSONObject("error");
            if (error != null) {
                throw new IOException(error.optString("message", "MCP 请求失败"));
            }
            return response;
        }

        private void notify(String method, JSONObject params) throws Exception {
            post(new JSONObject()
                    .put("jsonrpc", "2.0")
                    .put("method", method)
                    .put("params", params), 10_000);
        }

        private JSONObject post(JSONObject payload, int timeoutMs) throws Exception {
            HttpURLConnection connection = (HttpURLConnection) new URL(config.url)
                    .openConnection();
            try {
                connection.setRequestMethod("POST");
                connection.setConnectTimeout(Math.max(1000, timeoutMs));
                connection.setReadTimeout(Math.max(1000, timeoutMs));
                connection.setDoOutput(true);
                connection.setUseCaches(false);
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setRequestProperty("Accept", "application/json, text/event-stream");
                connection.setRequestProperty("MCP-Protocol-Version", PROTOCOL_VERSION);
                connection.setRequestProperty("Mcp-Method", payload.optString("method"));
                if (!sessionId.isEmpty()) {
                    connection.setRequestProperty("Mcp-Session-Id", sessionId);
                }
                String bearer = config.bearerToken;
                if (bearer.isEmpty() && !config.bearerTokenEnvVar.isEmpty()) {
                    bearer = System.getenv(config.bearerTokenEnvVar);
                }
                if (bearer != null && !bearer.isEmpty()) {
                    connection.setRequestProperty("Authorization", "Bearer " + bearer);
                } else {
                    String oauthToken = McpOAuthManager.accessToken(config);
                    if (!oauthToken.isEmpty()) {
                        connection.setRequestProperty("Authorization", "Bearer " + oauthToken);
                    }
                }
                for (Map.Entry<String, String> header : config.httpHeaders.entrySet()) {
                    connection.setRequestProperty(header.getKey(), header.getValue());
                }
                for (Map.Entry<String, String> header : config.envHttpHeaders.entrySet()) {
                    String value = System.getenv(header.getValue());
                    if (value != null) {
                        connection.setRequestProperty(header.getKey(), value);
                    }
                }
                byte[] bytes = payload.toString().getBytes(StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(bytes);
                }
                String responseSession = connection.getHeaderField("Mcp-Session-Id");
                if (responseSession != null && !responseSession.isEmpty()) {
                    sessionId = responseSession;
                }
                int status = connection.getResponseCode();
                String body = read(connection.getErrorStream(), MAX_RESPONSE_BYTES);
                if (status < 200 || status >= 300) {
                    throw new IOException("MCP HTTP 请求失败（HTTP " + status + "）");
                }
                String contentType = connection.getHeaderField("Content-Type");
                if (contentType != null && contentType.toLowerCase().contains("text/event-stream")) {
                    body = read(connection.getInputStream(), MAX_RESPONSE_BYTES);
                } else if (body.isEmpty()) {
                    body = read(connection.getInputStream(), MAX_RESPONSE_BYTES);
                }
                JSONObject result = parseResponse(body);
                if (result == null) {
                    throw new IOException("MCP HTTP 响应为空");
                }
                return result;
            } finally {
                connection.disconnect();
            }
        }

        private JSONObject parseResponse(String body) throws Exception {
            if (body == null || body.trim().isEmpty()) {
                return null;
            }
            String trimmed = body.trim();
            try {
                if (trimmed.startsWith("{")) {
                    return new JSONObject(trimmed);
                }
            } catch (Exception ignored) {
            }
            JSONObject fallback = null;
            for (String line : body.split("\\R")) {
                if (!line.startsWith("data:")) {
                    continue;
                }
                String data = line.substring(5).trim();
                if (data.isEmpty() || "[DONE]".equals(data)) {
                    continue;
                }
                try {
                    JSONObject value = new JSONObject(data);
                    if (value.has("id")) {
                        return value;
                    }
                    fallback = value;
                } catch (Exception ignored) {
                }
            }
            if (fallback != null) {
                return fallback;
            }
            throw new IOException("无法解析 MCP HTTP 响应");
        }

        private static String read(InputStream input, int maxBytes) throws IOException {
            if (input == null) {
                return "";
            }
            try (InputStream stream = input;
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int total = 0;
                int read;
                while ((read = stream.read(buffer)) != -1) {
                    total += read;
                    if (total > maxBytes) {
                        throw new IOException("MCP 响应过大");
                    }
                    output.write(buffer, 0, read);
                }
                return output.toString(StandardCharsets.UTF_8.name());
            }
        }

        @Override
        public void close() {
            sessionId = "";
        }
    }
}
