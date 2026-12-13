package cn.fantasynetwork.codex;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ProjectSandbox {
    private static final String PREFS = "codex_agent_sandbox";
    private static final String KEY_MODE = "mode";
    private static final int MAX_LIST_ENTRIES = 200;
    private static final int MAX_READ_BYTES = 256 * 1024;
    private static final int MAX_WRITE_BYTES = 512 * 1024;
    private static final int MAX_SEARCH_FILES = 300;
    private static final int MAX_SEARCH_RESULTS = 50;
    private static final int MAX_EXEC_OUTPUT_CHARS = 64 * 1024;

    enum Mode {
        REQUEST_APPROVAL,
        APPROVE_FOR_ME,
        FULL_ACCESS
    }

    private ProjectSandbox() {
    }

    static Mode loadMode(Context context) {
        String value = null;
        try {
            String stored = SettingsFileStore.read(context, SettingsFileStore.PERMISSIONS);
            if (stored != null) {
                value = new JSONObject(stored).optString("mode");
            }
        } catch (Exception ignored) {
        }
        if (value == null) {
            value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_MODE, Mode.REQUEST_APPROVAL.name());
            try {
                SettingsFileStore.write(
                        context,
                        SettingsFileStore.PERMISSIONS,
                        new JSONObject().put("mode", value).toString()
                );
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                        .edit().clear().apply();
            } catch (Exception ignored) {
            }
        }
        try {
            return Mode.valueOf(value);
        } catch (Exception ignored) {
            return Mode.REQUEST_APPROVAL;
        }
    }

    static void saveMode(Context context, Mode mode) {
        try {
            SettingsFileStore.write(
                    context,
                    SettingsFileStore.PERMISSIONS,
                    new JSONObject().put("mode", mode.name()).toString()
            );
        } catch (Exception ignored) {
        }
    }

    static boolean requiresApproval(Mode mode, String toolName) {
        if (mode == Mode.FULL_ACCESS
                || "request_user_input".equals(toolName)
                || "update_plan".equals(toolName)
                || "update_goal".equals(toolName)
                || "settings_list".equals(toolName)
                || "settings_read".equals(toolName)
                || "multi_tool_use_parallel".equals(toolName)
                || "list_files".equals(toolName)
                || "read_file".equals(toolName)
                || "search_files".equals(toolName)
                || "view_image".equals(toolName)
                || "write_stdin".equals(toolName)
                || "close_session".equals(toolName)) {
            return false;
        }
        if ("delete_file".equals(toolName)) {
            return true;
        }
        if ("settings_write".equals(toolName)) {
            return true;
        }
        if ("move_file".equals(toolName)) {
            return true;
        }
        if (mode == Mode.APPROVE_FOR_ME) {
            return false;
        }
        if ("write_file".equals(toolName)
                || "apply_patch".equals(toolName)
                || "make_directory".equals(toolName)
                || "exec_command".equals(toolName)
                || "web_search".equals(toolName)
                || "fetch_url".equals(toolName)) {
            return mode == Mode.REQUEST_APPROVAL;
        }
        return false;
    }

    static JSONArray toolDefinitions(boolean hasProject) {
        try {
            JSONArray tools = new JSONArray();
            tools.put(functionTool(
                    "settings_list",
                    "List the app's file-backed settings. Secrets are never stored in these files.",
                    objectSchema(new JSONObject(), new JSONArray())
            ));
            tools.put(functionTool(
                    "settings_read",
                    "Read a file-backed app setting such as provider.json, mcp.json, project.json, "
                            + "or permissions.json.",
                    objectSchema(
                            new JSONObject().put("file", stringProperty("Setting file name.")),
                            new JSONArray().put("file")
                    )
            ));
            tools.put(functionTool(
                    "settings_write",
                    "Replace a file-backed app setting with valid JSON. Never write credentials "
                            + "or tokens; use the app settings screen for secrets.",
                    objectSchema(
                            new JSONObject()
                                    .put("file", stringProperty("Setting file name."))
                                    .put("content", stringProperty("Complete JSON content.")),
                            new JSONArray().put("file").put("content")
                    )
            ));
            if (hasProject) {
                tools.put(functionTool(
                        "list_files",
                        "List files and directories in the selected project. Paths are "
                                + "relative to the project root.",
                        objectSchema(
                                new JSONObject().put("path", stringProperty(
                                        "Relative directory path. Defaults to the project root."
                                )),
                                new JSONArray()
                        )
                ));
                tools.put(functionTool(
                        "read_file",
                        "Read a UTF-8 text file from the selected project.",
                        objectSchema(
                                new JSONObject()
                                        .put("path", stringProperty("Relative file path."))
                                        .put("max_bytes", integerProperty(
                                                "Maximum bytes to read.",
                                                1024,
                                                MAX_READ_BYTES
                                        )),
                                new JSONArray().put("path")
                        )
                ));
                tools.put(functionTool(
                        "write_file",
                        "Create or replace a UTF-8 text file inside the selected project.",
                        objectSchema(
                                new JSONObject()
                                        .put("path", stringProperty("Relative file path."))
                                        .put("content", stringProperty("Complete file content.")),
                                new JSONArray().put("path").put("content")
                        )
                ));
                tools.put(functionTool(
                        "apply_patch",
                        "Apply a Codex-style patch to one or more project files. Supports "
                                + "*** Add File, *** Update File, *** Move to, and "
                                + "*** Delete File operations.",
                        objectSchema(
                                new JSONObject().put("patch", stringProperty(
                                        "A patch beginning with *** Begin Patch and ending "
                                                + "with *** End Patch."
                                )),
                                new JSONArray().put("patch")
                        )
                ));
                tools.put(functionTool(
                        "delete_file",
                        "Delete a file or directory inside the selected project.",
                        objectSchema(
                                new JSONObject().put("path", stringProperty(
                                        "Relative path to delete."
                                )),
                                new JSONArray().put("path")
                        )
                ));
                tools.put(functionTool(
                        "move_file",
                        "Move or rename a UTF-8 text file inside the selected project.",
                        objectSchema(
                                new JSONObject()
                                        .put("source_path", stringProperty("Current relative path."))
                                        .put("destination_path", stringProperty("New relative path.")),
                                new JSONArray().put("source_path").put("destination_path")
                        )
                ));
                tools.put(functionTool(
                        "make_directory",
                        "Create a directory, including missing parent directories, inside "
                                + "the selected project.",
                        objectSchema(
                                new JSONObject().put("path", stringProperty(
                                        "Relative directory path."
                                )),
                                new JSONArray().put("path")
                        )
                ));
                tools.put(functionTool(
                        "search_files",
                        "Search UTF-8 text files in the selected project with a regular "
                                + "expression.",
                        objectSchema(
                                new JSONObject()
                                        .put("query", stringProperty("Regular expression."))
                                        .put("path", stringProperty(
                                                "Relative directory to search. Defaults to root."
                                        ))
                                        .put("max_results", integerProperty(
                                                "Maximum matches to return.",
                                                1,
                                                MAX_SEARCH_RESULTS
                                        )),
                                new JSONArray().put("query")
                        )
                ));
                tools.put(functionTool(
                        "view_image",
                        "Inspect metadata for an image in the selected project.",
                        objectSchema(
                                new JSONObject()
                                        .put("path", stringProperty("Relative image path."))
                                        .put("include_data", new JSONObject()
                                                .put("type", "boolean")
                                                .put("default", false)
                                                .put("description", "Include a bounded base64 "
                                                        + "data URL in the tool result.")),
                                new JSONArray().put("path")
                        )
                ));
            }
            tools.put(functionTool(
                    "exec_command",
                    "Run a shell command in the Android app-private scratch directory. If it "
                            + "outlives the yield window, continue it with write_stdin. This shell "
                            + "cannot access the SAF-backed project.",
                    objectSchema(
                            new JSONObject()
                                    .put("command", stringProperty("Shell command to run."))
                                    .put("workdir", stringProperty(
                                            "Optional relative directory inside the app scratch space."
                                    ))
                                    .put("yield_time_ms", integerProperty(
                                            "Maximum execution time in milliseconds.",
                                            1000,
                                            30_000
                                    ))
                                    .put("max_output_chars", integerProperty(
                                            "Maximum output characters.",
                                            1024,
                                            MAX_EXEC_OUTPUT_CHARS
                                    )),
                            new JSONArray().put("command")
                    )
            ));
            tools.put(functionTool(
                    "write_stdin",
                    "Write input to a running exec_command session and return new output. Send an "
                            + "empty string to poll without writing.",
                    objectSchema(
                            new JSONObject()
                                    .put("session_id", stringProperty(
                                            "Session id returned by exec_command."
                                    ))
                                    .put("chars", stringProperty(
                                            "Characters to send. Use an empty string to poll."
                                    ))
                                    .put("yield_time_ms", integerProperty(
                                            "How long to wait for output.",
                                            0,
                                            30_000
                                    ))
                                    .put("max_output_chars", integerProperty(
                                            "Maximum new output characters.",
                                            1024,
                                            MAX_EXEC_OUTPUT_CHARS
                                    )),
                            new JSONArray().put("session_id")
                    )
            ));
            tools.put(functionTool(
                    "close_session",
                    "Terminate an exec_command session and return any remaining output.",
                    objectSchema(
                            new JSONObject().put("session_id", stringProperty(
                                    "Session id returned by exec_command."
                            )),
                            new JSONArray().put("session_id")
                    )
            ));
            tools.put(functionTool(
                    "web_search",
                    "Search the web and return titles, URLs, and snippets.",
                    objectSchema(
                            new JSONObject()
                                    .put("query", stringProperty("Search query."))
                                    .put("count", integerProperty(
                                            "Number of results.",
                                            1,
                                            10
                                    )),
                            new JSONArray().put("query")
                    )
            ));
            tools.put(functionTool(
                    "fetch_url",
                    "Fetch an HTTPS URL and return bounded text content.",
                    objectSchema(
                            new JSONObject()
                                    .put("url", stringProperty("HTTPS URL."))
                                    .put("max_chars", integerProperty(
                                            "Maximum text characters.",
                                            1024,
                                            512 * 1024
                                    )),
                            new JSONArray().put("url")
                    )
            ));
            tools.put(functionTool(
                    "update_plan",
                    "Update the user-visible task plan. Keep exactly one step in_progress "
                            + "while working and mark steps completed as they finish.",
                    objectSchema(
                            new JSONObject()
                                    .put("explanation", stringProperty(
                                            "Optional short explanation of the plan change."
                                    ))
                                    .put("plan", new JSONObject()
                                            .put("type", "array")
                                            .put("items", new JSONObject()
                                                    .put("type", "object")
                                                    .put("properties", new JSONObject()
                                                            .put("step", stringProperty(
                                                                    "Task step."
                                                            ))
                                                            .put("status", new JSONObject()
                                                                    .put("type", "string")
                                                                    .put("enum", new JSONArray()
                                                                            .put("pending")
                                                                            .put("in_progress")
                                                                            .put("completed"))))
                                                    .put("required", new JSONArray()
                                                            .put("step")
                                                            .put("status"))
                                                    .put("additionalProperties", false))),
                            new JSONArray().put("plan")
                    )
            ));
            tools.put(functionTool(
                    "request_user_input",
                    "Ask the user a blocking question with optional choices. Use only when "
                            + "the answer materially changes the work.",
                    objectSchema(
                            new JSONObject().put("questions", new JSONObject()
                                    .put("type", "array")
                                    .put("minItems", 1)
                                    .put("items", new JSONObject()
                                            .put("type", "object")
                                            .put("properties", new JSONObject()
                                                    .put("id", stringProperty("Stable question id."))
                                                    .put("header", stringProperty("Short header."))
                                                    .put("question", stringProperty(
                                                            "Question text."
                                                    ))
                                                    .put("isOther", new JSONObject()
                                                            .put("type", "boolean")
                                                            .put("default", false))
                                                    .put("isSecret", new JSONObject()
                                                            .put("type", "boolean")
                                                            .put("default", false))
                                                    .put("options", new JSONObject()
                                                            .put("type", "array")
                                                            .put("items", new JSONObject()
                                                                    .put("type", "object")
                                                                    .put("properties", new JSONObject()
                                                                            .put("label", stringProperty(
                                                                                    "Choice label."
                                                                            ))
                                                                            .put("description", stringProperty(
                                                                                    "Choice description."
                                                                            )))
                                                                    .put("required", new JSONArray()
                                                                            .put("label")
                                                                            .put("description"))
                                                                    .put("additionalProperties", false))))
                                            .put("required", new JSONArray()
                                                    .put("id")
                                                    .put("header")
                                                    .put("question"))
                                            .put("additionalProperties", false))),
                            new JSONArray().put("questions")
                    )
            ));
            tools.put(functionTool(
                    "multi_tool_use_parallel",
                    "Run multiple independent read-only tools in parallel. Do not use this "
                            + "wrapper for edits, commands, approvals, or user input.",
                    objectSchema(
                            new JSONObject().put("tool_uses", new JSONObject()
                                    .put("type", "array")
                                    .put("minItems", 2)
                                    .put("items", new JSONObject()
                                            .put("type", "object")
                                            .put("properties", new JSONObject()
                                                    .put("recipient_name", stringProperty(
                                                            "Tool name, optionally prefixed with functions."
                                                    ))
                                                    .put("parameters", new JSONObject()
                                                            .put("type", "object")
                                                            .put("additionalProperties", true)))
                                            .put("required", new JSONArray()
                                                    .put("recipient_name")
                                                    .put("parameters"))
                                            .put("additionalProperties", false))),
                            new JSONArray().put("tool_uses")
                    )
            ));
            return tools;
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    static JSONArray toolDefinitions(
            boolean hasProject,
            boolean planMode,
            boolean goalMode
    ) {
        JSONArray tools = toolDefinitions(hasProject);
        if (goalMode) {
            try {
                tools.put(functionTool(
                        "update_goal",
                        "Update the status of the saved thread goal. Use complete when the "
                                + "objective is achieved, blocked when external input is required, "
                                + "or paused when work should stop temporarily.",
                        objectSchema(
                                new JSONObject()
                                        .put("status", new JSONObject()
                                                .put("type", "string")
                                                .put("enum", new JSONArray()
                                                        .put("active")
                                                        .put("complete")
                                                        .put("blocked")
                                                        .put("paused")))
                                        .put("summary", stringProperty(
                                                "Optional short explanation of the goal state."
                                        )),
                                new JSONArray().put("status")
                        )
                ));
            } catch (Exception error) {
                throw new IllegalStateException(error);
            }
        }
        if (planMode) {
            String[] mutatingTools = {
                    "write_file",
                    "apply_patch",
                    "delete_file",
                    "move_file",
                    "make_directory",
                    "exec_command",
                    "write_stdin",
                    "close_session",
                    "settings_write",
                    "multi_tool_use_parallel"
            };
            for (String name : mutatingTools) {
                removeTool(tools, name);
            }
        }
        return tools;
    }

    private static void removeTool(JSONArray tools, String name) {
        for (int index = tools.length() - 1; index >= 0; index--) {
            JSONObject tool = tools.optJSONObject(index);
            if (tool == null) {
                continue;
            }
            JSONObject function = tool.optJSONObject("function");
            if (function != null && name.equals(function.optString("name"))) {
                tools.remove(index);
            }
        }
    }

    private static JSONObject objectSchema(
            JSONObject properties,
            JSONArray required
    ) throws Exception {
        return new JSONObject()
                .put("type", "object")
                .put("properties", properties)
                .put("required", required)
                .put("additionalProperties", false);
    }

    private static JSONObject stringProperty(String description) throws Exception {
        return new JSONObject()
                .put("type", "string")
                .put("description", description);
    }

    private static JSONObject integerProperty(
            String description,
            int minimum,
            int maximum
    ) throws Exception {
        return new JSONObject()
                .put("type", "integer")
                .put("description", description)
                .put("minimum", minimum)
                .put("maximum", maximum);
    }

    static String execute(
            Context context,
            ProjectStore.Project project,
            Mode mode,
            CompatibleApiClient.ToolCall call
    ) {
        try {
            JSONObject arguments = call.arguments == null || call.arguments.isEmpty()
                    ? new JSONObject()
                    : new JSONObject(call.arguments);
            if ("settings_list".equals(call.name)) {
                return new JSONObject()
                        .put("ok", true)
                        .put("files", new JSONArray(SettingsFileStore.list(context)))
                        .toString();
            }
            if ("settings_read".equals(call.name)) {
                String value = SettingsFileStore.read(
                        context,
                        arguments.getString("file")
                );
                return new JSONObject()
                        .put("ok", true)
                        .put("file", arguments.getString("file"))
                        .put("content", value == null ? "" : value)
                        .toString();
            }
            if ("settings_write".equals(call.name)) {
                SettingsFileStore.write(
                        context,
                        arguments.getString("file"),
                        arguments.getString("content")
                );
                return new JSONObject().put("ok", true).toString();
            }
            if ("list_files".equals(call.name)) {
                return listFiles(context.getContentResolver(), project, arguments);
            }
            if ("read_file".equals(call.name)) {
                return readFile(context.getContentResolver(), project, arguments);
            }
            if ("write_file".equals(call.name)) {
                return writeFile(context.getContentResolver(), project, arguments);
            }
            if ("delete_file".equals(call.name)) {
                return deleteFile(context.getContentResolver(), project, arguments);
            }
            if ("apply_patch".equals(call.name)) {
                return applyPatch(context, project, arguments);
            }
            if ("move_file".equals(call.name)) {
                return moveFile(context.getContentResolver(), project, arguments);
            }
            if ("make_directory".equals(call.name)) {
                return makeDirectory(context.getContentResolver(), project, arguments);
            }
            if ("search_files".equals(call.name)) {
                return searchFiles(context.getContentResolver(), project, arguments);
            }
            if ("view_image".equals(call.name)) {
                return viewImage(context.getContentResolver(), project, arguments);
            }
            if ("exec_command".equals(call.name)) {
                return execCommand(context, arguments);
            }
            if ("write_stdin".equals(call.name)) {
                return ShellSessionManager.write(
                        arguments.getString("session_id"),
                        arguments.optString("chars"),
                        Math.max(0, Math.min(
                                30_000,
                                arguments.optInt("yield_time_ms", 1000)
                        )),
                        Math.max(1024, Math.min(
                                MAX_EXEC_OUTPUT_CHARS,
                                arguments.optInt("max_output_chars", MAX_EXEC_OUTPUT_CHARS)
                        ))
                );
            }
            if ("close_session".equals(call.name)) {
                return ShellSessionManager.close(arguments.getString("session_id"));
            }
            if ("web_search".equals(call.name)) {
                return WebTools.search(
                        arguments.optString("query"),
                        arguments.optInt("count", 5)
                );
            }
            if ("fetch_url".equals(call.name)) {
                return WebTools.fetchUrl(
                        arguments.optString("url"),
                        arguments.optInt("max_chars", MAX_READ_BYTES)
                );
            }
            if ("update_plan".equals(call.name)) {
                return new JSONObject()
                        .put("ok", true)
                        .put("plan", arguments.optJSONArray("plan"))
                        .toString();
            }
            if ("multi_tool_use_parallel".equals(call.name)) {
                return executeParallel(context, project, mode, arguments);
            }
            if ("request_user_input".equals(call.name)) {
                return error("request_user_input must be handled by the host UI");
            }
            return error("未知工具：" + call.name);
        } catch (Exception error) {
            return error(error.getMessage() == null ? "工具执行失败" : error.getMessage());
        }
    }

    private static String listFiles(
            ContentResolver resolver,
            ProjectStore.Project project,
            JSONObject arguments
    ) throws Exception {
        String path = arguments.optString("path");
        DocumentInfo parent = resolveOrRoot(resolver, project.uri, path);
        if (!DocumentsContract.Document.MIME_TYPE_DIR.equals(parent.mimeType)) {
            return error("路径不是目录：" + path);
        }
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                project.uri,
                parent.documentId
        );
        JSONArray entries = new JSONArray();
        try (android.database.Cursor cursor = resolver.query(
                childrenUri,
                new String[]{
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                        DocumentsContract.Document.COLUMN_SIZE
                },
                null,
                null,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME + " ASC"
        )) {
            if (cursor == null) {
                return error("无法读取项目目录");
            }
            while (cursor.moveToNext() && entries.length() < MAX_LIST_ENTRIES) {
                entries.put(new JSONObject()
                        .put("name", cursor.getString(0))
                        .put("type", DocumentsContract.Document.MIME_TYPE_DIR.equals(
                                cursor.getString(1)
                        ) ? "directory" : "file")
                        .put("size", cursor.isNull(2) ? JSONObject.NULL : cursor.getLong(2)));
            }
        }
        return new JSONObject()
                .put("ok", true)
                .put("path", path.isEmpty() ? "/" : path)
                .put("entries", entries)
                .toString();
    }

    private static String readFile(
            ContentResolver resolver,
            ProjectStore.Project project,
            JSONObject arguments
    ) throws Exception {
        String path = arguments.getString("path");
        DocumentInfo file = resolve(resolver, project.uri, path);
        if (DocumentsContract.Document.MIME_TYPE_DIR.equals(file.mimeType)) {
            return error("不能读取目录");
        }
        int maxBytes = Math.max(
                1024,
                Math.min(
                        MAX_READ_BYTES,
                        arguments.optInt("max_bytes", MAX_READ_BYTES)
                )
        );
        byte[] bytes;
        try (InputStream input = resolver.openInputStream(file.uri)) {
            if (input == null) {
                return error("无法打开文件");
            }
            bytes = readBounded(input, maxBytes);
        }
        return new JSONObject()
                .put("ok", true)
                .put("path", path)
                .put("content", new String(bytes, StandardCharsets.UTF_8))
                .toString();
    }

    private static String writeFile(
            ContentResolver resolver,
            ProjectStore.Project project,
            JSONObject arguments
    ) throws Exception {
        String path = arguments.getString("path");
        String content = arguments.getString("content");
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_WRITE_BYTES) {
            return error("写入内容超过 512 KiB 限制");
        }
        String[] segments = safeSegments(path);
        if (segments.length == 0) {
            return error("缺少文件路径");
        }
        DocumentInfo parent = root(resolver, project.uri);
        for (int index = 0; index < segments.length - 1; index++) {
            parent = ensureDirectory(resolver, project.uri, parent, segments[index]);
        }
        String fileName = segments[segments.length - 1];
        DocumentInfo existing = findChild(resolver, project.uri, parent, fileName);
        Uri fileUri;
        if (existing == null) {
            Uri parentDocumentUri = DocumentsContract.buildDocumentUriUsingTree(
                    project.uri,
                    parent.documentId
            );
            fileUri = DocumentsContract.createDocument(
                    resolver,
                    parentDocumentUri,
                    "text/plain",
                    fileName
            );
            if (fileUri == null) {
                return error("无法创建文件：" + path);
            }
        } else {
            if (DocumentsContract.Document.MIME_TYPE_DIR.equals(existing.mimeType)) {
                return error("目标是目录，不能覆盖");
            }
            fileUri = existing.uri;
        }
        try (OutputStream output = resolver.openOutputStream(fileUri, "wt")) {
            if (output == null) {
                return error("无法写入文件");
            }
            output.write(bytes);
        }
        return new JSONObject()
                .put("ok", true)
                .put("path", path)
                .put("bytes", bytes.length)
                .toString();
    }

    private static String deleteFile(
            ContentResolver resolver,
            ProjectStore.Project project,
            JSONObject arguments
    ) throws Exception {
        String path = arguments.getString("path");
        DocumentInfo target = resolve(resolver, project.uri, path);
        boolean deleted = DocumentsContract.deleteDocument(resolver, target.uri);
        return new JSONObject()
                .put("ok", deleted)
                .put("path", path)
                .toString();
    }

    private static String applyPatch(
            Context context,
            ProjectStore.Project project,
            JSONObject arguments
    ) throws Exception {
        JSONObject result = PatchEngine.apply(
                arguments.getString("patch"),
                new SafPatchAccess(context.getContentResolver(), project)
        );
        return result.put("ok", true).toString();
    }

    private static String moveFile(
            ContentResolver resolver,
            ProjectStore.Project project,
            JSONObject arguments
    ) throws Exception {
        String sourcePath = arguments.getString("source_path");
        String destinationPath = arguments.getString("destination_path");
        byte[] content = readDocumentBytes(resolver, project, sourcePath);
        writeDocumentBytes(resolver, project, destinationPath, content);
        DocumentInfo source = resolve(resolver, project.uri, sourcePath);
        if (!DocumentsContract.deleteDocument(resolver, source.uri)) {
            throw new IOException("无法删除移动源文件");
        }
        return new JSONObject()
                .put("ok", true)
                .put("source_path", sourcePath)
                .put("destination_path", destinationPath)
                .toString();
    }

    private static String makeDirectory(
            ContentResolver resolver,
            ProjectStore.Project project,
            JSONObject arguments
    ) throws Exception {
        String path = arguments.getString("path");
        String[] segments = safeSegments(path);
        DocumentInfo parent = root(resolver, project.uri);
        for (String segment : segments) {
            parent = ensureDirectory(resolver, project.uri, parent, segment);
        }
        return new JSONObject()
                .put("ok", true)
                .put("path", path)
                .toString();
    }

    private static String searchFiles(
            ContentResolver resolver,
            ProjectStore.Project project,
            JSONObject arguments
    ) throws Exception {
        String query = arguments.getString("query");
        String path = arguments.optString("path", "");
        int maxResults = Math.max(
                1,
                Math.min(MAX_SEARCH_RESULTS, arguments.optInt("max_results", 20))
        );
        Pattern pattern;
        try {
            pattern = Pattern.compile(query, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        } catch (Exception error) {
            throw new IOException("搜索正则表达式无效", error);
        }
        DocumentInfo start = resolveOrRoot(resolver, project.uri, path);
        if (!DocumentsContract.Document.MIME_TYPE_DIR.equals(start.mimeType)) {
            throw new IOException("搜索路径不是目录");
        }
        SearchState state = new SearchState(pattern, maxResults);
        searchDirectory(resolver, project.uri, start, "", state, 0);
        return new JSONObject()
                .put("ok", true)
                .put("query", query)
                .put("matches", state.matches)
                .put("truncated", state.truncated)
                .toString();
    }

    private static void searchDirectory(
            ContentResolver resolver,
            Uri treeUri,
            DocumentInfo directory,
            String relativePrefix,
            SearchState state,
            int depth
    ) {
        if (state.truncated || depth > 8 || state.filesVisited >= MAX_SEARCH_FILES) {
            state.truncated = true;
            return;
        }
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri,
                directory.documentId
        );
        try (android.database.Cursor cursor = resolver.query(
                childrenUri,
                new String[]{
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                        DocumentsContract.Document.COLUMN_SIZE
                },
                null,
                null,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME + " ASC"
        )) {
            if (cursor == null) {
                return;
            }
            while (cursor.moveToNext() && !state.truncated) {
                String documentId = cursor.getString(0);
                String name = cursor.getString(1);
                String mimeType = cursor.getString(2);
                String relativePath = relativePrefix.isEmpty()
                        ? name
                        : relativePrefix + "/" + name;
                DocumentInfo child = new DocumentInfo(
                        documentId,
                        DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId),
                        mimeType
                );
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mimeType)) {
                    searchDirectory(resolver, treeUri, child, relativePath, state, depth + 1);
                    continue;
                }
                state.filesVisited++;
                if (state.filesVisited > MAX_SEARCH_FILES || !isTextDocument(name, mimeType)) {
                    if (state.filesVisited > MAX_SEARCH_FILES) {
                        state.truncated = true;
                    }
                    continue;
                }
                long size = cursor.isNull(3) ? 0 : cursor.getLong(3);
                if (size > MAX_READ_BYTES || state.bytesRead + size > 2 * 1024 * 1024) {
                    state.truncated = true;
                    continue;
                }
                try {
                    String content;
                    try (InputStream input = resolver.openInputStream(child.uri)) {
                        if (input == null) {
                            continue;
                        }
                        byte[] bytes = readBounded(input, MAX_READ_BYTES);
                        state.bytesRead += bytes.length;
                        content = new String(bytes, StandardCharsets.UTF_8);
                    }
                    String[] lines = content.split("\n", -1);
                    for (int lineIndex = 0; lineIndex < lines.length; lineIndex++) {
                        Matcher matcher = state.pattern.matcher(lines[lineIndex]);
                        if (!matcher.find()) {
                            continue;
                        }
                        String preview = lines[lineIndex].trim();
                        if (preview.length() > 240) {
                            preview = preview.substring(0, 240) + "…";
                        }
                        state.matches.put(new JSONObject()
                                .put("path", relativePath)
                                .put("line", lineIndex + 1)
                                .put("preview", preview));
                        if (state.matches.length() >= state.maxResults) {
                            state.truncated = true;
                            break;
                        }
                    }
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static String viewImage(
            ContentResolver resolver,
            ProjectStore.Project project,
            JSONObject arguments
    ) throws Exception {
        String path = arguments.getString("path");
        DocumentInfo file = resolve(resolver, project.uri, path);
        if (DocumentsContract.Document.MIME_TYPE_DIR.equals(file.mimeType)
                || file.mimeType == null
                || !file.mimeType.startsWith("image/")) {
            throw new IOException("路径不是支持的图片");
        }
        long size = 0;
        try (android.database.Cursor cursor = resolver.query(
                file.uri,
                new String[]{DocumentsContract.Document.COLUMN_SIZE},
                null,
                null,
                null
        )) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                size = cursor.getLong(0);
            }
        }
        JSONObject result = new JSONObject()
                .put("ok", true)
                .put("path", path)
                .put("mime_type", file.mimeType)
                .put("bytes", size);
        if (arguments.optBoolean("include_data", false) && size <= MAX_READ_BYTES) {
            byte[] bytes = readDocumentBytes(resolver, project, path);
            result.put(
                    "data_url",
                    "data:" + file.mimeType + ";base64,"
                            + Base64.encodeToString(bytes, Base64.NO_WRAP)
            );
        }
        return result.toString();
    }

    private static String execCommand(Context context, JSONObject arguments)
            throws Exception {
        String command = arguments.getString("command");
        int timeoutMs = Math.max(
                1000,
                Math.min(30_000, arguments.optInt("yield_time_ms", 15_000))
        );
        int maxChars = Math.max(
                1024,
                Math.min(MAX_EXEC_OUTPUT_CHARS, arguments.optInt(
                        "max_output_chars",
                        MAX_EXEC_OUTPUT_CHARS
                ))
        );
        Path scratch = context.getFilesDir().toPath().resolve("codex-shell");
        Files.createDirectories(scratch);
        String rawWorkdir = arguments.optString("workdir");
        String[] segments = safeSegments(rawWorkdir);
        for (String segment : segments) {
            scratch = scratch.resolve(segment);
        }
        Files.createDirectories(scratch);
        return ShellSessionManager.run(scratch, command, timeoutMs, maxChars);
    }

    private static String executeParallel(
            Context context,
            ProjectStore.Project project,
            Mode mode,
            JSONObject arguments
    ) {
        try {
            JSONArray toolUses = arguments.getJSONArray("tool_uses");
            JSONArray results = new JSONArray();
            for (int index = 0; index < toolUses.length(); index++) {
                JSONObject use = toolUses.getJSONObject(index);
                String name = use.getString("recipient_name");
                if (name.startsWith("functions.")) {
                    name = name.substring("functions.".length());
                }
                if (!isReadOnlyTool(name)) {
                    results.put(new JSONObject()
                            .put("recipient_name", name)
                            .put("output", error("此并行工具只允许只读操作")));
                    continue;
                }
                JSONObject parameters = use.optJSONObject("parameters");
                CompatibleApiClient.ToolCall nested = new CompatibleApiClient.ToolCall(
                        "parallel_" + index,
                        name,
                        parameters == null ? "{}" : parameters.toString()
                );
                results.put(new JSONObject()
                        .put("recipient_name", name)
                        .put("output", execute(context, project, mode, nested)));
            }
            return new JSONObject()
                    .put("ok", true)
                    .put("results", results)
                    .toString();
        } catch (Exception error) {
            return error("并行工具参数无效");
        }
    }

    private static boolean isReadOnlyTool(String name) {
        return "list_files".equals(name)
                || "read_file".equals(name)
                || "search_files".equals(name)
                || "view_image".equals(name)
                || "web_search".equals(name)
                || "fetch_url".equals(name);
    }

    private static boolean isTextDocument(String name, String mimeType) {
        if (mimeType != null && (
                mimeType.startsWith("text/")
                        || mimeType.contains("json")
                        || mimeType.contains("xml")
                        || mimeType.contains("javascript")
        )) {
            return true;
        }
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        return lower.endsWith(".md")
                || lower.endsWith(".txt")
                || lower.endsWith(".java")
                || lower.endsWith(".kt")
                || lower.endsWith(".kts")
                || lower.endsWith(".xml")
                || lower.endsWith(".json")
                || lower.endsWith(".yml")
                || lower.endsWith(".yaml")
                || lower.endsWith(".toml")
                || lower.endsWith(".gradle")
                || lower.endsWith(".properties")
                || lower.endsWith(".sh")
                || lower.endsWith(".py")
                || lower.endsWith(".js")
                || lower.endsWith(".ts")
                || lower.endsWith(".tsx")
                || lower.endsWith(".jsx")
                || lower.endsWith(".css")
                || lower.endsWith(".html");
    }

    private static byte[] readDocumentBytes(
            ContentResolver resolver,
            ProjectStore.Project project,
            String path
    ) throws Exception {
        DocumentInfo file = resolve(resolver, project.uri, path);
        if (DocumentsContract.Document.MIME_TYPE_DIR.equals(file.mimeType)) {
            throw new IOException("不能读取目录");
        }
        try (InputStream input = resolver.openInputStream(file.uri)) {
            if (input == null) {
                throw new IOException("无法打开文件");
            }
            return readBounded(input, MAX_WRITE_BYTES);
        }
    }

    private static void writeDocumentBytes(
            ContentResolver resolver,
            ProjectStore.Project project,
            String path,
            byte[] bytes
    ) throws Exception {
        if (bytes.length > MAX_WRITE_BYTES) {
            throw new IOException("文件超过写入限制");
        }
        String[] segments = safeSegments(path);
        if (segments.length == 0) {
            throw new IOException("缺少文件路径");
        }
        DocumentInfo parent = root(resolver, project.uri);
        for (int index = 0; index < segments.length - 1; index++) {
            parent = ensureDirectory(resolver, project.uri, parent, segments[index]);
        }
        String fileName = segments[segments.length - 1];
        DocumentInfo existing = findChild(resolver, project.uri, parent, fileName);
        Uri fileUri;
        if (existing == null) {
            Uri parentDocumentUri = DocumentsContract.buildDocumentUriUsingTree(
                    project.uri,
                    parent.documentId
            );
            fileUri = DocumentsContract.createDocument(
                    resolver,
                    parentDocumentUri,
                    "text/plain",
                    fileName
            );
            if (fileUri == null) {
                throw new IOException("无法创建文件：" + path);
            }
        } else {
            if (DocumentsContract.Document.MIME_TYPE_DIR.equals(existing.mimeType)) {
                throw new IOException("目标是目录，不能覆盖");
            }
            fileUri = existing.uri;
        }
        try (OutputStream output = resolver.openOutputStream(fileUri, "wt")) {
            if (output == null) {
                throw new IOException("无法写入文件");
            }
            output.write(bytes);
        }
    }

    private static DocumentInfo ensureDirectory(
            ContentResolver resolver,
            Uri treeUri,
            DocumentInfo parent,
            String name
    ) throws Exception {
        DocumentInfo existing = findChild(resolver, treeUri, parent, name);
        if (existing != null) {
            if (!DocumentsContract.Document.MIME_TYPE_DIR.equals(existing.mimeType)) {
                throw new IOException("路径中的 " + name + " 不是目录");
            }
            return existing;
        }
        Uri parentDocumentUri = DocumentsContract.buildDocumentUriUsingTree(
                treeUri,
                parent.documentId
        );
        Uri created = DocumentsContract.createDocument(
                resolver,
                parentDocumentUri,
                DocumentsContract.Document.MIME_TYPE_DIR,
                name
        );
        if (created == null) {
            throw new IOException("无法创建目录：" + name);
        }
        return new DocumentInfo(
                DocumentsContract.getDocumentId(created),
                created,
                DocumentsContract.Document.MIME_TYPE_DIR
        );
    }

    private static DocumentInfo findChild(
            ContentResolver resolver,
            Uri treeUri,
            DocumentInfo parent,
            String name
    ) {
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri,
                parent.documentId
        );
        try (android.database.Cursor cursor = resolver.query(
                childrenUri,
                new String[]{
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE
                },
                null,
                null,
                null
        )) {
            if (cursor == null) {
                return null;
            }
            while (cursor.moveToNext()) {
                if (name.equals(cursor.getString(1))) {
                    String documentId = cursor.getString(0);
                    return new DocumentInfo(
                            documentId,
                            DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId),
                            cursor.getString(2)
                    );
                }
            }
        }
        return null;
    }

    private static DocumentInfo resolveOrRoot(
            ContentResolver resolver,
            Uri treeUri,
            String path
    ) {
        if (path == null || path.trim().isEmpty() || "/".equals(path.trim())) {
            return root(resolver, treeUri);
        }
        return resolve(resolver, treeUri, path);
    }

    private static DocumentInfo root(ContentResolver resolver, Uri treeUri) {
        String documentId = DocumentsContract.getTreeDocumentId(treeUri);
        Uri documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId);
        String mimeType = DocumentsContract.Document.MIME_TYPE_DIR;
        try (android.database.Cursor cursor = resolver.query(
                documentUri,
                new String[]{DocumentsContract.Document.COLUMN_MIME_TYPE},
                null,
                null,
                null
        )) {
            if (cursor != null && cursor.moveToFirst()) {
                mimeType = cursor.getString(0);
            }
        }
        return new DocumentInfo(documentId, documentUri, mimeType);
    }

    private static DocumentInfo resolve(
            ContentResolver resolver,
            Uri treeUri,
            String path
    ) {
        String[] segments = safeSegments(path);
        DocumentInfo current = root(resolver, treeUri);
        for (String segment : segments) {
            current = findChild(resolver, treeUri, current, segment);
            if (current == null) {
                throw new IllegalArgumentException("路径不存在：" + path);
            }
        }
        return current;
    }

    private static String[] safeSegments(String path) {
        String normalized = path == null ? "" : path.replace('\\', '/');
        if (normalized.startsWith("/")) {
            throw new IllegalArgumentException("只允许项目内相对路径");
        }
        String[] raw = normalized.split("/");
        int count = 0;
        for (String segment : raw) {
            if (segment.isEmpty() || ".".equals(segment)) {
                continue;
            }
            if ("..".equals(segment) || segment.contains("\u0000")) {
                throw new IllegalArgumentException("非法路径");
            }
            count++;
        }
        String[] safe = new String[count];
        int index = 0;
        for (String segment : raw) {
            if (!segment.isEmpty() && !".".equals(segment)) {
                safe[index++] = segment;
            }
        }
        return safe;
    }

    private static byte[] readBounded(InputStream input, int maxBytes) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            total += read;
            if (total > maxBytes) {
                throw new IOException("文件超过读取限制");
            }
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private static JSONObject functionTool(
            String name,
            String description,
            JSONObject parameters
    ) throws Exception {
        return new JSONObject()
                .put("type", "function")
                .put("function", new JSONObject()
                        .put("name", name)
                        .put("description", description)
                        .put("parameters", parameters));
    }

    private static String error(String message) {
        try {
            return new JSONObject()
                    .put("ok", false)
                    .put("error", message == null ? "工具执行失败" : message)
                    .toString();
        } catch (Exception ignored) {
            return "{\"ok\":false,\"error\":\"工具执行失败\"}";
        }
    }

    static String denied(String message) {
        return error(message);
    }

    static String projectInstructions(Context context, ProjectStore.Project project) {
        if (project == null) {
            return "";
        }
        try {
            byte[] bytes = readDocumentBytes(
                    context.getContentResolver(),
                    project,
                    "AGENTS.md"
            );
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            return "";
        }
    }

    static String skillInstructions(Context context, ProjectStore.Project project) {
        return SkillCatalog.format("r0", skillEntries(context, project));
    }

    static List<SkillCatalog.Entry> skillEntries(
            Context context,
            ProjectStore.Project project
    ) {
        if (project == null) {
            return new ArrayList<>();
        }
        ContentResolver resolver = context.getContentResolver();
        List<SkillCatalog.Entry> entries = new ArrayList<>();
        String[] roots = {".agents/skills"};
        for (String rootPath : roots) {
            DocumentInfo directory;
            try {
                directory = resolve(resolver, project.uri, rootPath);
            } catch (Exception ignored) {
                continue;
            }
            if (!DocumentsContract.Document.MIME_TYPE_DIR.equals(directory.mimeType)) {
                continue;
            }
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(
                    project.uri,
                    directory.documentId
            );
            try (android.database.Cursor cursor = resolver.query(
                    children,
                    new String[]{
                            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                            DocumentsContract.Document.COLUMN_MIME_TYPE
                    },
                    null,
                    null,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME + " ASC"
            )) {
                if (cursor == null) {
                    continue;
                }
                while (cursor.moveToNext() && entries.size() < 64) {
                    if (!DocumentsContract.Document.MIME_TYPE_DIR.equals(cursor.getString(1))) {
                        continue;
                    }
                    String skillName = cursor.getString(0);
                    String skillPath = rootPath + "/" + skillName + "/SKILL.md";
                    try {
                        String markdown = new String(
                                readDocumentBytes(resolver, project, skillPath),
                                StandardCharsets.UTF_8
                        );
                        entries.add(SkillCatalog.parse(skillName, skillPath, markdown));
                    } catch (Exception ignored) {
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return entries;
    }

    static String displayName(Context context, Mode mode) {
        switch (mode) {
            case REQUEST_APPROVAL:
                return context.getString(R.string.request_approval);
            case APPROVE_FOR_ME:
                return context.getString(R.string.approve_for_me);
            case FULL_ACCESS:
                return context.getString(R.string.full_access);
            default:
                return context.getString(R.string.request_approval);
        }
    }

    static int color(Context context, Mode mode) {
        if (mode == Mode.FULL_ACCESS) {
            return context.getColor(R.color.codex_accent);
        }
        if (mode == Mode.APPROVE_FOR_ME) {
            return context.getColor(R.color.codex_model_picker_blue);
        }
        return context.getColor(R.color.codex_text_secondary);
    }

    private static final class SafPatchAccess implements PatchEngine.FileAccess {
        private final ContentResolver resolver;
        private final ProjectStore.Project project;

        SafPatchAccess(ContentResolver resolver, ProjectStore.Project project) {
            this.resolver = resolver;
            this.project = project;
        }

        @Override
        public String read(String path) throws IOException {
            try {
                byte[] bytes = readDocumentBytes(resolver, project, path);
                return new String(bytes, StandardCharsets.UTF_8);
            } catch (IllegalArgumentException missing) {
                return null;
            } catch (IOException error) {
                throw error;
            } catch (Exception error) {
                throw new IOException(error);
            }
        }

        @Override
        public void write(String path, String content) throws IOException {
            try {
                writeDocumentBytes(
                        resolver,
                        project,
                        path,
                        content.getBytes(StandardCharsets.UTF_8)
                );
            } catch (IOException error) {
                throw error;
            } catch (Exception error) {
                throw new IOException(error);
            }
        }

        @Override
        public void delete(String path) throws IOException {
            try {
                DocumentInfo file = resolve(resolver, project.uri, path);
                if (!DocumentsContract.deleteDocument(resolver, file.uri)) {
                    throw new IOException("无法删除文件：" + path);
                }
            } catch (IOException error) {
                throw error;
            } catch (Exception error) {
                throw new IOException(error);
            }
        }
    }

    private static final class SearchState {
        final Pattern pattern;
        final int maxResults;
        final JSONArray matches = new JSONArray();
        int filesVisited;
        int bytesRead;
        boolean truncated;

        SearchState(Pattern pattern, int maxResults) {
            this.pattern = pattern;
            this.maxResults = maxResults;
        }
    }

    private static final class DocumentInfo {
        final String documentId;
        final Uri uri;
        final String mimeType;

        DocumentInfo(String documentId, Uri uri, String mimeType) {
            this.documentId = documentId;
            this.uri = uri;
            this.mimeType = mimeType;
        }
    }
}
