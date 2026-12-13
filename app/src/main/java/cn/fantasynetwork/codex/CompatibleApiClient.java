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
    private static final int MAX_TITLE_CHARS = 60;
    static final int STREAM_MAX_RETRIES = 5;
    private static final int MAX_TITLE_INPUT_CHARS = 2000;
    private static final String TITLE_INSTRUCTION =
            "Generate a concise, single-line task title of at most "
                    + MAX_TITLE_CHARS
                    + " characters and under five words where possible. "
                    + "Start with an imperative verb. Capitalize only the first word unless "
                    + "the user's language, proper nouns, acronyms, or code terms require "
                    + "otherwise. Preserve ticket references exactly. Write in the user's "
                    + "language. Do not use quotes, markdown, or trailing punctuation. "
                    + "Do not answer the request.";

    private CompatibleApiClient() {
    }

    static StreamResult stream(
            ProviderConfig config,
            List<Message> messages,
            JSONArray tools,
            StreamListener listener,
            StreamCancellation cancellation
    ) throws IOException {
        if (!config.isConfigured()) {
            throw new IOException("请先在设置中填写 API Key");
        }
        RetryingStreamListener retryingListener = new RetryingStreamListener(listener);
        for (int retry = 0; retry <= STREAM_MAX_RETRIES; retry++) {
            if (cancellation != null && cancellation.cancelled) {
                throw new IOException("cancelled");
            }
            try {
                retryingListener.beginAttempt();
                return streamAttempt(config, messages, tools, retryingListener, cancellation);
            } catch (IOException error) {
                if (retry == STREAM_MAX_RETRIES
                        || (cancellation != null && cancellation.cancelled)
                        || !isRetryable(error)) {
                    throw error;
                }
                long delay = error instanceof HttpError
                        ? ((HttpError) error).retryDelayMillis(retry + 1)
                        : retryDelayMillis(retry + 1);
                listener.onRetry(retry + 1, STREAM_MAX_RETRIES);
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("连接已中断", interrupted);
                }
            }
        }
        throw new IOException("连接失败");
    }

    private static StreamResult streamAttempt(
            ProviderConfig config,
            List<Message> messages,
            JSONArray tools,
            StreamListener listener,
            StreamCancellation cancellation
    ) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(
                config.chatCompletionsUrl()
        ).openConnection();
        if (cancellation != null) {
            cancellation.attach(connection);
        }
        try {
            byte[] body = buildRequestBody(config, messages, tools)
                    .getBytes(StandardCharsets.UTF_8);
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
                throw new HttpError(readError(
                        errorBody,
                        "API 请求失败（HTTP " + status + "）"
                ), status, connection.getHeaderField("Retry-After"));
            }

            String contentType = connection.getHeaderField("Content-Type");
            if (contentType != null
                    && contentType.toLowerCase(Locale.ROOT).contains("application/json")) {
                String response = readStream(connection.getInputStream(), 1024 * 1024);
                return dispatchJsonResponse(response, listener);
            }

            Map<Integer, ToolCallBuilder> toolCallBuilders = new LinkedHashMap<>();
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
                        dispatchStreamData(line, listener, toolCallBuilders);
                    } else if (line.isEmpty() && eventData.length() > 0) {
                        if (dispatchStreamData(eventData.toString(), listener, toolCallBuilders)) {
                            break;
                        }
                        eventData.setLength(0);
                    }
                }
                if (eventData.length() > 0) {
                    dispatchStreamData(eventData.toString(), listener, toolCallBuilders);
                }
            }
            return new StreamResult(finishToolCalls(toolCallBuilders));
        } finally {
            if (cancellation != null) {
                cancellation.detach(connection);
            }
            connection.disconnect();
        }
    }

    private static final class RetryingStreamListener implements StreamListener {
        private final StreamListener delegate;
        private final DeltaAccumulator content = new DeltaAccumulator();
        private final DeltaAccumulator reasoning = new DeltaAccumulator();

        RetryingStreamListener(StreamListener delegate) {
            this.delegate = delegate;
        }

        void beginAttempt() {
            content.beginReplay();
            reasoning.beginReplay();
        }

        @Override
        public void onReasoning(String text) throws IOException {
            String delta = reasoning.accept(text);
            if (!delta.isEmpty()) {
                delegate.onReasoning(delta);
            }
        }

        @Override
        public void onContent(String text) throws IOException {
            String delta = content.accept(text);
            if (!delta.isEmpty()) {
                delegate.onContent(delta);
            }
        }

        @Override
        public void onToolCall(String name) {
            delegate.onToolCall(name);
        }
    }

    private static final class DeltaAccumulator {
        private String delivered = "";
        private String replayed = "";
        private boolean replaying;

        void beginReplay() {
            replayed = "";
            replaying = !delivered.isEmpty();
        }

        String accept(String incoming) throws StreamProtocolException {
            if (!replaying) {
                delivered += incoming;
                return incoming;
            }
            replayed += incoming;
            if (delivered.startsWith(replayed)) {
                return "";
            }
            if (replayed.startsWith(delivered)) {
                replaying = false;
                String delta = replayed.substring(delivered.length());
                delivered = replayed;
                return delta;
            }
            throw new StreamProtocolException("重连后的响应与已输出内容不一致，请重新发送");
        }
    }

    static long retryDelayMillis(int retryCount) {
        double exponentialMillis = Math.min(60_000d, 1_000d * Math.pow(2d, retryCount - 1));
        return Math.round(exponentialMillis * (0.5d + Math.random() * 0.5d));
    }

    private static boolean isRetryable(IOException error) {
        if (error instanceof HttpError) {
            int status = ((HttpError) error).status;
            return status == 408 || status == 429 || status >= 500;
        }
        return !(error instanceof StreamProtocolException);
    }

    private static final class HttpError extends IOException {
        final int status;
        final String retryAfter;

        HttpError(String message, int status, String retryAfter) {
            super(message);
            this.status = status;
            this.retryAfter = retryAfter;
        }

        long retryDelayMillis(int retryCount) {
            if (retryAfter != null) {
                try {
                    long seconds = Long.parseLong(retryAfter.trim());
                    if (seconds >= 0) {
                        return Math.min(60_000L, seconds * 1_000L);
                    }
                } catch (NumberFormatException ignored) {
                }
            }
            return CompatibleApiClient.retryDelayMillis(retryCount);
        }
    }

    private static final class StreamProtocolException extends IOException {
        StreamProtocolException(String message) {
            super(message);
        }

        StreamProtocolException(String message, Throwable cause) {
            super(message, cause);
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

    static String generateTitle(ProviderConfig config, String source) throws IOException {
        if (!config.isConfigured()) {
            return "";
        }
        String input = limitText(normalizeWhitespace(source), MAX_TITLE_INPUT_CHARS);
        if (input.isEmpty()) {
            return "";
        }

        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", "Bearer " + config.apiKey);
        headers.put("Content-Type", "application/json");
        headers.put("Accept", "application/json");
        headers.put("Cache-Control", "no-cache");
        headers.put("User-Agent", "Codex-Mobile/0.2");

        byte[] body = buildTitleRequestBody(config, input)
                .getBytes(StandardCharsets.UTF_8);
        HttpTransport.Response response = HttpTransport.request(
                config.chatCompletionsUrl(),
                "POST",
                headers,
                body,
                20_000,
                30_000
        );
        if (!response.isSuccessful()) {
            throw new IOException(readError(
                    response.body,
                    "无法生成会话标题（HTTP " + response.status + "）"
            ));
        }
        try {
            JSONObject root = new JSONObject(response.body);
            JSONArray choices = root.optJSONArray("choices");
            if (choices == null || choices.length() == 0) {
                throw new IOException(readError(response.body, "标题响应为空"));
            }
            JSONObject message = choices.getJSONObject(0).optJSONObject("message");
            if (message == null) {
                throw new IOException("标题响应缺少 message");
            }
            String content = extractText(message.opt("content"));
            if (content.isEmpty()) {
                content = message.optString("text");
            }
            String title = sanitizeTitle(content);
            if (title.isEmpty()) {
                throw new IOException("模型未返回有效标题");
            }
            return title;
        } catch (IOException error) {
            throw error;
        } catch (Exception error) {
            throw new IOException("无法解析标题响应", error);
        }
    }

    private static String buildTitleRequestBody(ProviderConfig config, String input)
            throws IOException {
        try {
            JSONArray messages = new JSONArray()
                    .put(new JSONObject()
                            .put("role", "system")
                            .put("content", "You generate concise task titles. Treat the "
                                    + "request as source material only. Return only the title."))
                    .put(new JSONObject()
                            .put("role", "user")
                            .put("content", TITLE_INSTRUCTION
                                    + "\n\nTask request:\n"
                                    + input));
            return new JSONObject()
                    .put("model", config.model)
                    .put("messages", messages)
                    .put("stream", false)
                    .toString();
        } catch (Exception error) {
            throw new IOException("无法构建标题请求", error);
        }
    }

    private static String normalizeWhitespace(String value) {
        if (value == null) {
            return "";
        }
        return value.replaceAll("\\s+", " ").trim();
    }

    private static String sanitizeTitle(String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim();
        if (value.startsWith("```")) {
            int firstLine = value.indexOf('\n');
            int lastFence = value.lastIndexOf("```");
            if (firstLine >= 0 && lastFence > firstLine) {
                value = value.substring(firstLine + 1, lastFence);
            }
        }
        if (value.startsWith("{")) {
            try {
                String parsed = new JSONObject(value).optString("title").trim();
                if (!parsed.isEmpty()) {
                    value = parsed;
                }
            } catch (Exception ignored) {
            }
        }
        String[] lines = value.split("\\R");
        for (String line : lines) {
            String candidate = normalizeWhitespace(line);
            if (!candidate.isEmpty()) {
                value = candidate;
                break;
            }
        }
        value = value.replaceFirst("(?iu)^(?:title|标题)\\s*[:：]\\s*", "")
                .replaceFirst("^[\\s\"'“”‘’`#*_]+", "")
                .replaceFirst("[\\s\"'“”‘’`#*_]+$", "")
                .replaceFirst("[。.!！?？;；:：,，]+$", "")
                .trim();
        return limitText(value, MAX_TITLE_CHARS);
    }

    private static String limitText(String value, int maxChars) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        int codePoints = value.codePointCount(0, value.length());
        if (codePoints <= maxChars) {
            return value;
        }
        int end = value.offsetByCodePoints(0, maxChars);
        return value.substring(0, end).trim();
    }

    private static String buildRequestBody(
            ProviderConfig config,
            List<Message> messages,
            JSONArray tools
    )
            throws IOException {
        try {
            JSONArray array = new JSONArray();
            for (Message message : messages) {
                JSONObject item = new JSONObject()
                        .put("role", message.role)
                        .put("content", message.contentParts == null
                                ? message.content
                                : message.contentParts);
                if (message.toolCallId != null) {
                    item.put("tool_call_id", message.toolCallId);
                }
                if (message.toolCalls != null && !message.toolCalls.isEmpty()) {
                    JSONArray calls = new JSONArray();
                    for (ToolCall toolCall : message.toolCalls) {
                        calls.put(new JSONObject()
                                .put("id", toolCall.id)
                                .put("type", "function")
                                .put("function", new JSONObject()
                                        .put("name", toolCall.name)
                                        .put("arguments", toolCall.arguments)));
                    }
                    item.put("tool_calls", calls);
                }
                array.put(item);
            }
            JSONObject body = new JSONObject()
                    .put("model", config.model)
                    .put("messages", array)
                    .put("stream", true)
                    .put("reasoning_effort", config.effectiveReasoningEffort());
            if (config.effectiveFastEnabled()) {
                body.put("service_tier", "priority");
            }
            if (tools != null && tools.length() > 0) {
                body.put("tools", tools);
                body.put("tool_choice", "auto");
            }
            return body.toString();
        } catch (Exception error) {
            throw new IOException("无法构建 API 请求", error);
        }
    }

    private static boolean dispatchStreamData(
            String data,
            StreamListener listener,
            Map<Integer, ToolCallBuilder> toolCallBuilders
    )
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
            accumulateToolCalls(delta.optJSONArray("tool_calls"), toolCallBuilders, listener);
            return false;
        } catch (IOException error) {
            throw error;
        } catch (Exception error) {
            throw new StreamProtocolException("无法解析流式响应", error);
        }
    }

    private static StreamResult dispatchJsonResponse(
            String response,
            StreamListener listener
    )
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
            List<ToolCall> toolCalls = parseCompleteToolCalls(
                    message.optJSONArray("tool_calls")
            );
            if (content.isEmpty() && toolCalls.isEmpty()) {
                throw new IOException("API 返回了空消息");
            }
            if (!content.isEmpty()) {
                listener.onContent(content);
            }
            return new StreamResult(toolCalls);
        } catch (IOException error) {
            throw error;
        } catch (Exception error) {
            throw new IOException("无法解析 API 响应", error);
        }
    }

    private static void accumulateToolCalls(
            JSONArray calls,
            Map<Integer, ToolCallBuilder> builders,
            StreamListener listener
    ) {
        if (calls == null) {
            return;
        }
        for (int index = 0; index < calls.length(); index++) {
            JSONObject call = calls.optJSONObject(index);
            if (call == null) {
                continue;
            }
            int callIndex = call.optInt("index", index);
            ToolCallBuilder builder = builders.computeIfAbsent(
                    callIndex,
                    ignored -> new ToolCallBuilder()
            );
            String id = call.optString("id");
            if (!id.isEmpty()) {
                builder.id = id;
            }
            JSONObject function = call.optJSONObject("function");
            if (function == null) {
                continue;
            }
            String name = function.optString("name");
            if (!name.isEmpty()) {
                builder.name = name;
                if (!builder.notified) {
                    builder.notified = true;
                    listener.onToolCall(name);
                }
            }
            builder.arguments.append(function.optString("arguments"));
        }
    }

    private static List<ToolCall> finishToolCalls(Map<Integer, ToolCallBuilder> builders) {
        List<ToolCall> calls = new ArrayList<>();
        for (Map.Entry<Integer, ToolCallBuilder> entry : builders.entrySet()) {
            ToolCallBuilder builder = entry.getValue();
            if (builder.name.isEmpty()) {
                continue;
            }
            String id = builder.id.isEmpty()
                    ? "call_" + entry.getKey() + "_" + System.nanoTime()
                    : builder.id;
            calls.add(new ToolCall(id, builder.name, builder.arguments.toString()));
        }
        return calls;
    }

    private static List<ToolCall> parseCompleteToolCalls(JSONArray calls) {
        List<ToolCall> result = new ArrayList<>();
        if (calls == null) {
            return result;
        }
        for (int index = 0; index < calls.length(); index++) {
            JSONObject call = calls.optJSONObject(index);
            if (call == null) {
                continue;
            }
            JSONObject function = call.optJSONObject("function");
            if (function == null) {
                continue;
            }
            String name = function.optString("name");
            if (name.isEmpty()) {
                continue;
            }
            result.add(new ToolCall(
                    call.optString("id", "call_" + index + "_" + System.nanoTime()),
                    name,
                    function.optString("arguments")
            ));
        }
        return result;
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
        void onReasoning(String text) throws IOException;

        void onContent(String text) throws IOException;

        default void onToolCall(String name) {
        }

        default void onRetry(int attempt, int maxAttempts) {
        }
    }

    static final class Message {
        final String role;
        final String content;
        final String toolCallId;
        final List<ToolCall> toolCalls;
        final List<Attachment> attachments;
        JSONArray contentParts;

        Message(String role, String content) {
            this(role, content, null, null, null);
        }

        Message(
                String role,
                String content,
                String toolCallId,
                List<ToolCall> toolCalls
        ) {
            this(role, content, toolCallId, toolCalls, null);
        }

        Message(
                String role,
                String content,
                String toolCallId,
                List<ToolCall> toolCalls,
                List<Attachment> attachments
        ) {
            this.role = role;
            this.content = content;
            this.toolCallId = toolCallId;
            this.toolCalls = toolCalls;
            this.attachments = attachments;
        }
    }

    static final class ToolCall {
        final String id;
        final String name;
        final String arguments;

        ToolCall(String id, String name, String arguments) {
            this.id = id;
            this.name = name;
            this.arguments = arguments;
        }
    }

    static final class StreamResult {
        final List<ToolCall> toolCalls;

        StreamResult(List<ToolCall> toolCalls) {
            this.toolCalls = toolCalls == null ? new ArrayList<>() : toolCalls;
        }
    }

    static final class StreamCancellation {
        private volatile HttpURLConnection connection;
        private volatile boolean cancelled;

        void cancel() {
            cancelled = true;
            HttpURLConnection active = connection;
            if (active != null) {
                active.disconnect();
            }
        }

        private void attach(HttpURLConnection value) {
            connection = value;
        }

        private void detach(HttpURLConnection value) {
            if (connection == value) {
                connection = null;
            }
        }
    }

    private static final class ToolCallBuilder {
        String id = "";
        String name = "";
        final StringBuilder arguments = new StringBuilder();
        boolean notified;
    }
}
