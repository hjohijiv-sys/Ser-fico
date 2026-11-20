package com.serafico.orchestrator;

import android.content.Context;
import android.content.Intent;

import java.util.ArrayList;

/**
 * Ponte com o Termux via a API pública dele (com.termux.RUN_COMMAND).
 * Requer que o Termux esteja instalado, com "allow-external-apps=true" em
 * ~/.termux/termux.properties, e a permissão RUN_COMMAND concedida a este app.
 *
 * Referência: https://github.com/termux/termux-app/wiki/RUN_COMMAND-Intent
 */
public class TermuxCommandHelper {

    private static final String TERMUX_PACKAGE = "com.termux";
    private static final String TERMUX_SERVICE = "com.termux.app.RunCommandService";
    private static final String BASH = "/data/data/com.termux/files/usr/bin/bash";
    public static final String HOME = "/data/data/com.termux/files/home";
    public static final String SCRIPTS_DIR = HOME + "/serafico-scripts";

    private static void sendRunCommand(Context context, String[] arguments) {
        Intent intent = new Intent();
        intent.setClassName(TERMUX_PACKAGE, TERMUX_SERVICE);
        intent.setAction("com.termux.RUN_COMMAND");
        intent.putExtra("com.termux.RUN_COMMAND_PATH", BASH);
        intent.putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arguments);
        intent.putExtra("com.termux.RUN_COMMAND_WORKDIR", HOME);
        intent.putExtra("com.termux.RUN_COMMAND_BACKGROUND", true);
        try {
            context.startForegroundService(intent);
        } catch (Exception e) {
            // Termux ausente, permissão não concedida, ou allow-external-apps desativado.
            // Deixe o chamador decidir como avisar o usuário.
            throw new RuntimeException("Falha ao enviar comando ao Termux: " + e.getMessage(), e);
        }
    }

    /** Grava (ou sobrescreve) o conteúdo do script no caminho informado e o torna executável. */
    public static void writeScript(Context context, String scriptPath, String content) {
        String heredocBody = content.replace("'", "'\\''");
        String shell =
                "mkdir -p '" + SCRIPTS_DIR + "' && " +
                "cat > '" + scriptPath + "' <<'SERAFICO_EOF'\n" +
                heredocBody + "\n" +
                "SERAFICO_EOF\n" +
                "chmod +x '" + scriptPath + "'";
        sendRunCommand(context, new String[]{"-c", shell});
    }

    /** Executa o script redirecionando toda a saída (stdout+stderr) para o log. */
    public static void runScript(Context context, String scriptPath, String logPath) {
        String shell =
                "mkdir -p \"$(dirname '" + logPath + "')\" && " +
                "sh '" + scriptPath + "' >> '" + logPath + "' 2>&1";
        sendRunCommand(context, new String[]{"-c", shell});
    }

    /** Tenta encerrar qualquer processo ainda rodando daquele script. */
    public static void stopScript(Context context, String scriptPath) {
        String shell = "pkill -f '" + scriptPath + "' 2>/dev/null; true";
        sendRunCommand(context, new String[]{"-c", shell});
    }

    public static ArrayList<String> argsList(String... args) {
        ArrayList<String> list = new ArrayList<>();
        for (String a : args) list.add(a);
        return list;
    }
}
