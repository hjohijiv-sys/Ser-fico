package com.serafico.orchestrator;

import java.io.File;
import java.io.RandomAccessFile;

/** Lê as últimas N linhas de um arquivo de log sem carregar o arquivo inteiro na memória. */
public class LogTailer {

    public static String tail(String path, int maxLines, int maxChars) {
        File file = new File(path);
        if (!file.exists() || file.length() == 0) return null;

        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            long length = raf.length();
            long readFrom = Math.max(0, length - maxChars - 2000);
            raf.seek(readFrom);

            byte[] buffer = new byte[(int) (length - readFrom)];
            raf.readFully(buffer);
            String content = new String(buffer, "UTF-8");

            String[] lines = content.split("\n");
            int start = Math.max(0, lines.length - maxLines);
            StringBuilder sb = new StringBuilder();
            for (int i = start; i < lines.length; i++) {
                if (i > start) sb.append("\n");
                sb.append(lines[i]);
            }

            String result = sb.toString();
            if (result.length() > maxChars) {
                result = result.substring(result.length() - maxChars);
            }
            return result;
        } catch (Exception e) {
            return "(não foi possível ler o log: " + e.getMessage() + ")";
        }
    }
}
