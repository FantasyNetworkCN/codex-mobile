package cn.fantasynetwork.codex;

import android.text.Html;
import android.util.Xml;

import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;

import java.io.IOException;
import java.io.StringReader;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

final class WebTools {
    private static final int MAX_FETCH_CHARS = 512 * 1024;
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private WebTools() {
    }

    static String search(String rawQuery, int requestedCount) throws IOException {
        String query = rawQuery == null ? "" : rawQuery.trim();
        if (query.isEmpty()) {
            throw new IOException("搜索内容不能为空");
        }
        int count = Math.max(1, Math.min(10, requestedCount));
        String url = "https://www.bing.com/search?format=rss&q="
                + URLEncoder.encode(query, StandardCharsets.UTF_8.name());
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Accept", "application/rss+xml, application/xml, text/xml");
        headers.put("User-Agent", "Codex-Mobile/0.2");
        HttpTransport.Response response = HttpTransport.request(
                url,
                "GET",
                headers,
                null,
                15_000,
                25_000
        );
        if (!response.isSuccessful()) {
            throw new IOException("Web 搜索失败（HTTP " + response.status + "）");
        }

        JSONArray results = new JSONArray();
        try {
            XmlPullParser parser = Xml.newPullParser();
            parser.setInput(new StringReader(response.body));
            String title = null;
            String link = null;
            String description = null;
            boolean inItem = false;
            int event;
            while ((event = parser.next()) != XmlPullParser.END_DOCUMENT
                    && results.length() < count) {
                if (event == XmlPullParser.START_TAG) {
                    String name = parser.getName();
                    if ("item".equalsIgnoreCase(name)) {
                        inItem = true;
                        title = null;
                        link = null;
                        description = null;
                    } else if (inItem && "title".equalsIgnoreCase(name)) {
                        title = readText(parser);
                    } else if (inItem && "link".equalsIgnoreCase(name)) {
                        link = readText(parser);
                    } else if (inItem && "description".equalsIgnoreCase(name)) {
                        description = readText(parser);
                    }
                } else if (event == XmlPullParser.END_TAG
                        && "item".equalsIgnoreCase(parser.getName())) {
                    if (link != null && !link.isEmpty()) {
                        results.put(new JSONObject()
                                .put("title", plainText(title))
                                .put("url", link.trim())
                                .put("snippet", plainText(description)));
                    }
                    inItem = false;
                }
            }
        } catch (Exception error) {
            throw new IOException("无法解析 Web 搜索结果", error);
        }
        try {
            return new JSONObject()
                    .put("ok", true)
                    .put("query", query)
                    .put("results", results)
                    .toString();
        } catch (Exception error) {
            throw new IOException("无法构建 Web 搜索结果", error);
        }
    }

    static String fetchUrl(String rawUrl, int requestedChars) throws IOException {
        String url = rawUrl == null ? "" : rawUrl.trim();
        if (!url.startsWith("https://")) {
            throw new IOException("只允许抓取 HTTPS URL");
        }
        int maxChars = Math.max(
                1024,
                Math.min(MAX_FETCH_CHARS, requestedChars)
        );
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Accept", "text/html, application/json, text/plain, application/xml");
        headers.put("User-Agent", "Codex-Mobile/0.2");
        HttpTransport.Response response = HttpTransport.request(
                url,
                "GET",
                headers,
                null,
                20_000,
                30_000
        );
        if (!response.isSuccessful()) {
            throw new IOException("网页请求失败（HTTP " + response.status + "）");
        }
        String body = response.body;
        boolean truncated = body.length() > maxChars;
        if (truncated) {
            body = body.substring(0, maxChars);
        }
        try {
            return new JSONObject()
                    .put("ok", true)
                    .put("url", url)
                    .put("truncated", truncated)
                    .put("content", body)
                    .toString();
        } catch (Exception error) {
            throw new IOException("无法构建网页结果", error);
        }
    }

    private static String readText(XmlPullParser parser) throws Exception {
        int depth = parser.getDepth();
        String text = "";
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            int type = parser.getEventType();
            if (type == XmlPullParser.TEXT) {
                text += parser.getText();
            } else if (type == XmlPullParser.END_TAG
                    && parser.getDepth() == depth) {
                break;
            }
        }
        return text;
    }

    private static String plainText(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        String text = Html.fromHtml(
                value,
                Html.FROM_HTML_MODE_LEGACY
        ).toString();
        return WHITESPACE.matcher(text).replaceAll(" ").trim();
    }
}
