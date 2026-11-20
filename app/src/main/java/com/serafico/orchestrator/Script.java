package com.serafico.orchestrator;

import java.io.Serializable;

/** Representa um script orquestrado: onde seu arquivo .sh fica, para onde ele
 *  escreve logs, e se está em execução no momento. */
public class Script implements Serializable {

    public String id;
    public String name;
    public String scriptPath;   // caminho do .sh dentro do Termux
    public String logPath;      // caminho do arquivo .log dentro do Termux
    public boolean running;

    public Script(String id, String name, String scriptPath, String logPath) {
        this.id = id;
        this.name = name;
        this.scriptPath = scriptPath;
        this.logPath = logPath;
        this.running = false;
    }

    /** Serializa em uma única linha (campos separados por \u0001) para persistência simples. */
    public String serialize() {
        return id + "\u0001" + name + "\u0001" + scriptPath + "\u0001" + logPath;
    }

    public static Script deserialize(String line) {
        String[] parts = line.split("\u0001", -1);
        if (parts.length < 4) return null;
        return new Script(parts[0], parts[1], parts[2], parts[3]);
    }
}
