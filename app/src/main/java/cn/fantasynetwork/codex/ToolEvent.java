package cn.fantasynetwork.codex;

import org.json.JSONArray;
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

    JSONArray fileChanges() {
        if (!"apply_patch".equals(name)) {
            return null;
        }
        try {
            JSONArray changes = new JSONObject(output).optJSONArray("changes");
            return changes == null || changes.length() == 0 ? null : changes;
        } catch (Exception ignored) {
            return null;
        }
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

    String displaySummary() {
        String path = path();
        if (!path.isEmpty()) {
            String action = isWriteOperation()
                    ? "已编辑"
                    : isReadOperation() ? "已读取" : "已处理";
            return oneLine(action + " " + path);
        }
        if (isCommand()) {
            return oneLine((success ? "已运行 " : "命令执行失败 ") + command());
        }
        return summary();
    }

    private String path() {
        try {
            JSONObject arguments = new JSONObject(this.arguments);
            String value = firstNonEmpty(
                    arguments.optString("path"),
                    arguments.optString("file_path"),
                    arguments.optString("target_path"),
                    arguments.optString("directory")
            );
            if (!value.isEmpty()) {
                return value;
            }
            if ("apply_patch".equals(name)) {
                String patch = arguments.optString("patch");
                for (String line : patch.split("\\R")) {
                    if (line.startsWith("*** Update File: ")
                            || line.startsWith("*** Add File: ")
                            || line.startsWith("*** Delete File: ")) {
                        return line.substring(line.indexOf(": ") + 2).trim();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private boolean isWriteOperation() {
        return "write_file".equals(name)
                || "apply_patch".equals(name)
                || "move_file".equals(name)
                || "make_directory".equals(name);
    }

    private boolean isReadOperation() {
        return name.startsWith("read_") || name.startsWith("list_")
                || "view_image".equals(name);
    }

    private static String firstNonEmpty(String... values) {
        for (String value : values) {
            if (value != null && !value.isEmpty()) {
                return value;
            }
        }
        return "";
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
