package me.botswork.app;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.View;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Basic Markdown -> Spannable for native chat: fenced code blocks,
 * inline code, bold, headings, simple lists/quotes, [text](url)
 * links, bare http(s) URLs, and @bot handles (official / *bot
 * handles route to t.me, same rule as the web chat link fix).
 * Deliberately small; tables/images render as plain text for now.
 */
public final class Markdown {
    public interface LinkHandler { void onLink(String url); }

    private static final Pattern LINK = Pattern.compile("\\[([^\\]]+)\\]\\((https?://[^)\\s]+)\\)");
    private static final Pattern BARE_URL = Pattern.compile("https?://[^\\s<>\"')\\]]+");
    private static final Pattern BOLD = Pattern.compile("\\*\\*([^*]+)\\*\\*");
    private static final Pattern INLINE_CODE = Pattern.compile("`([^`\\n]+)`");
    private static final Pattern HANDLE = Pattern.compile("@([A-Za-z][A-Za-z0-9_]{3,31})");

    private Markdown() {}

    public static CharSequence render(String text, final Ui ui, final LinkHandler handler) {
        if (text == null) text = "";
        SpannableStringBuilder out = new SpannableStringBuilder();
        String[] lines = text.split("\n", -1);
        boolean inCode = false;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line.trim().startsWith("```")) {
                inCode = !inCode;
                continue;
            }
            if (out.length() > 0) out.append('\n');
            if (inCode) {
                int start = out.length();
                out.append(line.length() == 0 ? " " : line);
                out.setSpan(new TypefaceSpan("monospace"), start, out.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new BackgroundColorSpan(ui.chip), start, out.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new RelativeSizeSpan(0.92f), start, out.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                continue;
            }
            String trimmed = line.trim();
            if (trimmed.startsWith("#")) {
                int level = 0;
                while (level < trimmed.length() && trimmed.charAt(level) == '#') level++;
                String head = trimmed.substring(level).trim();
                int start = out.length();
                appendInline(out, head, ui, handler);
                out.setSpan(new StyleSpan(Typeface.BOLD), start, out.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new RelativeSizeSpan(level <= 1 ? 1.25f : 1.12f), start, out.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                continue;
            }
            if (trimmed.startsWith("> ")) {
                int start = out.length();
                out.append("│ ");
                appendInline(out, trimmed.substring(2), ui, handler);
                out.setSpan(new ForegroundColorSpan(ui.sub), start, out.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                continue;
            }
            if (trimmed.startsWith("- ") || trimmed.startsWith("* ")) {
                out.append("• ");
                appendInline(out, trimmed.substring(2), ui, handler);
                continue;
            }
            appendInline(out, line, ui, handler);
        }
        return out;
    }

    private static void appendInline(SpannableStringBuilder out, String s,
                                     Ui ui, LinkHandler handler) {
        // Tokenize left-to-right over link / code / bold / url / handle.
        int pos = 0;
        while (pos < s.length()) {
            Match best = null;
            best = earlier(best, find(LINK, s, pos, 1));
            best = earlier(best, find(INLINE_CODE, s, pos, 2));
            best = earlier(best, find(BOLD, s, pos, 3));
            best = earlier(best, find(BARE_URL, s, pos, 4));
            best = earlier(best, find(HANDLE, s, pos, 5));
            if (best == null) {
                out.append(s.substring(pos));
                return;
            }
            if (best.start > pos) out.append(s.substring(pos, best.start));
            String whole = s.substring(best.start, best.end);
            if (best.kind == 1) {
                appendLink(out, best.m.group(1), best.m.group(2), ui, handler);
            } else if (best.kind == 2) {
                int start = out.length();
                out.append(best.m.group(1));
                out.setSpan(new TypefaceSpan("monospace"), start, out.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new BackgroundColorSpan(ui.chip), start, out.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (best.kind == 3) {
                int start = out.length();
                appendInline(out, best.m.group(1), ui, handler);
                out.setSpan(new StyleSpan(Typeface.BOLD), start, out.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (best.kind == 4) {
                String url = whole;
                // Trim trailing punctuation that is not part of the URL.
                while (url.length() > 0 && ".,;:!?，。；：！？".indexOf(url.charAt(url.length() - 1)) >= 0) {
                    url = url.substring(0, url.length() - 1);
                }
                appendLink(out, url, url, ui, handler);
                if (url.length() < whole.length()) out.append(whole.substring(url.length()));
            } else {
                String handle = best.m.group(1);
                String lower = handle.toLowerCase(java.util.Locale.US);
                if (lower.endsWith("bot") || lower.equals("botworkai") || lower.equals("storehubapp")) {
                    appendLink(out, whole, "https://t.me/" + handle, ui, handler);
                } else {
                    out.append(whole);
                }
            }
            pos = best.end;
        }
    }

    private static void appendLink(SpannableStringBuilder out, String label,
                                   final String url, Ui ui, final LinkHandler handler) {
        int start = out.length();
        out.append(label);
        out.setSpan(new ClickableSpan() {
            @Override public void onClick(View widget) {
                if (handler != null) handler.onLink(url);
            }
            @Override public void updateDrawState(android.text.TextPaint ds) {
                ds.setColor(ui.dark ? 0xFF8AB4F8 : 0xFF1A56C4);
                ds.setUnderlineText(true);
            }
        }, start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static final class Match {
        int kind, start, end;
        Matcher m;
    }

    private static Match find(Pattern p, String s, int from, int kind) {
        Matcher m = p.matcher(s);
        if (!m.find(from)) return null;
        Match r = new Match();
        r.kind = kind;
        r.start = m.start();
        r.end = m.end();
        r.m = m;
        return r;
    }

    private static Match earlier(Match a, Match b) {
        if (b == null) return a;
        if (a == null) return b;
        return b.start < a.start ? b : a;
    }
}
