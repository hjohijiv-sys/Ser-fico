package com.serafico.orchestrator;

/** Supported log content formats. */
public final class LogFormat {
    public static final String PLAIN = "plain";
    public static final String ANSI = "ansi";
    public static final String HTML = "html";
    public static final String MARKDOWN = "markdown";
    public static final String JSON = "json";

    private LogFormat() {}

    public static boolean isValid(String value) {
        return PLAIN.equals(value) || ANSI.equals(value) || HTML.equals(value)
            || MARKDOWN.equals(value) || JSON.equals(value);
    }

    public static String label(String value) {
        if (ANSI.equals(value)) return "ANSI";
        if (HTML.equals(value)) return "HTML";
        if (MARKDOWN.equals(value)) return "Markdown";
        if (JSON.equals(value)) return "JSON";
        return "Plain text";
    }
}