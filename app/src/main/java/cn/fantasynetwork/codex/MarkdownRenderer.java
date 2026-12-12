package cn.fantasynetwork.codex;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.text.style.UnderlineSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class MarkdownRenderer {
    private static final Pattern INLINE = Pattern.compile(
            "(`[^`]+`|\\*\\*[^*]+\\*\\*|\\[[^]]+]\\([^)]+\\))"
    );
    private static final Pattern LINK = Pattern.compile("\\[([^]]+)]\\(([^)]+)\\)");

    private MarkdownRenderer() {
    }

    static void render(LinearLayout container, String markdown) {
        container.removeAllViews();
        StringBuilder textBlock = new StringBuilder();
        StringBuilder codeBlock = new StringBuilder();
        boolean inCode = false;
        String language = "";

        String[] lines = markdown.split("\\n", -1);
        for (String line : lines) {
            String trimmed = line.trim();
            if (isFence(trimmed)) {
                if (inCode) {
                    flushCodeBlock(container, language, codeBlock.toString());
                    codeBlock.setLength(0);
                    inCode = false;
                    language = "";
                } else {
                    flushTextBlock(container, textBlock.toString());
                    textBlock.setLength(0);
                    inCode = true;
                    language = languageFromFence(trimmed);
                }
                continue;
            }
            if (inCode) {
                if (codeBlock.length() > 0) {
                    codeBlock.append('\n');
                }
                codeBlock.append(line);
            } else {
                if (textBlock.length() > 0) {
                    textBlock.append('\n');
                }
                textBlock.append(line);
            }
        }

        if (inCode) {
            flushCodeBlock(container, language, codeBlock.toString());
        } else {
            flushTextBlock(container, textBlock.toString());
        }
    }

    private static void flushTextBlock(LinearLayout container, String text) {
        String normalized = trimBlankLines(text);
        if (normalized.isEmpty()) {
            return;
        }
        Context context = container.getContext();
        TextView view = new TextView(context);
        view.setTextColor(context.getColor(R.color.codex_text_primary));
        view.setTextSize(15);
        view.setLineSpacing(dp(context, 4), 1f);
        view.setTextIsSelectable(true);
        view.setOnLongClickListener(ignored -> {
            copy(context, view.getText().toString());
            return true;
        });

        SpannableStringBuilder output = new SpannableStringBuilder();
        String[] lines = normalized.split("\\n", -1);
        boolean hasLink = false;
        for (int index = 0; index < lines.length; index++) {
            String line = lines[index];
            int headingLevel = headingLevel(line);
            if (headingLevel > 0) {
                line = line.substring(headingLevel).trim();
            }
            if (line.startsWith("- ") || line.startsWith("* ")) {
                line = "• " + line.substring(2);
            } else if (line.startsWith("> ")) {
                line = "│ " + line.substring(2);
            }
            int start = output.length();
            hasLink |= appendInline(context, output, line);
            if (headingLevel > 0) {
                output.setSpan(
                        new StyleSpan(Typeface.BOLD),
                        start,
                        output.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                );
                if (headingLevel == 1) {
                    output.setSpan(
                            new RelativeSizeSpan(1.18f),
                            start,
                            output.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    );
                }
            }
            if (index < lines.length - 1) {
                output.append('\n');
            }
        }
        view.setText(output);
        if (hasLink) {
            view.setMovementMethod(LinkMovementMethod.getInstance());
            view.setHighlightColor(android.graphics.Color.TRANSPARENT);
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        params.bottomMargin = dp(context, 8);
        container.addView(view, params);
    }

    private static void flushCodeBlock(
            LinearLayout container,
            String language,
            String code
    ) {
        String normalized = code.replace("\r\n", "\n");
        if (normalized.endsWith("\n")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        final String codeText = normalized;
        Context context = container.getContext();

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_code_block);
        card.setPadding(dp(context, 12), dp(context, 8), dp(context, 12), dp(context, 10));

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView languageLabel = new TextView(context);
        languageLabel.setText(language.isEmpty() ? context.getString(R.string.code) : language);
        languageLabel.setTextColor(context.getColor(R.color.codex_text_tertiary));
        languageLabel.setTextSize(10);
        languageLabel.setTypeface(Typeface.MONOSPACE);
        header.addView(languageLabel, new LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
        ));

        TextView copyButton = new TextView(context);
        copyButton.setText(R.string.copy);
        copyButton.setTextColor(context.getColor(R.color.codex_text_secondary));
        copyButton.setTextSize(11);
        copyButton.setPadding(dp(context, 8), dp(context, 4), dp(context, 8), dp(context, 4));
        copyButton.setOnClickListener(ignored -> copy(context, codeText));
        header.addView(copyButton);
        card.addView(header);

        TextView codeView = new TextView(context);
        codeView.setText(codeText);
        codeView.setTextColor(context.getColor(R.color.codex_text_primary));
        codeView.setTextSize(13);
        codeView.setTypeface(Typeface.MONOSPACE);
        codeView.setLineSpacing(dp(context, 2), 1f);
        codeView.setHorizontallyScrolling(true);
        codeView.setTextIsSelectable(true);
        codeView.setOnLongClickListener(ignored -> {
            copy(context, codeText);
            return true;
        });

        HorizontalScrollView scroller = new HorizontalScrollView(context);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setFillViewport(false);
        scroller.addView(codeView, new HorizontalScrollView.LayoutParams(
                HorizontalScrollView.LayoutParams.WRAP_CONTENT,
                HorizontalScrollView.LayoutParams.WRAP_CONTENT
        ));
        LinearLayout.LayoutParams scrollerParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        scrollerParams.topMargin = dp(context, 6);
        card.addView(scroller, scrollerParams);

        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        cardParams.bottomMargin = dp(context, 10);
        container.addView(card, cardParams);
    }

    private static boolean appendInline(
            Context context,
            SpannableStringBuilder output,
            String text
    ) {
        Matcher matcher = INLINE.matcher(text);
        int cursor = 0;
        boolean hasLink = false;
        while (matcher.find()) {
            output.append(text.substring(cursor, matcher.start()));
            String token = matcher.group();
            if (token.startsWith("`")) {
                int start = output.length();
                output.append(token, 1, token.length() - 1);
                int end = output.length();
                output.setSpan(
                        new TypefaceSpan("monospace"),
                        start,
                        end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                );
                output.setSpan(
                        new android.text.style.BackgroundColorSpan(
                                context.getColor(R.color.codex_surface_elevated)
                        ),
                        start,
                        end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                );
            } else if (token.startsWith("**")) {
                int start = output.length();
                output.append(token, 2, token.length() - 2);
                output.setSpan(
                        new StyleSpan(Typeface.BOLD),
                        start,
                        output.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                );
            } else {
                Matcher link = LINK.matcher(token);
                if (link.matches()) {
                    String label = link.group(1);
                    String url = link.group(2);
                    int start = output.length();
                    output.append(label);
                    int end = output.length();
                    output.setSpan(
                            new UnderlineSpan(),
                            start,
                            end,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    );
                    output.setSpan(
                            new LinkSpan(url),
                            start,
                            end,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    );
                    hasLink = true;
                } else {
                    output.append(token);
                }
            }
            cursor = matcher.end();
        }
        output.append(text.substring(cursor));
        return hasLink;
    }

    private static boolean isFence(String line) {
        return line.startsWith("```") || line.startsWith("~~~");
    }

    private static String languageFromFence(String line) {
        String marker = line.substring(0, 3);
        return line.substring(marker.length()).trim();
    }

    private static int headingLevel(String line) {
        int level = 0;
        while (level < line.length() && level < 3 && line.charAt(level) == '#') {
            level++;
        }
        if (level > 0 && level < line.length() && line.charAt(level) == ' ') {
            return level;
        }
        return 0;
    }

    private static String trimBlankLines(String text) {
        String value = text.replace("\r\n", "\n");
        while (value.startsWith("\n")) {
            value = value.substring(1);
        }
        while (value.endsWith("\n")) {
            value = value.substring(0, value.length() - 1);
        }
        return value.trim();
    }

    private static void copy(Context context, String text) {
        ClipboardManager clipboard = (ClipboardManager) context.getSystemService(
                Context.CLIPBOARD_SERVICE
        );
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("Codex", text));
            Toast.makeText(context, R.string.copied, Toast.LENGTH_SHORT).show();
        }
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private static final class LinkSpan extends ClickableSpan {
        private final String url;

        LinkSpan(String url) {
            this.url = url;
        }

        @Override
        public void updateDrawState(TextPaint paint) {
            paint.setColor(0xFF74B9FF);
            paint.setUnderlineText(true);
        }

        @Override
        public void onClick(View widget) {
            android.content.Intent intent = new android.content.Intent(
                    android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse(url)
            );
            widget.getContext().startActivity(intent);
        }
    }
}
