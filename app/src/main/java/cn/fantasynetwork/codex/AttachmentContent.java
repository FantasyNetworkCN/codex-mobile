package cn.fantasynetwork.codex;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

final class AttachmentContent {
    private static final int MAX_IMAGE_BYTES = 30 * 1024 * 1024;
    private static final int MAX_FILE_BYTES = 30 * 1024 * 1024;
    private static final int MAX_TEXT_BYTES = 512 * 1024;
    private static final int MAX_PDF_PAGES = 8;
    private static final int MAX_PDF_EDGE = 1800;

    private AttachmentContent() {
    }

    static void prepareMessages(Context context, List<CompatibleApiClient.Message> messages)
            throws IOException {
        for (CompatibleApiClient.Message message : messages) {
            if (message.contentParts == null
                    && message.attachments != null
                    && !message.attachments.isEmpty()) {
                message.contentParts = toContentParts(
                        context,
                        message.content,
                        message.attachments
                );
            }
        }
    }

    static JSONArray toContentParts(
            Context context,
            String text,
            List<Attachment> attachments
    ) throws IOException {
        try {
            JSONArray parts = new JSONArray();
            if (text != null && !text.isEmpty()) {
                parts.put(new JSONObject()
                        .put("type", "text")
                        .put("text", text));
            }
            if (attachments == null) {
                return parts;
            }
            for (Attachment attachment : attachments) {
                appendAttachment(context.getContentResolver(), parts, attachment);
            }
            return parts;
        } catch (IOException error) {
            throw error;
        } catch (Exception error) {
            throw new IOException("无法读取附件", error);
        }
    }

    private static void appendAttachment(
            ContentResolver resolver,
            JSONArray parts,
            Attachment attachment
    ) throws Exception {
        String mime = attachment.mimeType.toLowerCase(Locale.ROOT);
        if (attachment.isImage()) {
            appendDataUrlPart(
                    parts,
                    attachment,
                    "image_url",
                    readBytes(resolver, attachment.uri, MAX_IMAGE_BYTES),
                    true
            );
            return;
        }
        if ("application/pdf".equals(mime)) {
            appendPdf(resolver, parts, attachment);
            return;
        }
        if (isTextMime(mime) || isTextExtension(attachment.name)) {
            String content = new String(
                    readBytes(resolver, attachment.uri, MAX_TEXT_BYTES),
                    StandardCharsets.UTF_8
            );
            parts.put(new JSONObject()
                    .put("type", "text")
                    .put("text", "\n\n[附件：" + attachment.name + "]\n"
                            + content
                            + "\n[/附件]"));
            return;
        }
        appendDataUrlPart(
                parts,
                attachment,
                "file",
                readBytes(resolver, attachment.uri, MAX_FILE_BYTES),
                false
        );
    }

    private static void appendPdf(
            ContentResolver resolver,
            JSONArray parts,
            Attachment attachment
    ) throws Exception {
        try (ParcelFileDescriptor descriptor = resolver.openFileDescriptor(
                attachment.uri,
                "r"
        )) {
            if (descriptor == null) {
                throw new IOException("无法打开 PDF：" + attachment.name);
            }
            try (PdfRenderer renderer = new PdfRenderer(descriptor)) {
                int count = Math.min(renderer.getPageCount(), MAX_PDF_PAGES);
                for (int index = 0; index < count; index++) {
                    try (PdfRenderer.Page page = renderer.openPage(index)) {
                        float scale = Math.min(
                                1f,
                                (float) MAX_PDF_EDGE / Math.max(page.getWidth(), page.getHeight())
                        );
                        int width = Math.max(1, Math.round(page.getWidth() * scale));
                        int height = Math.max(1, Math.round(page.getHeight() * scale));
                        Bitmap bitmap = Bitmap.createBitmap(
                                width,
                                height,
                                Bitmap.Config.ARGB_8888
                        );
                        bitmap.eraseColor(Color.WHITE);
                        page.render(
                                bitmap,
                                null,
                                null,
                                PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                        );
                        ByteArrayOutputStream output = new ByteArrayOutputStream();
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 86, output);
                        bitmap.recycle();
                        parts.put(new JSONObject()
                                .put("type", "text")
                                .put("text", "[PDF 页面 " + (index + 1) + "/" + count
                                        + "：" + attachment.name + "]"));
                        parts.put(new JSONObject()
                                .put("type", "image_url")
                                .put("image_url", new JSONObject()
                                        .put("url", "data:image/jpeg;base64,"
                                                + Base64.encodeToString(
                                                output.toByteArray(),
                                                Base64.NO_WRAP
                                        ))));
                    }
                }
                if (renderer.getPageCount() > MAX_PDF_PAGES) {
                    parts.put(new JSONObject()
                            .put("type", "text")
                            .put("text", "[PDF 仅发送前 " + MAX_PDF_PAGES + " 页]"));
                }
            }
        }
    }

    private static void appendDataUrlPart(
            JSONArray parts,
            Attachment attachment,
            String type,
            byte[] bytes,
            boolean image
    ) throws Exception {
        String mime = attachment.mimeType.isEmpty()
                ? (image ? "image/jpeg" : "application/octet-stream")
                : attachment.mimeType;
        String data = "data:" + mime + ";base64,"
                + Base64.encodeToString(bytes, Base64.NO_WRAP);
        if (image) {
            parts.put(new JSONObject()
                    .put("type", "image_url")
                    .put("image_url", new JSONObject().put("url", data)));
        } else {
            parts.put(new JSONObject()
                    .put("type", "file")
                    .put("file", new JSONObject()
                            .put("filename", attachment.name)
                            .put("file_data", data)));
        }
    }

    private static byte[] readBytes(ContentResolver resolver, Uri uri, int maxBytes)
            throws IOException {
        try (InputStream input = resolver.openInputStream(uri)) {
            if (input == null) {
                throw new IOException("无法读取附件");
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new IOException("附件过大");
                }
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        }
    }

    private static boolean isTextMime(String mime) {
        return mime.startsWith("text/")
                || "application/json".equals(mime)
                || "application/xml".equals(mime)
                || "application/javascript".equals(mime)
                || "application/x-javascript".equals(mime)
                || "application/x-yaml".equals(mime)
                || "application/yaml".equals(mime)
                || "application/x-sh".equals(mime)
                || "application/sql".equals(mime);
    }

    private static boolean isTextExtension(String name) {
        String lower = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".txt")
                || lower.endsWith(".md")
                || lower.endsWith(".json")
                || lower.endsWith(".yaml")
                || lower.endsWith(".yml")
                || lower.endsWith(".xml")
                || lower.endsWith(".csv")
                || lower.endsWith(".tsv")
                || lower.endsWith(".log")
                || lower.endsWith(".java")
                || lower.endsWith(".kt")
                || lower.endsWith(".js")
                || lower.endsWith(".ts")
                || lower.endsWith(".html")
                || lower.endsWith(".css")
                || lower.endsWith(".py")
                || lower.endsWith(".sh")
                || lower.endsWith(".sql")
                || lower.endsWith(".gradle");
    }
}
