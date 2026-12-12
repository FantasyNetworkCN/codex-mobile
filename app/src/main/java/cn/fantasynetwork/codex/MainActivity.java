package cn.fantasynetwork.codex;

import android.app.Activity;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class MainActivity extends Activity {
    private EditText promptInput;
    private ImageButton sendButton;
    private View emptyState;
    private LinearLayout messageList;
    private ScrollView conversationScroll;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        promptInput = findViewById(R.id.prompt_input);
        sendButton = findViewById(R.id.send_button);
        emptyState = findViewById(R.id.empty_state);
        messageList = findViewById(R.id.message_list);
        conversationScroll = findViewById(R.id.conversation_scroll);

        promptInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence text, int start, int before, int count) {
                updateSendButton();
            }

            @Override
            public void afterTextChanged(Editable text) {
            }
        });

        sendButton.setOnClickListener(view -> submitLocalMessage());
        promptInput.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submitLocalMessage();
                return true;
            }
            return false;
        });
    }

    private void updateSendButton() {
        boolean canSend = !promptInput.getText().toString().trim().isEmpty();
        sendButton.setEnabled(canSend);
        sendButton.setAlpha(canSend ? 1f : 0.55f);
    }

    private void submitLocalMessage() {
        String message = promptInput.getText().toString().trim();
        if (message.isEmpty()) {
            return;
        }

        emptyState.setVisibility(View.GONE);
        addUserMessage(message);
        promptInput.setText("");
        conversationScroll.post(() -> conversationScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void addUserMessage(String message) {
        TextView bubble = new TextView(this);
        bubble.setText(message);
        bubble.setTextColor(getColor(R.color.codex_text_primary));
        bubble.setTextSize(15);
        bubble.setLineSpacing(dp(3), 1f);
        bubble.setBackgroundResource(R.drawable.bg_user_message);

        int horizontalPadding = dp(14);
        bubble.setPadding(horizontalPadding, dp(10), horizontalPadding, dp(10));
        bubble.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.82f));

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        params.gravity = Gravity.END;
        params.setMargins(0, dp(8), 0, dp(8));
        messageList.addView(bubble, params);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
