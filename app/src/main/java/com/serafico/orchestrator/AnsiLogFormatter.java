package com.serafico.orchestrator;

import android.graphics.Color;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.text.style.UnderlineSpan;
import java.util.ArrayList;
import java.util.List;

/** Converts ANSI SGR color/style sequences into Android text spans. */
public final class AnsiLogFormatter {
    private AnsiLogFormatter() {}

    public static CharSequence format(String input, int defaultColor) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        if (input == null || input.isEmpty()) return out;

        int foreground = defaultColor, background = Color.TRANSPARENT;
        boolean bold = false, italic = false, underline = false, inverse = false;
        int segmentStart = 0;
        int i = 0;

        while (i < input.length()) {
            if (input.charAt(i) != 0x1B || i + 1 >= input.length() || input.charAt(i + 1) != '[') {
                i++;
                continue;
            }

            appendSegment(out, input, segmentStart, i, foreground, background, bold, italic, underline, inverse, defaultColor);
            int end = i + 2;
            while (end < input.length() && (input.charAt(end) == ';' || input.charAt(end) == ':' ||
                    (input.charAt(end) >= '0' && input.charAt(end) <= '9'))) end++;
            if (end >= input.length() || input.charAt(end) != 'm') {
                i++;
                segmentStart = i;
                continue;
            }

            String parameters = input.substring(i + 2, end);
            String[] values = parameters.isEmpty() ? new String[]{"0"} : parameters.split("[;:]");
            int[] codes = new int[values.length];
            for (int n = 0; n < values.length; n++) {
                try { codes[n] = values[n].isEmpty() ? 0 : Integer.parseInt(values[n]); }
                catch (NumberFormatException ignored) { codes[n] = -1; }
            }

            for (int n = 0; n < codes.length; n++) {
                int code = codes[n];
                if (code == 0) {
                    foreground = defaultColor; background = Color.TRANSPARENT;
                    bold = italic = underline = inverse = false;
                } else if (code == 1) bold = true;
                else if (code == 3) italic = true;
                else if (code == 4) underline = true;
                else if (code == 7) inverse = true;
                else if (code == 22) bold = false;
                else if (code == 23) italic = false;
                else if (code == 24) underline = false;
                else if (code == 27) inverse = false;
                else if (code == 39) foreground = defaultColor;
                else if (code == 49) background = Color.TRANSPARENT;
                else if (code >= 30 && code <= 37) foreground = basicColor(code - 30, false);
                else if (code >= 40 && code <= 47) background = basicColor(code - 40, false);
                else if (code >= 90 && code <= 97) foreground = basicColor(code - 90, true);
                else if (code >= 100 && code <= 107) background = basicColor(code - 100, true);
                else if ((code == 38 || code == 48) && n + 1 < codes.length) {
                    boolean isForeground = code == 38;
                    int mode = codes[++n];
                    int color = Color.TRANSPARENT;
                    if (mode == 5 && n + 1 < codes.length) {
                        color = indexedColor(codes[++n]);
                    } else if (mode == 2 && n + 3 < codes.length) {
                        int r = clamp(codes[++n]), g = clamp(codes[++n]), b = clamp(codes[++n]);
                        color = Color.rgb(r, g, b);
                    }
                    if (color != Color.TRANSPARENT) {
                        if (isForeground) foreground = color; else background = color;
                    }
                }
            }
            i = end + 1;
            segmentStart = i;
        }

        appendSegment(out, input, segmentStart, input.length(), foreground, background, bold, italic, underline, inverse, defaultColor);
        return out;
    }

    private static void appendSegment(SpannableStringBuilder out, String source, int start, int end,
            int foreground, int background, boolean bold, boolean italic, boolean underline,
            boolean inverse, int defaultColor) {
        if (end <= start) return;
        int from = out.length();
        out.append(source, start, end);
        int to = out.length();
        int fg = inverse ? (background == Color.TRANSPARENT ? Color.BLACK : background) : foreground;
        int bg = inverse ? (foreground == defaultColor ? Color.WHITE : foreground) : background;
        out.setSpan(new ForegroundColorSpan(fg), from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (bg != Color.TRANSPARENT) out.setSpan(new BackgroundColorSpan(bg), from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (bold || italic) {
            int style = (bold ? Typeface.BOLD : 0) | (italic ? Typeface.ITALIC : 0);
            out.setSpan(new StyleSpan(style), from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (underline) out.setSpan(new UnderlineSpan(), from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static int basicColor(int index, boolean bright) {
        int[] normal = {0xFF000000, 0xFFCC3333, 0xFF4E9A06, 0xFFC4A000, 0xFF3465A4, 0xFF75507B, 0xFF06989A, 0xFFCCCCCC};
        int[] vivid = {0xFF555555, 0xFFFF5555, 0xFF55FF55, 0xFFFFFF55, 0xFF5555FF, 0xFFFF55FF, 0xFF55FFFF, 0xFFFFFFFF};
        return (bright ? vivid : normal)[index & 7];
    }

    private static int indexedColor(int index) {
        if (index < 0) return Color.TRANSPARENT;
        if (index < 8) return basicColor(index, false);
        if (index < 16) return basicColor(index - 8, true);
        if (index < 232) {
            int value = index - 16;
            int r = value / 36, g = (value / 6) % 6, b = value % 6;
            return Color.rgb(r == 0 ? 0 : 55 + r * 40, g == 0 ? 0 : 55 + g * 40, b == 0 ? 0 : 55 + b * 40);
        }
        if (index < 256) {
            int gray = 8 + (index - 232) * 10;
            return Color.rgb(gray, gray, gray);
        }
        return Color.TRANSPARENT;
    }

    private static int clamp(int value) { return Math.max(0, Math.min(255, value)); }
}