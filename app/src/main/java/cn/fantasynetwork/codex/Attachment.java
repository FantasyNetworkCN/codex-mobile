package cn.fantasynetwork.codex;

import android.net.Uri;

import org.json.JSONObject;

import java.util.List;
import java.util.Locale;

final class Attachment {
    final Uri uri;
    final String name;
    final String mimeType;
    final long size;

    Attachment(Uri uri, String name, String mimeType, long size) {
        this.uri = uri;
        this.name = name == null || name.isEmpty() ? "attachment" : name;
        this.mimeType = mimeType == null ? "" : mimeType;
        this.size = Math.max(0L, size);
    }

    boolean isImage() {
        return mimeType.toLowerCase(Locale.ROOT).startsWith("image/");
    }

    JSONObject toJson() {
        try {
            return new JSONObject()
                    .put("uri", uri.toString())
                    .put("name", name)
                    .put("mime", mimeType)
                    .put("size", size);
        } catch (Exception ignored) {
            return new JSONObject();
        }
    }

    static Attachment fromJson(JSONObject json) {
        if (json == null) {
            return null;
        }
        String rawUri = json.optString("uri");
        if (rawUri.isEmpty()) {
            return null;
        }
        try {
            return new Attachment(
                    Uri.parse(rawUri),
                    json.optString("name"),
                    json.optString("mime"),
                    json.optLong("size")
            );
        } catch (Exception ignored) {
            return null;
        }
    }

    static String summary(List<Attachment> attachments) {
        if (attachments == null || attachments.isEmpty()) {
            return "";
        }
        if (attachments.size() == 1) {
            return attachments.get(0).name;
        }
        return attachments.size() + " 个附件";
    }
}
