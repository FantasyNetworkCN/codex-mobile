package cn.fantasynetwork.codex;

import android.content.Context;

import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class SettingsFileStore {
    static final String PROVIDER = "provider.json";
    static final String MCP = "mcp.json";
    static final String PROJECT = "project.json";
    static final String PERMISSIONS = "permissions.json";
    private static final List<String> ALLOWED = Collections.unmodifiableList(
            java.util.Arrays.asList(PROVIDER, MCP, PROJECT, PERMISSIONS)
    );

    private SettingsFileStore() {
    }

    static Path directory(Context context) throws IOException {
        Path directory = context.getFilesDir().toPath().resolve("settings");
        Files.createDirectories(directory);
        return directory;
    }

    static String read(Context context, String name) throws IOException {
        validate(name);
        Path file = directory(context).resolve(name);
        return Files.isRegularFile(file)
                ? new String(Files.readAllBytes(file), StandardCharsets.UTF_8)
                : null;
    }

    static void write(Context context, String name, String value) throws IOException {
        validate(name);
        if (value == null) {
            Files.deleteIfExists(directory(context).resolve(name));
            return;
        }
        try {
            new JSONObject(value);
        } catch (Exception error) {
            throw new IOException("设置文件不是有效 JSON", error);
        }
        Path directory = directory(context);
        Path file = directory.resolve(name);
        Path temporary = directory.resolve(name + ".tmp");
        Files.write(temporary, value.getBytes(StandardCharsets.UTF_8));
        try {
            Files.move(
                    temporary,
                    file,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
            );
        } catch (IOException error) {
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static List<String> list(Context context) throws IOException {
        List<String> result = new ArrayList<>();
        for (String name : ALLOWED) {
            if (Files.isRegularFile(directory(context).resolve(name))) {
                result.add(name);
            }
        }
        return result;
    }

    private static void validate(String name) {
        if (!ALLOWED.contains(name)) {
            throw new IllegalArgumentException("不支持的设置文件：" + name);
        }
    }
}
