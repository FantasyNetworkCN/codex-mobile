package cn.fantasynetwork.codex;

import android.annotation.SuppressLint;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

final class ProjectStore {
    private static final String PREFS = "codex_project";
    private static final String KEY_URI = "tree_uri";
    private static final String KEY_NAME = "display_name";

    private ProjectStore() {
    }

    static Project load(Context context) {
        SharedPreferences preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String uri = preferences.getString(KEY_URI, null);
        String name = preferences.getString(KEY_NAME, null);
        if (uri == null || name == null) {
            return null;
        }
        return new Project(Uri.parse(uri), name);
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
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_URI, treeUri.toString())
                .putString(KEY_NAME, name)
                .apply();
        return new Project(treeUri, name);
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
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply();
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
