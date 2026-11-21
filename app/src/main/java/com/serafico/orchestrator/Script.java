package com.serafico.orchestrator;

import java.io.Serializable;

/** Uma fonte de log configurada pelo usuário. */
public class Script implements Serializable {
    public String id;
    public String name;
    public String logUri;
    public String format;
    public int inactivityTimeoutMinutes;

    public Script(String id, String name, String logUri) {
        this(id, name, logUri, LogFormat.PLAIN);
    }

    public Script(String id, String name, String logUri, String format) {
        this(id, name, logUri, format, 0);
    }

    public Script(String id, String name, String logUri, String format, int inactivityTimeoutMinutes) {
        this.id = id;
        this.name = name;
        this.logUri = logUri;
        this.format = LogFormat.isValid(format) ? format : LogFormat.PLAIN;
        this.inactivityTimeoutMinutes = Math.max(0, inactivityTimeoutMinutes);
    }

    public String serialize() {
        return id + "\u0001" + name + "\u0001" + logUri + "\u0001" + format + "\u0001" + inactivityTimeoutMinutes;
    }

    private static int parseTimeout(String value) {
        try { return Math.max(0, Integer.parseInt(value)); } catch (Exception ignored) { return 0; }
    }

    public static Script deserialize(String line) {
        String[] parts = line.split("\u0001", -1);
        if (parts.length < 3) return null;
        return new Script(parts[0], parts[1], parts[2], parts.length >= 4 ? parts[3] : LogFormat.PLAIN, parts.length >= 5 ? parseTimeout(parts[4]) : 0);
    }
}