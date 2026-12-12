package cn.fantasynetwork.codex;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedDispatcher;

public final class MainActivity extends Activity {
    private View drawerScrim;
    private LinearLayout drawer;
    private EditText promptInput;
    private ImageButton sendButton;
    private View emptyState;
    private LinearLayout messageList;
    private ScrollView conversationScroll;
    private boolean drawerOpen;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        drawerScrim = findViewById(R.id.drawer_scrim);
        drawer = findViewById(R.id.drawer);
        promptInput = findViewById(R.id.prompt_input);
        sendButton = findViewById(R.id.send_button);
        emptyState = findViewById(R.id.empty_state);
        messageList = findViewById(R.id.message_list);
        conversationScroll = findViewById(R.id.conversation_scroll);

        findViewById(R.id.menu_button).setOnClickListener(view -> {
            if (drawerOpen) {
                closeDrawer();
            } else {
                openDrawer();
            }
        });
        findViewById(R.id.close_drawer_button).setOnClickListener(view -> closeDrawer());
        drawerScrim.setOnClickListener(view -> closeDrawer());
        findViewById(R.id.new_chat_button).setOnClickListener(view -> startNewChat());
        findViewById(R.id.search_button).setOnClickListener(view -> focusComposer());
        findViewById(R.id.plus_button).setOnClickListener(view -> focusComposer());
        findViewById(R.id.notifications_button).setOnClickListener(view ->
                Toast.makeText(this, R.string.no_notifications, Toast.LENGTH_SHORT).show()
        );
        findViewById(R.id.settings_button).setOnClickListener(view -> {
            closeDrawer();
            Toast.makeText(this, R.string.settings_coming_soon, Toast.LENGTH_SHORT).show();
        });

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
        updateSendButton();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    () -> {
                        if (drawerOpen) {
                            closeDrawer();
                        } else {
                            finish();
                        }
                    }
            );
        }
    }

    private void updateSendButton() {
        boolean canSend = !promptInput.getText().toString().trim().isEmpty();
        sendButton.setEnabled(canSend);
        sendButton.setImageResource(
                canSend ? R.drawable.ic_arrow_up_dark : R.drawable.ic_arrow_up_light
        );
    }

    private void submitLocalMessage() {
        String message = promptInput.getText().toString().trim();
        if (message.isEmpty()) {
            return;
        }

        emptyState.setVisibility(View.GONE);
        conversationScroll.setVisibility(View.VISIBLE);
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
        bubble.setBackgroundResource(R.drawable.bg_message_user);

        int horizontalPadding = dp(14);
        bubble.setPadding(horizontalPadding, dp(10), horizontalPadding, dp(10));
        bubble.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.84f));

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        params.gravity = Gravity.END;
        params.setMargins(0, dp(8), 0, dp(8));
        messageList.addView(bubble, params);
    }

    private void startNewChat() {
        messageList.removeAllViews();
        conversationScroll.setVisibility(View.GONE);
        emptyState.setVisibility(View.VISIBLE);
        promptInput.setText("");
        closeDrawer();
        focusComposer();
    }

    private void focusComposer() {
        promptInput.requestFocus();
        promptInput.postDelayed(() -> {
            InputMethodManager keyboard = getSystemService(InputMethodManager.class);
            if (keyboard != null) {
                keyboard.showSoftInput(promptInput, InputMethodManager.SHOW_IMPLICIT);
            }
        }, 180);
    }

    private void openDrawer() {
        if (drawerOpen) {
            return;
        }
        drawerOpen = true;
        drawerScrim.setAlpha(0f);
        drawerScrim.setVisibility(View.VISIBLE);
        drawer.setVisibility(View.VISIBLE);
        drawer.post(() -> {
            drawer.setTranslationX(-drawer.getWidth());
            drawer.animate().translationX(0f).setDuration(180).start();
            drawerScrim.animate().alpha(1f).setDuration(180).start();
        });
    }

    private void closeDrawer() {
        if (!drawerOpen) {
            return;
        }
        drawerOpen = false;
        drawer.animate()
                .translationX(-drawer.getWidth())
                .setDuration(160)
                .withEndAction(() -> drawer.setVisibility(View.GONE))
                .start();
        drawerScrim.animate()
                .alpha(0f)
                .setDuration(160)
                .withEndAction(() -> drawerScrim.setVisibility(View.GONE))
                .start();
    }

    @Override
    @SuppressLint("GestureBackNavigation")
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (drawerOpen) {
            closeDrawer();
            return;
        }
        super.onBackPressed();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
