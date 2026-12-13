package cn.fantasynetwork.codex;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.json.JSONArray;
import org.json.JSONObject;

final class PatchEngine {
    private PatchEngine() {
    }

    interface FileAccess {
        String read(String path) throws IOException;

        void write(String path, String content) throws IOException;

        void delete(String path) throws IOException;
    }

    static JSONObject apply(String patch, FileAccess files) throws IOException {
        List<Operation> operations = parse(patch);
        JSONArray changes = new JSONArray();
        Map<String, String> pendingWrites = new HashMap<>();
        Set<String> pendingDeletes = new HashSet<>();
        Set<String> touched = new HashSet<>();

        for (Operation operation : operations) {
            if (!touched.add(operation.path)) {
                throw new IOException("补丁重复操作同一路径：" + operation.path);
            }
            String current = readVirtual(operation.path, files, pendingWrites, pendingDeletes);
            if (operation.type == Type.ADD) {
                if (current != null) {
                    throw new IOException("文件已存在：" + operation.path);
                }
                pendingWrites.put(operation.path, operation.content);
                pendingDeletes.remove(operation.path);
                addChange(changes, operation.path, lineCount(operation.content), 0);
                continue;
            }
            if (current == null) {
                throw new IOException("文件不存在：" + operation.path);
            }
            if (operation.type == Type.DELETE) {
                pendingWrites.remove(operation.path);
                pendingDeletes.add(operation.path);
                addChange(changes, operation.path, 0, lineCount(current));
                continue;
            }

            String updated = applyHunks(current, operation.hunks);
            String destination = operation.moveTo == null
                    ? operation.path
                    : operation.moveTo;
            if (!destination.equals(operation.path)) {
                if (!touched.add(destination)) {
                    throw new IOException("补丁重复操作同一路径：" + destination);
                }
                if (readVirtual(destination, files, pendingWrites, pendingDeletes) != null) {
                    throw new IOException("移动目标已存在：" + destination);
                }
                pendingWrites.remove(operation.path);
                pendingDeletes.add(operation.path);
            }
            pendingWrites.put(destination, updated);
            pendingDeletes.remove(destination);
            int added = 0;
            int deleted = 0;
            for (Hunk hunk : operation.hunks) {
                added += hunk.newLines.size();
                deleted += hunk.oldLines.size();
                int common = Math.min(hunk.oldLines.size(), hunk.newLines.size());
                added -= common;
                deleted -= common;
            }
            addChange(changes, destination, added, deleted);
        }

        for (Map.Entry<String, String> entry : pendingWrites.entrySet()) {
            files.write(entry.getKey(), entry.getValue());
        }
        for (String path : pendingDeletes) {
            if (!pendingWrites.containsKey(path)) {
                files.delete(path);
            }
        }
        try {
            return new JSONObject()
                    .put("result", "Success. Updated " + operations.size()
                            + " file operation" + (operations.size() == 1 ? "." : "s."))
                    .put("changes", changes);
        } catch (Exception error) {
            throw new IOException("无法记录文件变更", error);
        }
    }

    private static void addChange(JSONArray changes, String path, int added, int deleted)
            throws IOException {
        try {
            changes.put(new JSONObject()
                    .put("path", path)
                    .put("lines_added", added)
                    .put("lines_deleted", deleted));
        } catch (Exception error) {
            throw new IOException("无法记录文件变更", error);
        }
    }

    private static int lineCount(String value) {
        if (value == null || value.isEmpty()) {
            return 0;
        }
        int count = 1;
        for (int index = 0; index < value.length(); index++) {
            if (value.charAt(index) == '\n') {
                count++;
            }
        }
        return value.endsWith("\n") ? count - 1 : count;
    }

    private static String readVirtual(
            String path,
            FileAccess files,
            Map<String, String> writes,
            Set<String> deletes
    ) throws IOException {
        if (writes.containsKey(path)) {
            return writes.get(path);
        }
        if (deletes.contains(path)) {
            return null;
        }
        return files.read(path);
    }

    private static String applyHunks(String original, List<Hunk> hunks)
            throws IOException {
        String value = original.replace("\r\n", "\n").replace('\r', '\n');
        for (Hunk hunk : hunks) {
            String oldBlock = join(hunk.oldLines);
            String newBlock = join(hunk.newLines);
            if (oldBlock.isEmpty()) {
                if (!value.isEmpty() && !value.endsWith("\n")) {
                    value += "\n";
                }
                value += newBlock;
                continue;
            }
            int index = value.indexOf(oldBlock);
            if (index < 0) {
                throw new IOException("补丁上下文不匹配");
            }
            if (value.indexOf(oldBlock, index + 1) >= 0) {
                throw new IOException("补丁上下文不唯一，请增加更多上下文");
            }
            value = value.substring(0, index)
                    + newBlock
                    + value.substring(index + oldBlock.length());
        }
        return value;
    }

    private static String join(List<String> lines) {
        return String.join("\n", lines);
    }

    private static List<Operation> parse(String patch) throws IOException {
        if (patch == null || patch.trim().isEmpty()) {
            throw new IOException("补丁为空");
        }
        String normalized = patch.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = normalized.split("\n", -1);
        if (lines.length == 0 || !"*** Begin Patch".equals(lines[0].trim())) {
            throw new IOException("补丁缺少 *** Begin Patch");
        }
        int endIndex = lines.length - 1;
        while (endIndex > 0 && lines[endIndex].isEmpty()) {
            endIndex--;
        }
        if (!"*** End Patch".equals(lines[endIndex].trim())) {
            throw new IOException("补丁缺少 *** End Patch");
        }

        List<Operation> result = new ArrayList<>();
        int index = 1;
        while (index < endIndex) {
            String line = lines[index];
            if (line.trim().isEmpty()) {
                index++;
                continue;
            }
            if (line.startsWith("*** Add File: ")) {
                String path = requirePath(line.substring("*** Add File: ".length()));
                index++;
                StringBuilder content = new StringBuilder();
                boolean first = true;
                while (index < endIndex && !isOperation(lines[index])) {
                    String body = lines[index++];
                    if (!body.startsWith("+")) {
                        throw new IOException("新增文件内容必须以 + 开头：" + path);
                    }
                    if (!first) {
                        content.append('\n');
                    }
                    content.append(body.substring(1));
                    first = false;
                }
                result.add(Operation.add(path, content.toString()));
                continue;
            }
            if (line.startsWith("*** Delete File: ")) {
                String path = requirePath(line.substring("*** Delete File: ".length()));
                result.add(Operation.delete(path));
                index++;
                continue;
            }
            if (line.startsWith("*** Update File: ")) {
                String path = requirePath(line.substring("*** Update File: ".length()));
                index++;
                String moveTo = null;
                if (index < endIndex && lines[index].startsWith("*** Move to: ")) {
                    moveTo = requirePath(
                            lines[index].substring("*** Move to: ".length())
                    );
                    index++;
                }
                List<Hunk> hunks = new ArrayList<>();
                Hunk current = new Hunk();
                while (index < endIndex && !isOperation(lines[index])) {
                    String body = lines[index++];
                    if (body.startsWith("@@")) {
                        addHunkIfNeeded(hunks, current);
                        current = new Hunk();
                        continue;
                    }
                    if (body.startsWith("*** Move to: ")) {
                        moveTo = requirePath(
                                body.substring("*** Move to: ".length())
                        );
                        continue;
                    }
                    if ("*** End of File".equals(body.trim())) {
                        continue;
                    }
                    if (body.isEmpty()) {
                        current.oldLines.add("");
                        current.newLines.add("");
                    } else {
                        char prefix = body.charAt(0);
                        String text = body.substring(1);
                        if (prefix == ' ') {
                            current.oldLines.add(text);
                            current.newLines.add(text);
                        } else if (prefix == '-') {
                            current.oldLines.add(text);
                        } else if (prefix == '+') {
                            current.newLines.add(text);
                        } else {
                            throw new IOException("无法识别补丁行：" + body);
                        }
                    }
                }
                addHunkIfNeeded(hunks, current);
                if (hunks.isEmpty() && moveTo == null) {
                    throw new IOException("更新补丁没有内容：" + path);
                }
                result.add(Operation.update(path, moveTo, hunks));
                continue;
            }
            throw new IOException("无法识别补丁操作：" + line);
        }
        if (result.isEmpty()) {
            throw new IOException("补丁没有文件操作");
        }
        return result;
    }

    private static void addHunkIfNeeded(List<Hunk> hunks, Hunk hunk) {
        if (!hunk.oldLines.isEmpty() || !hunk.newLines.isEmpty()) {
            hunks.add(hunk);
        }
    }

    private static boolean isOperation(String line) {
        return line.startsWith("*** Add File: ")
                || line.startsWith("*** Delete File: ")
                || line.startsWith("*** Update File: ");
    }

    private static String requirePath(String raw) throws IOException {
        String path = raw == null ? "" : raw.trim().replace('\\', '/');
        if (path.isEmpty() || path.startsWith("/") || path.contains("\u0000")) {
            throw new IOException("补丁路径不合法");
        }
        String[] segments = path.split("/");
        for (String segment : segments) {
            if ("..".equals(segment)) {
                throw new IOException("补丁路径不能越过项目根目录");
            }
        }
        return path;
    }

    private enum Type {
        ADD,
        UPDATE,
        DELETE
    }

    private static final class Operation {
        final Type type;
        final String path;
        final String moveTo;
        final String content;
        final List<Hunk> hunks;

        private Operation(
                Type type,
                String path,
                String moveTo,
                String content,
                List<Hunk> hunks
        ) {
            this.type = type;
            this.path = path;
            this.moveTo = moveTo;
            this.content = content;
            this.hunks = hunks;
        }

        static Operation add(String path, String content) {
            return new Operation(Type.ADD, path, null, content, new ArrayList<>());
        }

        static Operation update(String path, String moveTo, List<Hunk> hunks) {
            return new Operation(Type.UPDATE, path, moveTo, null, hunks);
        }

        static Operation delete(String path) {
            return new Operation(Type.DELETE, path, null, null, new ArrayList<>());
        }
    }

    private static final class Hunk {
        final List<String> oldLines = new ArrayList<>();
        final List<String> newLines = new ArrayList<>();
    }
}
