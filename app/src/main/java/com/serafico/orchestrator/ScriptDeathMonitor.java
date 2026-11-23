package com.serafico.orchestrator;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Tracks inactivity for every configured script, including cards that are
 * currently off-screen in the RecyclerView.
 */
final class ScriptDeathMonitor {
    interface Listener {
        void onScriptStateChanged(Script script, boolean alive);
    }

    private static final long POLL_INTERVAL_MS = 2000L;

    private static final class State {
        final String uri;
        String revision;
        String snapshot;
        long lastActivityAt;
        Boolean alive;

        State(Context context, Script script, long now) {
            uri = script.logUri;
            long modified = LogTailer.lastModified(context, uri);
            lastActivityAt = modified > 0L && modified <= now ? modified : now;
            revision = LogTailer.fileRevision(context, uri);
            snapshot = revision.isEmpty()
                ? LogTailer.tail(context, uri, 60, 6000) : null;
            alive = now - lastActivityAt < script.inactivityTimeoutMinutes * 60_000L;
        }
    }

    private final Context context;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, State> states = new HashMap<>();
    private List<Script> scripts;
    private boolean running;

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!running) return;
            checkScripts();
            handler.postDelayed(this, POLL_INTERVAL_MS);
        }
    };

    ScriptDeathMonitor(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    void start(List<Script> scripts) {
        this.scripts = scripts;
        running = true;
        checkScripts();
        handler.removeCallbacks(poll);
        handler.postDelayed(poll, POLL_INTERVAL_MS);
    }

    void updateScripts(List<Script> scripts) {
        this.scripts = scripts;
        Set<String> retained = new HashSet<>();
        for (Script script : scripts) {
            retained.add(script.id);
            if (script.inactivityTimeoutMinutes <= 0) {
                states.remove(script.id);
            } else {
                State state = states.get(script.id);
                if (state != null && !Objects.equals(state.uri, script.logUri)) {
                    states.remove(script.id);
                }
            }
        }
        states.keySet().retainAll(retained);
        if (running) checkScripts();
    }

    void stop() {
        running = false;
        handler.removeCallbacks(poll);
    }

    private void checkScripts() {
        if (scripts == null) return;
        long now = System.currentTimeMillis();
        for (Script script : scripts) {
            if (script.inactivityTimeoutMinutes <= 0) {
                states.remove(script.id);
                continue;
            }

            State state = states.get(script.id);
            if (state == null || !Objects.equals(state.uri, script.logUri)) {
                states.put(script.id, new State(context, script, now));
                continue;
            }

            String revision = LogTailer.fileRevision(context, script.logUri);
            String snapshot = revision.isEmpty()
                ? LogTailer.tail(context, script.logUri, 60, 6000) : null;

            if ((!revision.isEmpty() && isAppendOrRewrite(state.revision, revision)) ||
                    (revision.isEmpty() && !Objects.equals(snapshot, state.snapshot))) {
                state.lastActivityAt = now;
                state.revision = revision;
                state.snapshot = snapshot;
            } else if (!revision.isEmpty() && !Objects.equals(revision, state.revision)) {
                // Truncation/cleaning changes the revision but is not new output.
                state.revision = revision;
                state.snapshot = null;
            }

            boolean alive = now - state.lastActivityAt <
                script.inactivityTimeoutMinutes * 60_000L;
            if (state.alive != null && state.alive.booleanValue() != alive) {
                listener.onScriptStateChanged(script, alive);
            }
            state.alive = alive;
        }
    }

    private boolean isAppendOrRewrite(String previous, String current) {
        if (previous == null || previous.isEmpty()) return false;
        try {
            String[] oldParts = previous.split(":", -1);
            String[] newParts = current.split(":", -1);
            long oldModified = Long.parseLong(oldParts[0]);
            long oldSize = Long.parseLong(oldParts[1]);
            long newModified = Long.parseLong(newParts[0]);
            long newSize = Long.parseLong(newParts[1]);
            return newSize > oldSize || (newSize == oldSize && newModified > oldModified);
        } catch (Exception ignored) {
            return !Objects.equals(previous, current);
        }
    }
}
