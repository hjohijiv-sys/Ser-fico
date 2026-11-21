package com.serafico.orchestrator;

import android.text.Spanned;
import androidx.core.text.HtmlCompat;
import org.commonmark.Extension;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.task.list.items.TaskListItemsExtension;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;
import java.util.Arrays;
import java.util.List;

/** Converts supported log formats into Android display text. */
public final class LogFormatRenderer {
    private static final List<Extension> MARKDOWN_EXTENSIONS = Arrays.asList(
        TablesExtension.create(),
        StrikethroughExtension.create(),
        TaskListItemsExtension.create()
    );

    private static final Parser MARKDOWN_PARSER = Parser.builder()
        .extensions(MARKDOWN_EXTENSIONS)
        .build();

    private static final HtmlRenderer MARKDOWN_RENDERER = HtmlRenderer.builder()
        .extensions(MARKDOWN_EXTENSIONS)
        .escapeHtml(true)
        .sanitizeUrls(true)
        .build();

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

    /**
     * Supports both a single JSON document and JSON Lines (one JSON value per line).
     * JSON Lines is useful for append-only logs because every new event is an independent record.
     */
    private static CharSequence prettyJson(String source) {
        String document = formatJsonValue(source);
        if (document != null) return document;

        String[] lines = source.split("\\n", -1);
        StringBuilder output = new StringBuilder();
        boolean foundJsonRecord = false;

        for (String line : lines) {
            String formatted = line.trim().isEmpty() ? null : formatJsonValue(line);
            if (formatted != null) {
                if (foundJsonRecord) output.append('\n');
                output.append(formatted);
                foundJsonRecord = true;
            } else {
                if (output.length() > 0) output.append('\n');
                output.append(line);
            }
        }

        return foundJsonRecord ? output.toString() : source;
    }

    private static String formatJsonValue(String source) {
        try {
            JSONTokener tokener = new JSONTokener(source);
            Object value = tokener.nextValue();

            // Do not silently accept only the first object in a multi-record stream.
            if (tokener.nextClean() != 0) return null;

            if (value instanceof JSONObject) return ((JSONObject) value).toString(2);
            if (value instanceof JSONArray) return ((JSONArray) value).toString(2);
            return String.valueOf(value);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Spanned markdown(String source) {
        // CommonMark handles nested lists, fenced code, links, emphasis, blockquotes,
        // headings and other block/inline constructs; extensions add tables, strike-through
        // and task-list checkboxes.
        String html = MARKDOWN_RENDERER.render(MARKDOWN_PARSER.parse(source));
        return HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_LEGACY);
    }
}
