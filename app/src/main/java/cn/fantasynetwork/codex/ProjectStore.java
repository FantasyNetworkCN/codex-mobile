package cn.fantasynetwork.codex;

import android.annotation.SuppressLint;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import org.json.JSONObject;

final class ProjectStore {
    private static final String PREFS = "codex_project";
    private static final String KEY_URI = "tree_uri";
    private static final String KEY_NAME = "display_name";

    private ProjectStore() {
    }

    static Project load(Context context) {
        String stored = null;
        try {
            stored = SettingsFileStore.read(context, SettingsFileStore.PROJECT);
        } catch (Exception ignored) {
        }
        String uri = null;
        String name = null;
        if (stored != null) {
            try {
                JSONObject json = new JSONObject(stored);
                uri = json.optString("uri");
                name = json.optString("name");
            } catch (Exception ignored) {
            }
        } else {
            SharedPreferences preferences = context.getSharedPreferences(
                    PREFS,
                    Context.MODE_PRIVATE
            );
            uri = preferences.getString(KEY_URI, null);
            name = preferences.getString(KEY_NAME, null);
            if (uri != null && name != null) {
                save(context, new Project(Uri.parse(uri), name));
                preferences.edit().clear().apply();
            }
        }
        if (uri == null || name == null) {
            return null;
        }
        return new Project(Uri.parse(uri), name);
    }

    private static void save(Context context, Project project) {
        try {
            SettingsFileStore.write(
                    context,
                    SettingsFileStore.PROJECT,
                    new JSONObject()
                            .put("uri", project.uri.toString())
                            .put("name", project.name)
                            .toString()
            );
        } catch (Exception error) {
            throw new IllegalStateException("无法保存项目设置", error);
        }
    }

    @SuppressLint("WrongConstant")
    static Project saveFromTreeUri(Context context, Intent intent) {
        Uri treeUri = intent.getData();
        if (treeUri == null) {
            return null;
        }
        int flags = intent.getFlags()
                & (Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        context.getContentResolver().takePersistableUriPermission(treeUri, flags);
        String name = queryDisplayName(context.getContentResolver(), treeUri);
        Project project = new Project(treeUri, name);
        save(context, project);
        return project;
    }

    static void clear(Context context) {
        Project project = load(context);
        if (project != null) {
            try {
                context.getContentResolver().releasePersistableUriPermission(
                        project.uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                );
            } catch (SecurityException ignored) {
            }
        }
        try {
            SettingsFileStore.write(context, SettingsFileStore.PROJECT, null);
        } catch (Exception ignored) {
        }
    }

    private static String queryDisplayName(ContentResolver resolver, Uri treeUri) {
        String documentId = DocumentsContract.getTreeDocumentId(treeUri);
        Uri documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId);
        try (Cursor cursor = resolver.query(
                documentUri,
                new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},
                null,
                null,
                null
        )) {
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getString(0);
            }
        } catch (Exception ignored) {
        }
        return documentId;
    }

    static final class Project {
        final Uri uri;
        final String name;

        Project(Uri uri, String name) {
            this.uri = uri;
            this.name = name;
        }
    }
}
