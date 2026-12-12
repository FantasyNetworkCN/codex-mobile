package cn.fantasynetwork.codex;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

final class HttpTransport {
    private static final int MAX_RESPONSE_BYTES = 1024 * 1024;

    private HttpTransport() {
    }

    static Response request(
            String url,
            String method,
            Map<String, String> headers,
            byte[] body,
            int connectTimeoutMillis,
            int readTimeoutMillis
    ) throws IOException {
        URL parsed = new URL(url);
        if (!"https".equalsIgnoreCase(parsed.getProtocol())) {
            throw new IOException("仅允许 HTTPS 网络请求");
        }

        HttpURLConnection connection = (HttpURLConnection) parsed.openConnection();
        try {
            connection.setRequestMethod(method);
            connection.setConnectTimeout(connectTimeoutMillis);
            connection.setReadTimeout(readTimeoutMillis);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept-Encoding", "gzip");
            for (Map.Entry<String, String> header : headers.entrySet()) {
                connection.setRequestProperty(header.getKey(), header.getValue());
            }
            if (body != null) {
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(body.length);
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(body);
                }
            }

            int status = connection.getResponseCode();
            InputStream stream = status >= 400
                    ? connection.getErrorStream()
                    : connection.getInputStream();
            String contentEncoding = connection.getHeaderField("Content-Encoding");
            if (stream != null && contentEncoding != null
                    && contentEncoding.toLowerCase(Locale.ROOT).contains("gzip")) {
                stream = new GZIPInputStream(stream);
            }
            String responseBody = stream == null ? "" : readBounded(stream);
            return new Response(status, responseBody);
        } finally {
            connection.disconnect();
        }
    }

    private static String readBounded(InputStream input) throws IOException {
        try (InputStream stream = input;
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = stream.read(buffer)) != -1) {
                total += read;
                if (total > MAX_RESPONSE_BYTES) {
                    throw new IOException("服务器响应过大");
                }
                output.write(buffer, 0, read);
            }
            return output.toString(StandardCharsets.UTF_8.name());
        }
    }

    static final class Response {
        final int status;
        final String body;

        Response(int status, String body) {
            this.status = status;
            this.body = body;
        }

        boolean isSuccessful() {
            return status >= 200 && status < 300;
        }
    }
}
