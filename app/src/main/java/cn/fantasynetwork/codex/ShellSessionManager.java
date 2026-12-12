package cn.fantasynetwork.codex;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

final class ShellSessionManager {
    private static final int MAX_BUFFER_BYTES = 512 * 1024;
    private static final Map<String, Session> SESSIONS = new ConcurrentHashMap<>();
    private static final AtomicInteger NEXT_ID = new AtomicInteger(1);

    private ShellSessionManager() {
    }

    static String run(
            Path scratch,
            String command,
            int timeoutMs,
            int maxChars
    ) throws Exception {
        ProcessBuilder builder = new ProcessBuilder("/system/bin/sh", "-c", command);
        builder.directory(scratch.toFile());
        builder.redirectErrorStream(true);
        builder.environment().put("HOME", scratch.toString());
        builder.environment().put("TMPDIR", scratch.toString());
        Process process = builder.start();
        String id = "shell_" + NEXT_ID.getAndIncrement();
        Session session = new Session(id, process);
        SESSIONS.put(id, session);
        boolean finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
        if (finished) {
            session.awaitOutput();
        }
        String output = session.drain(maxChars);
        if (!finished) {
            return new JSONObject()
                    .put("ok", true)
                    .put("session_id", id)
                    .put("running", true)
                    .put("output", output)
                    .put("truncated", session.truncated)
                    .toString();
        }
        SESSIONS.remove(id);
        int exitCode = process.exitValue();
        return new JSONObject()
                .put("ok", exitCode == 0)
                .put("session_id", JSONObject.NULL)
                .put("running", false)
                .put("exit_code", exitCode)
                .put("output", output)
                .put("truncated", session.truncated)
                .toString();
    }

    static String write(
            String sessionId,
            String chars,
            int timeoutMs,
            int maxChars
    ) throws Exception {
        Session session = SESSIONS.get(sessionId);
        if (session == null) {
            throw new IOException("命令会话不存在：" + sessionId);
        }
        if (chars != null && !chars.isEmpty()) {
            session.write(chars);
        }
        long deadline = System.currentTimeMillis() + timeoutMs;
        boolean exited = session.process.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
        if (!exited && chars != null && !chars.isEmpty()) {
            Thread.sleep(Math.min(250, Math.max(0, deadline - System.currentTimeMillis())));
            exited = !session.process.isAlive();
        }
        String output = session.drain(maxChars);
        if (exited) {
            session.awaitOutput();
            SESSIONS.remove(sessionId);
        }
        JSONObject result = new JSONObject()
                .put("ok", true)
                .put("session_id", exited ? JSONObject.NULL : sessionId)
                .put("running", !exited)
                .put("output", output)
                .put("truncated", session.truncated);
        if (exited) {
            result.put("exit_code", session.process.exitValue());
        }
        return result.toString();
    }

    static String close(String sessionId) throws Exception {
        Session session = SESSIONS.remove(sessionId);
        if (session == null) {
            return new JSONObject()
                    .put("ok", true)
                    .put("already_closed", true)
                    .toString();
        }
        session.process.destroy();
        if (!session.process.waitFor(2, TimeUnit.SECONDS)) {
            session.process.destroyForcibly();
        }
        session.awaitOutput();
        String output = session.drain(MAX_BUFFER_BYTES);
        return new JSONObject()
                .put("ok", true)
                .put("closed", true)
                .put("output", output)
                .toString();
    }

    static void closeAll() {
        for (Session session : SESSIONS.values()) {
            session.process.destroyForcibly();
        }
        SESSIONS.clear();
    }

    private static final class Session {
        final String id;
        final Process process;
        final OutputStream input;
        final Thread reader;
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        volatile boolean truncated;

        Session(String id, Process process) throws IOException {
            this.id = id;
            this.process = process;
            this.input = process.getOutputStream();
            reader = new Thread(this::read, "codex-shell-" + id);
            reader.setDaemon(true);
            reader.start();
        }

        private void read() {
            try (InputStream input = process.getInputStream()) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    append(buffer, read);
                }
            } catch (IOException ignored) {
            }
        }

        synchronized void write(String chars) throws IOException {
            input.write(chars.getBytes(StandardCharsets.UTF_8));
            input.flush();
        }

        void awaitOutput() {
            try {
                reader.join(250);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            }
        }

        private synchronized void append(byte[] bytes, int count) {
            int available = MAX_BUFFER_BYTES - output.size();
            if (available <= 0) {
                truncated = true;
                return;
            }
            int write = Math.min(count, available);
            output.write(bytes, 0, write);
            if (write < count) {
                truncated = true;
            }
        }

        synchronized String drain(int maxChars) {
            byte[] bytes = output.toByteArray();
            output.reset();
            String value = new String(bytes, StandardCharsets.UTF_8);
            if (value.length() > maxChars) {
                truncated = true;
                return value.substring(0, maxChars);
            }
            return value;
        }
    }
}
