package cn.fantasynetwork.codex;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

final class ConversationStore extends SQLiteOpenHelper {
    private static final String DATABASE_NAME = "codex_mobile.db";
    private static final int DATABASE_VERSION = 2;

    ConversationStore(Context context) {
        this(context, DATABASE_NAME);
    }

    ConversationStore(Context context, String databaseName) {
        super(context.getApplicationContext(), databaseName, null, DATABASE_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase database) {
        database.execSQL(
                "CREATE TABLE conversations ("
                        + "id TEXT PRIMARY KEY,"
                        + "title TEXT NOT NULL,"
                        + "preview TEXT NOT NULL,"
                        + "model TEXT NOT NULL,"
                        + "created_at INTEGER NOT NULL,"
                        + "updated_at INTEGER NOT NULL,"
                        + "pinned INTEGER NOT NULL DEFAULT 0,"
                        + "metadata TEXT NOT NULL DEFAULT '{}'"
                        + ")"
        );
        database.execSQL(
                "CREATE TABLE messages ("
                        + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                        + "conversation_id TEXT NOT NULL,"
                        + "role TEXT NOT NULL,"
                        + "content TEXT NOT NULL,"
                        + "reasoning TEXT,"
                        + "metadata TEXT NOT NULL DEFAULT '{}',"
                        + "created_at INTEGER NOT NULL"
                        + ")"
        );
        database.execSQL(
                "CREATE INDEX messages_conversation_idx "
                        + "ON messages(conversation_id, id)"
        );
        database.execSQL(
                "CREATE INDEX conversations_updated_idx "
                        + "ON conversations(pinned DESC, updated_at DESC)"
        );
    }

    @Override
    public void onUpgrade(SQLiteDatabase database, int oldVersion, int newVersion) {
        database.execSQL("DROP TABLE IF EXISTS messages");
        database.execSQL("DROP TABLE IF EXISTS conversations");
        onCreate(database);
    }

    static String newConversationId() {
        return "conversation_" + UUID.randomUUID();
    }

    void createConversation(String id, String firstMessage, String model) {
        long now = System.currentTimeMillis();
        ContentValues values = new ContentValues();
        values.put("id", id);
        values.put("title", titleFrom(firstMessage));
        values.put("preview", firstMessage);
        values.put("model", model);
        values.put("created_at", now);
        values.put("updated_at", now);
        values.put("pinned", 0);
        values.put("metadata", "{}");
        getWritableDatabase().insertWithOnConflict(
                "conversations",
                null,
                values,
                SQLiteDatabase.CONFLICT_IGNORE
        );
    }

    long appendMessage(
            String conversationId,
            String role,
            String content,
            String reasoning
    ) {
        return appendMessage(conversationId, role, content, reasoning, null);
    }

    long appendMessage(
            String conversationId,
            String role,
            String content,
            String reasoning,
            JSONObject metadata
    ) {
        long now = System.currentTimeMillis();
        ContentValues message = new ContentValues();
        message.put("conversation_id", conversationId);
        message.put("role", role);
        message.put("content", content);
        message.put("reasoning", reasoning);
        message.put("metadata", metadata == null ? "{}" : metadata.toString());
        message.put("created_at", now);
        long messageId = getWritableDatabase().insert("messages", null, message);

        ContentValues conversation = new ContentValues();
        conversation.put("preview", normalizePreview(content));
        conversation.put("updated_at", now);
        getWritableDatabase().update(
                "conversations",
                conversation,
                "id = ?",
                new String[]{conversationId}
        );
        return messageId;
    }

    boolean updateTitleIfCurrent(
            String conversationId,
            String expectedTitle,
            String generatedTitle
    ) {
        String normalized = normalizedTitle(generatedTitle);
        if (normalized.isEmpty()) {
            return false;
        }
        ContentValues values = new ContentValues();
        values.put("title", normalized);
        return getWritableDatabase().update(
                "conversations",
                values,
                "id = ? AND title = ?",
                new String[]{conversationId, expectedTitle}
        ) > 0;
    }

    List<ConversationSummary> listConversations(boolean pinned) {
        List<ConversationSummary> result = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().query(
                "conversations",
                new String[]{"id", "title", "preview", "model", "updated_at", "pinned"},
                "pinned = ?",
                new String[]{pinned ? "1" : "0"},
                null,
                null,
                "updated_at DESC",
                pinned ? null : "50"
        )) {
            while (cursor.moveToNext()) {
                result.add(readSummary(cursor));
            }
        }
        return result;
    }

    List<ConversationSummary> searchConversations(String rawQuery) {
        String query = "%" + rawQuery.trim() + "%";
        List<ConversationSummary> result = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT DISTINCT c.id, c.title, c.preview, c.model, c.updated_at, c.pinned "
                        + "FROM conversations c "
                        + "LEFT JOIN messages m ON m.conversation_id = c.id "
                        + "WHERE c.title LIKE ? OR c.preview LIKE ? OR m.content LIKE ? "
                        + "ORDER BY c.pinned DESC, c.updated_at DESC LIMIT 50",
                new String[]{query, query, query}
        )) {
            while (cursor.moveToNext()) {
                result.add(readSummary(cursor));
            }
        }
        return result;
    }

    List<StoredMessage> loadMessages(String conversationId) {
        List<StoredMessage> result = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().query(
                "messages",
                new String[]{"id", "role", "content", "reasoning", "metadata", "created_at"},
                "conversation_id = ?",
                new String[]{conversationId},
                null,
                null,
                "id ASC"
        )) {
            while (cursor.moveToNext()) {
                result.add(readMessage(cursor));
            }
        }
        return result;
    }

    List<StoredMessage> loadMessagePage(String conversationId, int limit) {
        return loadMessagePage(conversationId, null, limit);
    }

    List<StoredMessage> loadMessagePageBefore(
            String conversationId,
            long beforeMessageId,
            int limit
    ) {
        return loadMessagePage(conversationId, beforeMessageId, limit);
    }

    boolean hasMessagesBefore(String conversationId, long beforeMessageId) {
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT 1 FROM messages WHERE conversation_id = ? AND id < ? LIMIT 1",
                new String[]{conversationId, Long.toString(beforeMessageId)}
        )) {
            return cursor.moveToFirst();
        }
    }

    List<StoredMessage> loadConversationContext(String conversationId) {
        List<StoredMessage> result = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT id, role, content, '' AS reasoning,"
                        + " CASE WHEN role = 'user' THEN metadata ELSE '{}' END AS metadata,"
                        + " created_at FROM messages"
                        + " WHERE conversation_id = ? ORDER BY id ASC",
                new String[]{conversationId}
        )) {
            while (cursor.moveToNext()) {
                result.add(readMessage(cursor));
            }
        }
        return result;
    }

    private List<StoredMessage> loadMessagePage(
            String conversationId,
            Long beforeMessageId,
            int limit
    ) {
        List<StoredMessage> result = new ArrayList<>();
        String selection = beforeMessageId == null
                ? "conversation_id = ?"
                : "conversation_id = ? AND id < ?";
        String[] arguments = beforeMessageId == null
                ? new String[]{conversationId}
                : new String[]{conversationId, Long.toString(beforeMessageId)};
        try (Cursor cursor = getReadableDatabase().query(
                "messages",
                new String[]{"id", "role", "content", "reasoning", "metadata", "created_at"},
                selection,
                arguments,
                null,
                null,
                "id DESC",
                Integer.toString(Math.max(1, limit))
        )) {
            while (cursor.moveToNext()) {
                result.add(0, readMessage(cursor));
            }
        }
        return result;
    }

    private static StoredMessage readMessage(Cursor cursor) {
        return new StoredMessage(
                cursor.getLong(0),
                cursor.getString(1),
                cursor.getString(2),
                cursor.isNull(3) ? "" : cursor.getString(3),
                cursor.isNull(4) ? "{}" : cursor.getString(4),
                cursor.getLong(5)
        );
    }

    JSONObject loadConversationMetadata(String conversationId) {
        try (Cursor cursor = getReadableDatabase().query(
                "conversations",
                new String[]{"metadata"},
                "id = ?",
                new String[]{conversationId},
                null,
                null,
                null,
                "1"
        )) {
            if (cursor.moveToFirst()) {
                return new JSONObject(cursor.isNull(0) ? "{}" : cursor.getString(0));
            }
        } catch (Exception ignored) {
        }
        return new JSONObject();
    }

    ConversationSummary loadConversation(String conversationId) {
        try (Cursor cursor = getReadableDatabase().query(
                "conversations",
                new String[]{"id", "title", "preview", "model", "updated_at", "pinned"},
                "id = ?",
                new String[]{conversationId},
                null,
                null,
                null,
                "1"
        )) {
            return cursor.moveToFirst() ? readSummary(cursor) : null;
        }
    }

    void updateTitle(String conversationId, String title) {
        String normalized = normalizedTitle(title);
        if (normalized.isEmpty()) {
            return;
        }
        ContentValues values = new ContentValues();
        values.put("title", normalized);
        getWritableDatabase().update(
                "conversations", values, "id = ?", new String[]{conversationId}
        );
    }

    void updateConversationMetadata(String conversationId, JSONObject metadata) {
        ContentValues values = new ContentValues();
        values.put("metadata", metadata == null ? "{}" : metadata.toString());
        getWritableDatabase().update(
                "conversations",
                values,
                "id = ?",
                new String[]{conversationId}
        );
    }

    void togglePinned(String conversationId) {
        getWritableDatabase().execSQL(
                "UPDATE conversations SET pinned = CASE pinned WHEN 1 THEN 0 ELSE 1 END "
                        + "WHERE id = ?",
                new Object[]{conversationId}
        );
    }

    void deleteConversation(String conversationId) {
        SQLiteDatabase database = getWritableDatabase();
        database.beginTransaction();
        try {
            database.delete(
                    "messages",
                    "conversation_id = ?",
                    new String[]{conversationId}
            );
            database.delete(
                    "conversations",
                    "id = ?",
                    new String[]{conversationId}
            );
            database.setTransactionSuccessful();
        } finally {
            database.endTransaction();
        }
    }

    String branchConversation(String sourceId, long throughMessageId, String branchId) {
        SQLiteDatabase database = getWritableDatabase();
        long now = System.currentTimeMillis();
        database.beginTransaction();
        try {
            database.execSQL(
                    "INSERT INTO conversations "
                            + "(id,title,preview,model,created_at,updated_at,pinned,metadata) "
                            + "SELECT ?,title || ' · 分支',preview,model,?,?,0,metadata "
                            + "FROM conversations WHERE id = ?",
                    new Object[]{branchId, now, now, sourceId}
            );
            database.execSQL(
                    "INSERT INTO messages "
                            + "(conversation_id,role,content,reasoning,metadata,created_at) "
                            + "SELECT ?,role,content,reasoning,metadata,created_at "
                            + "FROM messages WHERE conversation_id = ? AND id <= ? ORDER BY id",
                    new Object[]{branchId, sourceId, throughMessageId}
            );
            database.execSQL(
                    "UPDATE conversations SET preview = COALESCE(("
                            + "SELECT content FROM messages WHERE conversation_id = ? "
                            + "ORDER BY id DESC LIMIT 1), '') WHERE id = ?",
                    new Object[]{branchId, branchId}
            );
            database.setTransactionSuccessful();
            return branchId;
        } finally {
            database.endTransaction();
        }
    }

    void truncateMessagesFrom(String conversationId, long firstMessageId) {
        getWritableDatabase().delete(
                "messages",
                "conversation_id = ? AND id >= ?",
                new String[]{conversationId, Long.toString(firstMessageId)}
        );
    }

    private static ConversationSummary readSummary(Cursor cursor) {
        return new ConversationSummary(
                cursor.getString(0),
                cursor.getString(1),
                cursor.getString(2),
                cursor.getString(3),
                cursor.getLong(4),
                cursor.getInt(5) == 1
        );
    }

    static String titleFrom(String message) {
        return normalizedTitle(message);
    }

    private static String normalizedTitle(String message) {
        String normalized = message == null
                ? ""
                : message.replaceAll("\\s+", " ").trim();
        if (normalized.length() <= 60) {
            return normalized;
        }
        return normalized.substring(0, 60).trim() + "…";
    }

    private static String normalizePreview(String message) {
        String normalized = message.replaceAll("\\s+", " ").trim();
        if (normalized.length() <= 120) {
            return normalized;
        }
        return normalized.substring(0, 120).trim() + "…";
    }

    static final class ConversationSummary {
        final String id;
        final String title;
        final String preview;
        final String model;
        final long updatedAt;
        final boolean pinned;

        ConversationSummary(
                String id,
                String title,
                String preview,
                String model,
                long updatedAt,
                boolean pinned
        ) {
            this.id = id;
            this.title = title;
            this.preview = preview;
            this.model = model;
            this.updatedAt = updatedAt;
            this.pinned = pinned;
        }
    }

    static final class StoredMessage {
        final long id;
        final String role;
        final String content;
        final String reasoning;
        final String metadata;
        final long createdAt;

        StoredMessage(
                long id,
                String role,
                String content,
                String reasoning,
                String metadata,
                long createdAt
        ) {
            this.id = id;
            this.role = role;
            this.content = content;
            this.reasoning = reasoning;
            this.metadata = metadata;
            this.createdAt = createdAt;
        }
    }
}
