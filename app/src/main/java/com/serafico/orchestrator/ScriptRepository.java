package com.serafico.orchestrator;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Persistência simples (SharedPreferences) da lista de scripts cadastrados. */
public class ScriptRepository {

    private static final String PREFS = "serafico_scripts";
    private static final String KEY_LIST = "list";
    private static final String SEP = "\u0002";

    private final SharedPreferences prefs;

    public ScriptRepository(Context context) {
        prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public List<Script> loadAll() {
        List<Script> result = new ArrayList<>();
        String raw = prefs.getString(KEY_LIST, "");
        if (raw.isEmpty()) return result;
        for (String line : raw.split(SEP)) {
            Script s = Script.deserialize(line);
            if (s != null) result.add(s);
        }
        return result;
    }

    public void saveAll(List<Script> scripts) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < scripts.size(); i++) {
            if (i > 0) sb.append(SEP);
            sb.append(scripts.get(i).serialize());
        }
        prefs.edit().putString(KEY_LIST, sb.toString()).apply();
    }

    public static String newId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
