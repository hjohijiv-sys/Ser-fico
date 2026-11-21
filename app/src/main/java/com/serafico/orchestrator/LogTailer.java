package com.serafico.orchestrator;

import android.content.Context;
import android.net.Uri;
import android.database.Cursor;
import android.provider.OpenableColumns;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.InputStreamReader;
import java.util.ArrayDeque;

/** Reads the selected .log document through the Storage Access Framework. */
public class LogTailer {
    public static String tail(Context context, String uriString, int maxLines, int maxChars) {
        try (InputStream in = context.getContentResolver().openInputStream(Uri.parse(uriString));
             BufferedReader reader = new BufferedReader(new InputStreamReader(in, "UTF-8"))) {
            if (in == null) return null;
            ArrayDeque<String> lines = new ArrayDeque<>();
            String line;
            int chars = 0;
            while ((line = reader.readLine()) != null) {
                lines.addLast(line);
                chars += line.length() + 1;
                while (lines.size() > maxLines || chars > maxChars) {
                    String removed = lines.removeFirst();
                    chars -= removed.length() + 1;
                }
            }
            if (lines.isEmpty()) return null;
            StringBuilder out = new StringBuilder();
            for (String item : lines) {
                if (out.length() > 0) out.append('\n');
                out.append(item);
            }
            return out.toString();
        } catch (Exception e) {
            return "(Unable to read file: " + e.getMessage() + ")";
        }
    }


    public static boolean clear(Context context, String uriString) {
        try (OutputStream out = context.getContentResolver().openOutputStream(Uri.parse(uriString), "wt")) {
            if (out == null) return false;
            out.flush();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static String search(Context context, String uriString, String query, int maxLines, int maxChars) {
        if (query == null || query.trim().isEmpty()) return tail(context, uriString, 60, 6000);
        try (InputStream in = context.getContentResolver().openInputStream(Uri.parse(uriString));
             BufferedReader reader = new BufferedReader(new InputStreamReader(in, "UTF-8"))) {
            if (in == null) return null;
            ArrayDeque<String> matches = new ArrayDeque<>();
            String line;
            int chars = 0;
            String needle = query.toLowerCase(java.util.Locale.ROOT);
            while ((line = reader.readLine()) != null) {
                if (line.toLowerCase(java.util.Locale.ROOT).contains(needle)) {
                    matches.addLast(line);
                    chars += line.length() + 1;
                    while (matches.size() > maxLines || chars > maxChars) {
                        chars -= matches.removeFirst().length() + 1;
                    }
                }
            }
            if (matches.isEmpty()) return null;
            StringBuilder out = new StringBuilder();
            for (String item : matches) {
                if (out.length() > 0) out.append('\n');
                out.append(item);
            }
            return out.toString();
        } catch (Exception e) {
            return "(Unable to search file: " + e.getMessage() + ")";
        }
    }


    /** Returns a provider-backed revision token so appended log data can reset inactivity. */
    public static String fileRevision(Context context, String uriString) {
        try (Cursor cursor = context.getContentResolver().query(
                Uri.parse(uriString), null, null, null, null)) {
            if (cursor == null || !cursor.moveToFirst()) return "";
            long size = -1L;
            long modified = -1L;
            int sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE);
            if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex);
            int modifiedIndex = cursor.getColumnIndex(
                android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED);
            if (modifiedIndex >= 0 && !cursor.isNull(modifiedIndex)) modified = cursor.getLong(modifiedIndex);
            return modified < 0L && size < 0L ? "" : modified + ":" + size;
        } catch (Exception ignored) {
            return "";
        }
    }

    public static long lastModified(Context context, String uriString) {
        try (Cursor cursor = context.getContentResolver().query(
                Uri.parse(uriString), null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(
                    android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED);
                if (index >= 0 && !cursor.isNull(index)) return cursor.getLong(index);
            }
        } catch (Exception ignored) {}
        return 0L;
    }

    public static String displayName(Context context, Uri uri) {
        try (Cursor c = context.getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (i >= 0) return c.getString(i);
            }
        } catch (Exception ignored) {}
        return uri.getLastPathSegment();
    }
}