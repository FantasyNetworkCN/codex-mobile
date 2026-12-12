package cn.fantasynetwork.codex;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class CompatibleApiClient {
    private static final int MAX_ERROR_BYTES = 256 * 1024;

    private CompatibleApiClient() {
    }

    static void stream(ProviderConfig config, List<Message> messages, StreamListener listener)
            throws IOException {
        if (!config.isConfigured()) {
            throw new IOException("请先在设置中填写 API Key");
        }

        HttpURLConnection connection = (HttpURLConnection) new URL(
                config.chatCompletionsUrl()
        ).openConnection();
        try {
            byte[] body = buildRequestBody(config, messages).getBytes(StandardCharsets.UTF_8);
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(20_000);
            connection.setReadTimeout(180_000);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(body.length);
            connection.setRequestProperty("Authorization", "Bearer " + config.apiKey);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Accept", "text/event-stream");
            connection.setRequestProperty("Cache-Control", "no-cache");
            connection.setRequestProperty("User-Agent", "Codex-Mobile/0.2");
            try (OutputStream output = connection.getOutputStream()) {
                output.write(body);
            }

            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                String errorBody = readStream(
                        connection.getErrorStream(),
                        MAX_ERROR_BYTES
                );
                throw new IOException(readError(
                        errorBody,
                        "API 请求失败（HTTP " + status + "）"
                ));
            }

            String contentType = connection.getHeaderField("Content-Type");
            if (contentType != null
                    && contentType.toLowerCase(Locale.ROOT).contains("application/json")) {
                String response = readStream(connection.getInputStream(), 1024 * 1024);
                dispatchJsonResponse(response, listener);
                return;
            }

            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8)
            )) {
                StringBuilder eventData = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("data:")) {
                        if (eventData.length() > 0) {
                            eventData.append('\n');
                        }
                        eventData.append(line.substring(5).trim());
                    } else if (line.startsWith("{")) {
                        dispatchStreamData(line, listener);
                    } else if (line.isEmpty() && eventData.length() > 0) {
                        if (dispatchStreamData(eventData.toString(), listener)) {
                            return;
                        }
                        eventData.setLength(0);
                    }
                }
                if (eventData.length() > 0) {
                    dispatchStreamData(eventData.toString(), listener);
                }
            }
        } finally {
            connection.disconnect();
        }
    }

    static List<String> listModels(ProviderConfig config) throws IOException {
        Map<String, String> headers = new LinkedHashMap<>();
        if (!config.apiKey.isEmpty()) {
            headers.put("Authorization", "Bearer " + config.apiKey);
        }
        headers.put("Accept", "application/json");
        headers.put("User-Agent", "Codex-Mobile/0.2");

        HttpTransport.Response response = HttpTransport.request(
                config.modelsUrl(),
                "GET",
                headers,
                null,
                15_000,
                25_000
        );
        if (!response.isSuccessful()) {
            String fallback = response.status == 401
                    ? "API Key 无效或已过期"
                    : "无法获取模型列表（HTTP " + response.status + "）";
            throw new IOException(readError(response.body, fallback));
        }
        try {
            LinkedHashSet<String> models = new LinkedHashSet<>();
            Object rootValue = new JSONTokener(response.body).nextValue();
            if (rootValue instanceof JSONArray) {
                collectModelIds((JSONArray) rootValue, models);
            } else if (rootValue instanceof JSONObject) {
                JSONObject root = (JSONObject) rootValue;
                collectModelIds(root.optJSONArray("data"), models);
                collectModelIds(root.optJSONArray("models"), models);
            }
            List<String> result = new ArrayList<>(models);
            Collections.sort(result, String.CASE_INSENSITIVE_ORDER);
            if (result.isEmpty()) {
                throw new IOException("API 返回的模型列表为空");
            }
            return result;
        } catch (IOException error) {
            throw error;
        } catch (Exception error) {
            throw new IOException("无法解析模型列表", error);
        }
    }

    private static String buildRequestBody(ProviderConfig config, List<Message> messages)
            throws IOException {
        try {
            JSONArray array = new JSONArray();
            for (Message message : messages) {
                array.put(new JSONObject()
                        .put("role", message.role)
                        .put("content", message.content));
            }
            JSONObject body = new JSONObject()
                    .put("model", config.model)
                    .put("messages", array)
                    .put("stream", true)
                    .put("reasoning_effort", config.effectiveReasoningEffort());
            if (config.effectiveFastEnabled()) {
                body.put("service_tier", "priority");
            }
            return body.toString();
        } catch (Exception error) {
            throw new IOException("无法构建 API 请求", error);
        }
    }

    private static boolean dispatchStreamData(String data, StreamListener listener)
            throws IOException {
        if (data == null || data.isEmpty()) {
            return false;
        }
        if ("[DONE]".equals(data.trim())) {
            return true;
        }
        try {
            JSONObject root = new JSONObject(data);
            JSONObject error = root.optJSONObject("error");
            if (error != null) {
                throw new IOException(error.optString(
                        "message",
                        "API 流式响应返回错误"
                ));
            }
            JSONArray choices = root.optJSONArray("choices");
            if (choices == null || choices.length() == 0) {
                return false;
            }
            JSONObject choice = choices.optJSONObject(0);
            if (choice == null) {
                return false;
            }
            JSONObject delta = choice.optJSONObject("delta");
            if (delta == null) {
                delta = choice.optJSONObject("message");
            }
            if (delta == null) {
                return false;
            }
            String reasoning = extractReasoning(delta);
            if (!reasoning.isEmpty()) {
                listener.onReasoning(reasoning);
            }
            String content = extractText(delta.opt("content"));
            if (content.isEmpty()) {
                content = delta.optString("refusal");
            }
            if (!content.isEmpty()) {
                listener.onContent(content);
            }
            return false;
        } catch (IOException error) {
            throw error;
        } catch (Exception error) {
            throw new IOException("无法解析流式响应", error);
        }
    }

    private static void dispatchJsonResponse(String response, StreamListener listener)
            throws IOException {
        try {
            JSONObject root = new JSONObject(response);
            JSONArray choices = root.optJSONArray("choices");
            if (choices == null || choices.length() == 0) {
                throw new IOException(readError(response, "API 未返回消息"));
            }
            JSONObject message = choices.getJSONObject(0).optJSONObject("message");
            if (message == null) {
                throw new IOException("API 响应缺少 message");
            }
            String reasoning = extractReasoning(message);
            if (!reasoning.isEmpty()) {
                listener.onReasoning(reasoning);
            }
            String content = extractText(message.opt("content"));
            if (content.isEmpty()) {
                content = message.optString("refusal");
            }
            if (content.isEmpty()) {
                throw new IOException("API 返回了空消息");
            }
            listener.onContent(content);
        } catch (IOException error) {
            throw error;
        } catch (Exception error) {
            throw new IOException("无法解析 API 响应", error);
        }
    }

    private static String extractReasoning(JSONObject object) {
        String reasoning = firstText(
                object.opt("reasoning_content"),
                object.opt("reasoning"),
                object.opt("thinking")
        );
        if (!reasoning.isEmpty()) {
            return reasoning;
        }
        JSONArray details = object.optJSONArray("reasoning_details");
        if (details != null) {
            StringBuilder text = new StringBuilder();
            for (int index = 0; index < details.length(); index++) {
                JSONObject detail = details.optJSONObject(index);
                if (detail != null) {
                    text.append(firstText(
                            detail.opt("text"),
                            detail.opt("summary"),
                            detail.opt("content")
                    ));
                }
            }
            return text.toString();
        }
        return "";
    }

    private static String extractText(Object value) {
        if (value instanceof String) {
            return (String) value;
        }
        if (value instanceof JSONArray) {
            StringBuilder text = new StringBuilder();
            JSONArray parts = (JSONArray) value;
            for (int index = 0; index < parts.length(); index++) {
                Object part = parts.opt(index);
                if (part instanceof String) {
                    text.append((String) part);
                } else if (part instanceof JSONObject) {
                    text.append(((JSONObject) part).optString("text"));
                }
            }
            return text.toString();
        }
        return "";
    }

    private static String firstText(Object... values) {
        for (Object value : values) {
            String text = extractText(value);
            if (!text.isEmpty()) {
                return text;
            }
        }
        return "";
    }

    private static String readStream(InputStream input, int maxBytes) throws IOException {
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
                    throw new IOException("服务器响应过大");
                }
                output.write(buffer, 0, read);
            }
            return output.toString(StandardCharsets.UTF_8.name());
        }
    }

    private static void collectModelIds(JSONArray array, LinkedHashSet<String> output) {
        if (array == null) {
            return;
        }
        for (int index = 0; index < array.length(); index++) {
            Object item = array.opt(index);
            if (item instanceof String) {
                addModelId((String) item, output);
            } else if (item instanceof JSONObject) {
                addModelId(((JSONObject) item).optString("id"), output);
            }
        }
    }

    private static void addModelId(String value, LinkedHashSet<String> output) {
        String model = value == null ? "" : value.trim();
        if (!model.isEmpty()) {
            output.add(model);
        }
    }

    private static String readError(String body, String fallback) {
        try {
            JSONObject json = new JSONObject(body);
            JSONObject error = json.optJSONObject("error");
            if (error != null) {
                String message = error.optString("message");
                if (!message.isEmpty()) {
                    return message;
                }
            }
            String message = json.optString("message");
            if (!message.isEmpty()) {
                return message;
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }

    interface StreamListener {
        void onReasoning(String text);

        void onContent(String text);
    }

    static final class Message {
        final String role;
        final String content;

        Message(String role, String content) {
            this.role = role;
            this.content = content;
        }
    }
}
