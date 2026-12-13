package cn.fantasynetwork.codex;

import org.json.JSONObject;

final class ToolEvent {
    final String name;
    final String arguments;
    final String output;
    final boolean success;
    final long elapsedMs;
    final int contentOffset;

    ToolEvent(
            String name,
            String arguments,
            String output,
            boolean success,
            long elapsedMs,
            int contentOffset
    ) {
        this.name = name == null ? "" : name;
        this.arguments = arguments == null ? "" : arguments;
        this.output = output == null ? "" : output;
        this.success = success;
        this.elapsedMs = Math.max(0L, elapsedMs);
        this.contentOffset = Math.max(0, contentOffset);
    }

    boolean isCommand() {
        return "exec_command".equals(name)
                || "write_stdin".equals(name)
                || "close_session".equals(name);
    }

    boolean isPlan() {
        return "update_plan".equals(name);
    }

    String command() {
        try {
            return new JSONObject(arguments).optString("command");
        } catch (Exception ignored) {
            return "";
        }
    }

    String outputText() {
        try {
            JSONObject json = new JSONObject(output);
            String text = json.optString("output");
            if (!text.isEmpty()) {
                return text;
            }
            text = json.optString("error");
            if (!text.isEmpty()) {
                return text;
            }
        } catch (Exception ignored) {
        }
        return output;
    }

    String summary() {
        String command = command();
        if (!command.isEmpty()) {
            return oneLine(command);
        }
        String text = outputText();
        if (!text.isEmpty()) {
            return oneLine(text);
        }
        return name;
    }

    JSONObject toJson() {
        try {
            return new JSONObject()
                    .put("name", name)
                    .put("arguments", arguments)
                    .put("output", output)
                    .put("success", success)
                    .put("elapsed_ms", elapsedMs)
                    .put("content_offset", contentOffset);
        } catch (Exception ignored) {
            return new JSONObject();
        }
    }

    static ToolEvent fromJson(JSONObject json) {
        if (json == null) {
            return null;
        }
        String name = json.optString("name");
        if (name.isEmpty()) {
            return null;
        }
        return new ToolEvent(
                name,
                json.optString("arguments"),
                json.optString("output"),
                json.optBoolean("success"),
                json.optLong("elapsed_ms"),
                json.optInt("content_offset")
        );
    }

    static boolean successFromOutput(String output) {
        try {
            JSONObject json = new JSONObject(output);
            if (json.has("ok")) {
                return json.optBoolean("ok");
            }
            if (json.has("cancelled")) {
                return !json.optBoolean("cancelled");
            }
        } catch (Exception ignored) {
        }
        return true;
    }

    private static String oneLine(String value) {
        String normalized = value == null
                ? ""
                : value.replaceAll("\\s+", " ").trim();
        if (normalized.length() <= 120) {
            return normalized;
        }
        return normalized.substring(0, 120).trim() + "…";
    }
}
