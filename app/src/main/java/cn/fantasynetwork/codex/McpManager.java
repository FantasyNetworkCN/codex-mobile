package cn.fantasynetwork.codex;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class McpManager {
    private McpManager() {
    }

    static ToolSet discover(Context context) {
        ToolSet result = new ToolSet();
        for (McpServerConfig server : McpServerConfig.load(context)) {
            if (!server.enabled || !server.isValid()) {
                continue;
            }
            try {
                McpClient.Discovery discovery = McpClient.discover(server);
                if (!discovery.instructions.isEmpty()) {
                    result.instructions.add(server.name + ": " + discovery.instructions);
                }
                for (int index = 0; index < discovery.tools.length(); index++) {
                    JSONObject tool = discovery.tools.optJSONObject(index);
                    if (tool == null) {
                        continue;
                    }
                    String originalName = tool.optString("name");
                    String exposedName = exposedName(server, originalName, result.bindings);
                    JSONObject schema = tool.optJSONObject("inputSchema");
                    JSONObject definition = new JSONObject()
                            .put("type", "function")
                            .put("function", new JSONObject()
                                    .put("name", exposedName)
                                    .put("description", tool.optString(
                                            "description",
                                            "MCP tool from " + server.name
                                    ))
                                    .put("parameters", schema == null
                                            ? new JSONObject()
                                                    .put("type", "object")
                                                    .put("properties", new JSONObject())
                                            : schema));
                    result.definitions.put(exposedName, definition);
                    JSONObject annotations = tool.optJSONObject("annotations");
                    boolean readOnly = annotations != null
                            && annotations.optBoolean("readOnlyHint", false);
                    result.bindings.put(
                            exposedName,
                            new Binding(
                                    server,
                                    originalName,
                                    !readOnly || server.requiresApproval(originalName)
                            )
                    );
                    if (readOnly) {
                        result.readOnlyNames.add(exposedName);
                    }
                }
            } catch (Exception error) {
                result.errors.add(server.name + "：" + message(error));
            }
        }
        return result;
    }

    static String call(Context context, String exposedName, String arguments) {
        for (McpServerConfig server : McpServerConfig.load(context)) {
            if (!server.enabled) {
                continue;
            }
            try {
                McpClient.Discovery discovery = McpClient.discover(server);
                for (int index = 0; index < discovery.tools.length(); index++) {
                    JSONObject tool = discovery.tools.optJSONObject(index);
                    if (tool == null) {
                        continue;
                    }
                    String original = tool.optString("name");
                    if (exposedName.equals(exposedName(server, original, null))) {
                        JSONObject params = arguments == null || arguments.isEmpty()
                                ? new JSONObject()
                                : new JSONObject(arguments);
                        return McpClient.call(server, original, params);
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return ProjectSandbox.denied("MCP 工具不可用：" + exposedName);
    }

    static boolean isMcpTool(String name) {
        return name != null && name.startsWith("mcp__");
    }

    static boolean requiresApproval(Context context, String exposedName) {
        for (McpServerConfig server : McpServerConfig.load(context)) {
            if (!server.enabled) {
                continue;
            }
            try {
                McpClient.Discovery discovery = McpClient.discover(server);
                for (int index = 0; index < discovery.tools.length(); index++) {
                    JSONObject tool = discovery.tools.optJSONObject(index);
                    if (tool == null) {
                        continue;
                    }
                    String original = tool.optString("name");
                    if (exposedName.equals(exposedName(server, original, null))) {
                        JSONObject annotations = tool.optJSONObject("annotations");
                        boolean readOnly = annotations != null
                                && annotations.optBoolean("readOnlyHint", false);
                        return !readOnly || server.requiresApproval(original);
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return true;
    }

    static String instructions(ToolSet tools) {
        if (tools.instructions.isEmpty()) {
            return "";
        }
        return "<mcp_server_instructions>\n"
                + String.join("\n", tools.instructions)
                + "\n</mcp_server_instructions>";
    }

    private static String exposedName(
            McpServerConfig server,
            String toolName,
            Map<String, Binding> bindings
    ) {
        String base = "mcp__" + server.slug() + "__"
                + toolName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]+", "_");
        if (base.length() > 64) {
            base = base.substring(0, 64);
        }
        if (bindings == null || !bindings.containsKey(base)) {
            return base;
        }
        int suffix = 2;
        String prefix = base.length() > 60 ? base.substring(0, 60) : base;
        while (bindings.containsKey(prefix + "_" + suffix)) {
            suffix++;
        }
        return prefix + "_" + suffix;
    }

    private static String message(Exception error) {
        return error.getMessage() == null ? "连接失败" : error.getMessage();
    }

    static final class ToolSet {
        final Map<String, JSONObject> definitions = new LinkedHashMap<>();
        final Map<String, Binding> bindings = new LinkedHashMap<>();
        final List<String> readOnlyNames = new ArrayList<>();
        final List<String> instructions = new ArrayList<>();
        final List<String> errors = new ArrayList<>();

        JSONArray definitionsJson() {
            JSONArray result = new JSONArray();
            for (JSONObject definition : definitions.values()) {
                result.put(definition);
            }
            return result;
        }
    }

    static final class Binding {
        final McpServerConfig server;
        final String toolName;
        final boolean requiresApproval;

        Binding(McpServerConfig server, String toolName, boolean requiresApproval) {
            this.server = server;
            this.toolName = toolName;
            this.requiresApproval = requiresApproval;
        }
    }
}
