package cn.fantasynetwork.codex;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class OpenAiAuthManager {
    static final String CLIENT_ID = "app_EMoamEEZ73f0CkXaXp7hrann";
    static final String ISSUER = "https://auth.openai.com";
    static final String USER_AGENT = "codex_cli_rs/0.177.1";
    static final String RETURN_URI = "codex://auth/complete";

    private static final String STORE_KEY = "official_openai_auth";
    private static final int[] CALLBACK_PORTS = {1455, 1457};
    @SuppressLint("StaticFieldLeak")
    private static volatile OpenAiAuthManager instance;

    private final Context context;
    private final SecureStore secureStore;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor(run -> {
        Thread thread = new Thread(run, "codex-oauth");
        thread.setDaemon(true);
        return thread;
    });
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Object sessionLock = new Object();

    private volatile AuthSession session;
    private volatile boolean loginInProgress;
    private volatile ServerSocket callbackServer;
    private volatile boolean loginCancelled;

    interface Listener {
        default void onLoginStarted() {
        }

        default void onLoginSucceeded(AuthSession session) {
        }

        default void onLoginFailed(String message) {
        }

        default void onLoginCancelled() {
        }

        default void onAuthChanged(AuthSession session) {
        }
    }

    static OpenAiAuthManager get(Context context) {
        if (instance == null) {
            synchronized (OpenAiAuthManager.class) {
                if (instance == null) {
                    instance = new OpenAiAuthManager(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    private OpenAiAuthManager(Context context) {
        this.context = context;
        secureStore = new SecureStore(context);
        session = AuthSession.fromStoredJson(secureStore.read(STORE_KEY));
    }

    void addListener(Listener listener) {
        listeners.addIfAbsent(listener);
    }

    void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    AuthSession currentSession() {
        return session;
    }

    boolean isLoginInProgress() {
        return loginInProgress;
    }

    void startLogin() {
        if (loginInProgress) {
            return;
        }
        loginInProgress = true;
        loginCancelled = false;
        emit(listener -> listener.onLoginStarted());
        executor.execute(this::runLogin);
    }

    void cancelLogin() {
        if (!loginInProgress) {
            return;
        }
        loginCancelled = true;
        ServerSocket server = callbackServer;
        if (server != null) {
            try {
                server.close();
            } catch (IOException ignored) {
            }
        }
        loginInProgress = false;
        emit(Listener::onLoginCancelled);
    }

    AuthSession validSession() throws IOException {
        synchronized (sessionLock) {
            if (session == null) {
                throw new IOException("请先登录 OpenAI");
            }
            if (session.expiresAt <= System.currentTimeMillis() / 1000L + 90L) {
                return refreshLocked(false);
            }
            return session;
        }
    }

    AuthSession refreshAfterUnauthorized() throws IOException {
        synchronized (sessionLock) {
            return refreshLocked(true);
        }
    }

    void logout() {
        cancelLogin();
        AuthSession previous = session;
        synchronized (sessionLock) {
            session = null;
            secureStore.clear(STORE_KEY);
        }
        emit(listener -> listener.onAuthChanged(null));
        if (previous != null) {
            executor.execute(() -> revokeBestEffort(previous));
        }
    }

    private AuthSession refreshLocked(boolean force) throws IOException {
        if (session == null) {
            throw new IOException("请先登录 OpenAI");
        }
        if (!force && session.expiresAt > System.currentTimeMillis() / 1000L + 90L) {
            return session;
        }
        if (session.refreshToken.isEmpty()) {
            clearInvalidSession();
            throw new IOException("登录已过期，请重新登录");
        }

        try {
            Map<String, String> form = new LinkedHashMap<>();
            form.put("grant_type", "refresh_token");
            form.put("client_id", CLIENT_ID);
            form.put("refresh_token", session.refreshToken);
            HttpTransport.Response response = HttpTransport.request(
                    ISSUER + "/oauth/token",
                    "POST",
                    tokenHeaders(),
                    formBody(form),
                    15_000,
                    20_000
            );
            if (!response.isSuccessful()) {
                clearInvalidSession();
                throw new IOException(readApiError(response.body, "刷新登录失败"));
            }
            AuthSession refreshed = AuthSession.fromTokenResponse(
                    new JSONObject(response.body),
                    session
            );
            saveSession(refreshed);
            return refreshed;
        } catch (IOException error) {
            throw error;
        } catch (Exception error) {
            throw new IOException("刷新登录失败", error);
        }
    }

    private void runLogin() {
        ServerSocket server = null;
        String redirectUri = null;
        try {
            String verifier = randomBase64Url(64);
            String challenge = base64Url(
                    MessageDigest.getInstance("SHA-256")
                            .digest(verifier.getBytes(StandardCharsets.US_ASCII))
            );
            String state = randomBase64Url(24);

            server = bindCallbackServer();
            callbackServer = server;
            redirectUri = "http://127.0.0.1:" + server.getLocalPort() + "/auth/callback";
            String authorizationUrl = buildAuthorizationUrl(challenge, state, redirectUri);
            openBrowser(authorizationUrl);

            server.setSoTimeout(10 * 60 * 1000);
            while (true) {
                try (Socket socket = server.accept()) {
                    handleCallback(socket, state, verifier, redirectUri);
                }
                break;
            }
        } catch (SocketTimeoutException error) {
            if (!loginCancelled) {
                fail("登录等待超时，请重新登录");
            }
        } catch (Exception error) {
            if (!loginCancelled) {
                fail(friendlyError(error));
            }
        } finally {
            callbackServer = null;
            if (server != null) {
                try {
                    server.close();
                } catch (IOException ignored) {
                }
            }
            loginInProgress = false;
            loginCancelled = false;
        }
    }

    private ServerSocket bindCallbackServer() throws IOException {
        IOException lastError = null;
        for (int port : CALLBACK_PORTS) {
            ServerSocket socket = new ServerSocket();
            try {
                socket.setReuseAddress(true);
                socket.bind(new java.net.InetSocketAddress(
                        InetAddress.getByName("127.0.0.1"),
                        port
                ));
                return socket;
            } catch (IOException error) {
                lastError = error;
                try {
                    socket.close();
                } catch (IOException ignored) {
                }
            }
        }
        throw new IOException("无法启动官方登录回调端口", lastError);
    }

    private void handleCallback(
            Socket socket,
            String expectedState,
            String verifier,
            String redirectUri
    ) throws Exception {
        String requestLine = readRequestLine(socket.getInputStream());
        String[] requestParts = requestLine.split(" ");
        if (requestParts.length < 2 || !"GET".equals(requestParts[0])) {
            writeHtml(socket.getOutputStream(), 400, errorPage("无效的登录回调"));
            fail("无效的登录回调");
            return;
        }

        Uri callback = Uri.parse("http://127.0.0.1" + requestParts[1]);
        if (!"/auth/callback".equals(callback.getPath())) {
            writeHtml(socket.getOutputStream(), 404, errorPage("未找到登录回调"));
            return;
        }
        String callbackState = callback.getQueryParameter("state");
        String error = callback.getQueryParameter("error");
        String code = callback.getQueryParameter("code");
        if (!constantTimeEquals(expectedState, callbackState)) {
            writeHtml(socket.getOutputStream(), 400, errorPage("登录状态校验失败"));
            fail("登录状态校验失败，请重新登录");
            return;
        }
        if (error != null && !error.isEmpty()) {
            String description = callback.getQueryParameter("error_description");
            String message = description == null || description.isEmpty() ? error : description;
            writeHtml(socket.getOutputStream(), 400, errorPage(message));
            fail("OpenAI 登录被取消或拒绝");
            return;
        }
        if (code == null || code.isEmpty()) {
            writeHtml(socket.getOutputStream(), 400, errorPage("登录回调缺少授权码"));
            fail("登录回调缺少授权码");
            return;
        }

        try {
            AuthSession authenticated = exchangeCode(code, verifier, redirectUri);
            saveSession(authenticated);
            writeHtml(socket.getOutputStream(), 200, successPage());
            emit(listener -> listener.onLoginSucceeded(authenticated));
        } catch (Exception exchangeError) {
            String message = exchangeError.getMessage() == null
                    ? "登录授权码交换失败"
                    : exchangeError.getMessage();
            writeHtml(socket.getOutputStream(), 502, errorPage(message));
            fail(message);
        }
    }

    private AuthSession exchangeCode(
            String code,
            String verifier,
            String redirectUri
    ) throws Exception {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "authorization_code");
        form.put("client_id", CLIENT_ID);
        form.put("code", code);
        form.put("redirect_uri", redirectUri);
        form.put("code_verifier", verifier);

        HttpTransport.Response response = HttpTransport.request(
                ISSUER + "/oauth/token",
                "POST",
                tokenHeaders(),
                formBody(form),
                15_000,
                30_000
        );
        if (!response.isSuccessful()) {
            throw new IOException(readApiError(response.body, "OpenAI 授权码交换失败"));
        }
        return AuthSession.fromTokenResponse(new JSONObject(response.body), null);
    }

    private String buildAuthorizationUrl(
            String challenge,
            String state,
            String redirectUri
    ) {
        Uri.Builder builder = Uri.parse(ISSUER + "/oauth/authorize").buildUpon()
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("client_id", CLIENT_ID)
                .appendQueryParameter("redirect_uri", redirectUri)
                .appendQueryParameter(
                        "scope",
                        "openid profile email offline_access "
                                + "api.connectors.read api.connectors.invoke"
                )
                .appendQueryParameter("code_challenge", challenge)
                .appendQueryParameter("code_challenge_method", "S256")
                .appendQueryParameter("state", state)
                .appendQueryParameter("id_token_add_organizations", "true")
                .appendQueryParameter("codex_cli_simplified_flow", "true")
                .appendQueryParameter("originator", "codex_cli_rs");
        return builder.build().toString();
    }

    private void openBrowser(String authorizationUrl) {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(authorizationUrl));
        intent.addCategory(Intent.CATEGORY_BROWSABLE);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (ActivityNotFoundException error) {
            fail("未找到可用的外部浏览器");
            cancelLogin();
        }
    }

    private void saveSession(AuthSession authenticated) {
        synchronized (sessionLock) {
            session = authenticated;
            secureStore.write(STORE_KEY, authenticated.toStoredJson().toString());
        }
        emit(listener -> listener.onAuthChanged(authenticated));
    }

    private void clearInvalidSession() {
        synchronized (sessionLock) {
            session = null;
            secureStore.clear(STORE_KEY);
        }
        emit(listener -> listener.onAuthChanged(null));
    }

    private void revokeBestEffort(AuthSession previous) {
        try {
            Map<String, String> form = new LinkedHashMap<>();
            form.put("client_id", CLIENT_ID);
            form.put("token", previous.refreshToken.isEmpty()
                    ? previous.accessToken
                    : previous.refreshToken);
            form.put("token_type_hint", previous.refreshToken.isEmpty()
                    ? "access_token"
                    : "refresh_token");
            HttpTransport.request(
                    ISSUER + "/oauth/revoke",
                    "POST",
                    tokenHeaders(),
                    formBody(form),
                    10_000,
                    10_000
            );
        } catch (Exception ignored) {
            // Local credentials are already removed; revocation is best-effort.
        }
    }

    private void fail(String message) {
        emit(listener -> listener.onLoginFailed(message));
    }

    private void emit(Event event) {
        if (listeners.isEmpty()) {
            return;
        }
        mainHandler.post(() -> {
            for (Listener listener : new ArrayList<>(listeners)) {
                event.run(listener);
            }
        });
    }

    private static Map<String, String> tokenHeaders() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/x-www-form-urlencoded");
        headers.put("Accept", "application/json");
        headers.put("User-Agent", USER_AGENT);
        return headers;
    }

    private static byte[] formBody(Map<String, String> values) throws IOException {
        StringBuilder body = new StringBuilder();
        for (Map.Entry<String, String> entry : values.entrySet()) {
            if (body.length() > 0) {
                body.append('&');
            }
            body.append(URLEncoder.encode(entry.getKey(), "UTF-8"));
            body.append('=');
            body.append(URLEncoder.encode(entry.getValue(), "UTF-8"));
        }
        return body.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String randomBase64Url(int byteCount) {
        byte[] bytes = new byte[byteCount];
        new SecureRandom().nextBytes(bytes);
        return base64Url(bytes);
    }

    private static String base64Url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static boolean constantTimeEquals(String expected, String actual) {
        if (expected == null || actual == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8)
        );
    }

    private static String readRequestLine(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        int previous = -1;
        int current;
        while ((current = input.read()) != -1) {
            output.write(current);
            if (output.size() > 16384) {
                throw new IOException("登录回调请求过大");
            }
            if (previous == '\r' && current == '\n') {
                break;
            }
            previous = current;
        }
        String line = output.toString(StandardCharsets.UTF_8.name()).trim();
        if (line.isEmpty()) {
            throw new IOException("登录回调请求为空");
        }
        return line;
    }

    private static void writeHtml(OutputStream output, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String reason = status == 200 ? "OK" : "ERROR";
        String headers = "HTTP/1.1 " + status + " " + reason + "\r\n"
                + "Content-Type: text/html; charset=utf-8\r\n"
                + "Content-Length: " + bytes.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        output.write(headers.getBytes(StandardCharsets.US_ASCII));
        output.write(bytes);
        output.flush();
    }

    private static String successPage() {
        return "<!doctype html><html lang=\"zh-CN\"><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<title>Codex</title><style>"
                + "body{margin:0;background:#181818;color:#f2f2f2;font-family:sans-serif;"
                + "display:grid;place-items:center;min-height:100vh;text-align:center}"
                + "main{max-width:340px;padding:32px}h1{font-size:24px;margin:0 0 12px}"
                + "p{color:#b3b3b3;line-height:1.6}a{display:inline-block;margin-top:24px;"
                + "padding:12px 24px;border-radius:999px;background:#f2f2f2;color:#111;"
                + "text-decoration:none;font-weight:600}</style><main><h1>登录成功</h1>"
                + "<p>OpenAI 账户已连接到 Codex Mobile。</p>"
                + "<a href=\"" + RETURN_URI + "\">返回 Codex</a></main></html>";
    }

    private static String errorPage(String message) {
        String safe = message
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
        return "<!doctype html><html lang=\"zh-CN\"><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<title>Codex</title><style>"
                + "body{margin:0;background:#181818;color:#f2f2f2;font-family:sans-serif;"
                + "display:grid;place-items:center;min-height:100vh;text-align:center}"
                + "main{max-width:340px;padding:32px}h1{font-size:24px;margin:0 0 12px}"
                + "p{color:#b3b3b3;line-height:1.6}</style><main><h1>登录未完成</h1>"
                + "<p>" + safe + "</p></main></html>";
    }

    private static String readApiError(String body, String fallback) {
        try {
            JSONObject json = new JSONObject(body);
            JSONObject error = json.optJSONObject("error");
            if (error != null) {
                String description = error.optString("message");
                if (description.isEmpty()) {
                    description = error.optString("code");
                }
                if (!description.isEmpty()) {
                    return fallback + "：" + description;
                }
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }

    private static String friendlyError(Exception error) {
        String message = error.getMessage();
        if (message == null || message.isEmpty()) {
            return "登录失败，请稍后重试";
        }
        return message;
    }

    private interface Event {
        void run(Listener listener);
    }
}
