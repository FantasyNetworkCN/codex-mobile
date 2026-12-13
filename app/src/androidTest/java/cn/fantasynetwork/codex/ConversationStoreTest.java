package cn.fantasynetwork.codex;

import static org.junit.Assert.assertEquals;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

@RunWith(AndroidJUnit4.class)
public class ConversationStoreTest {
    private static final String DATABASE = "conversation_store_test.db";
    private Context context;
    private ConversationStore store;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        context.deleteDatabase(DATABASE);
        store = new ConversationStore(context, DATABASE);
    }

    @After
    public void tearDown() {
        store.close();
        context.deleteDatabase(DATABASE);
    }

    @Test
    public void branchStopsAtSelectedMessageAndEditTruncatesTail() {
        store.createConversation("source", "first", "model");
        long first = store.appendMessage("source", "user", "first", null);
        long second = store.appendMessage("source", "assistant", "answer", null);
        store.appendMessage("source", "user", "later", null);

        store.branchConversation("source", second, "branch");
        List<ConversationStore.StoredMessage> branched = store.loadMessages("branch");
        assertEquals(2, branched.size());
        assertEquals(first, branched.get(0).id);
        assertEquals(second, branched.get(1).id);
        assertEquals(3, store.loadMessages("source").size());

        store.truncateMessagesFrom("source", second);
        List<ConversationStore.StoredMessage> remaining = store.loadMessages("source");
        assertEquals(1, remaining.size());
        assertEquals("first", remaining.get(0).content);
    }
}
