package com.serafico.orchestrator;

import android.content.Context;
import android.net.Uri;
import android.database.Cursor;
import android.provider.OpenableColumns;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayDeque;

/** Lê somente o trecho final do documento .log selecionado via Storage Access Framework. */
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
            return "(não foi possível ler o arquivo: " + e.getMessage() + ")";
        }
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