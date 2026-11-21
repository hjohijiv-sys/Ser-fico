package com.serafico.orchestrator;

import android.graphics.Color;
import android.text.Html;
import android.text.Spanned;
import androidx.core.text.HtmlCompat;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

/** Converts supported log formats into safe Android display text. */
public final class LogFormatRenderer {
    private LogFormatRenderer() {}

    public static CharSequence render(String source, String format, int defaultColor) {
        if (source == null) return "";
        if (LogFormat.ANSI.equals(format)) return AnsiLogFormatter.format(source, defaultColor);
        if (LogFormat.HTML.equals(format)) {
            // Android's HTML parser displays markup as text styling; it does not execute scripts.
            return HtmlCompat.fromHtml(source, HtmlCompat.FROM_HTML_MODE_LEGACY);
        }
        if (LogFormat.MARKDOWN.equals(format)) return markdown(source);
        if (LogFormat.JSON.equals(format)) return prettyJson(source);
        return source;
    }

    private static CharSequence prettyJson(String source) {
        try {
            Object value = new JSONTokener(source).nextValue();
            if (value instanceof JSONObject) return ((JSONObject) value).toString(2);
            if (value instanceof JSONArray) return ((JSONArray) value).toString(2);
            return String.valueOf(value);
        } catch (Exception ignored) {
            return source;
        }
    }

    private static Spanned markdown(String source) {
        String html = escape(source);
        html = html.replaceAll("(?m)^###### (.+)$", "<h6>$1</h6>")
            .replaceAll("(?m)^##### (.+)$", "<h5>$1</h5>")
            .replaceAll("(?m)^#### (.+)$", "<h4>$1</h4>")
            .replaceAll("(?m)^### (.+)$", "<h3>$1</h3>")
            .replaceAll("(?m)^## (.+)$", "<h2>$1</h2>")
            .replaceAll("(?m)^# (.+)$", "<h1>$1</h1>")
            .replaceAll("\\*\\*(.+?)\\*\\*", "<b>$1</b>")
            .replaceAll("(?<!\\*)\\*([^*]+)\\*(?!\\*)", "<i>$1</i>")
            .replaceAll("`([^`]+)`", "<tt>$1</tt>")
            .replaceAll("(?m)^- (.+)$", "&#8226; $1")
            .replaceAll("(?m)^\\d+\\. (.+)$", "&#8226; $1")
            .replaceAll("(?m)^> (.+)$", "<i>$1</i>");
        html = html.replace("\n", "<br>");
        return HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_LEGACY);
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;")
            .replace(">", "&gt;").replace("\"", "&quot;");
    }
}