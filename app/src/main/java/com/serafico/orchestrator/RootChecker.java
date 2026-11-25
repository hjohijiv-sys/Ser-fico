package com.serafico.orchestrator;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.topjohnwu.superuser.Shell;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

/** Checks whether this application itself has been granted Magisk superuser access. */
public final class RootChecker {
    public enum State { CHECKING, GRANTED, DISABLED }
    public enum Reason { NONE, NO_SU_BINARY, DENIED, TIMEOUT, ERROR }

    public static final class Status {
        @NonNull public final State state;
        @NonNull public final Reason reason;
        @NonNull public final String icon;
        @NonNull public final String title;
        @NonNull public final String subtitle;

        private Status(@NonNull State state, @NonNull Reason reason,
                       @NonNull String icon, @NonNull String title, @NonNull String subtitle) {
            this.state = state;
            this.reason = reason;
            this.icon = icon;
            this.title = title;
            this.subtitle = subtitle;
        }

        static Status checking() {
            return new Status(State.CHECKING, Reason.NONE, "[?]",
                "Checking Root Access",
                "Querying the Magisk daemon and superuser permissions...");
        }

        static Status granted() {
            return new Status(State.GRANTED, Reason.NONE, "[✓]",
                "Root Access Granted",
                "The process can now make full use of all available resources");
        }

        static Status disabled(@NonNull Reason reason) {
            String subtitle;
            switch (reason) {
                case NO_SU_BINARY:
                    subtitle = "The su binary could not be found on this device";
                    break;
                case DENIED:
                    subtitle = "Superuser access was denied or revoked for this app";
                    break;
                case TIMEOUT:
                    subtitle = "The Magisk daemon did not respond in time";
                    break;
                case ERROR:
                default:
                    subtitle = "Superuser access is unavailable or the su binary is inactive";
                    break;
            }
            return new Status(State.DISABLED, reason, "[×]", "Root Access Disabled", subtitle);
        }
    }

    public interface Listener {
        @MainThread
        void onStatus(@NonNull Status status);
    }

    private static final long SHELL_TIMEOUT_SECONDS = 15L;
    private static final String[] SU_PATHS = {
        "/system/bin/su", "/system/xbin/su", "/sbin/su", "/vendor/bin/su",
        "/system/sbin/su", "/su/bin/su", "/debug_ramdisk/su", "/data/adb/magisk/su"
    };

    /** Call once from Application.onCreate(), before libsu is used. */
    public static void configure() {
        try {
            Shell.enableVerboseLogging = false;
            Shell.setDefaultBuilder(Shell.Builder.create()
                .setFlags(Shell.FLAG_MOUNT_MASTER)
                .setTimeout(SHELL_TIMEOUT_SECONDS));
        } catch (IllegalStateException ignored) {
            // The default shell has already been created; retain its current configuration.
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final AtomicInteger generation = new AtomicInteger(0);

    @Nullable private volatile Listener listener;
    @NonNull private volatile Status last = Status.checking();

    public void setListener(@Nullable Listener listener) {
        this.listener = listener;
    }

    @NonNull
    public Status getLastStatus() {
        return last;
    }

    public void release() {
        generation.incrementAndGet();
        listener = null;
        io.shutdownNow();
    }

    @MainThread
    public void recheck() {
        final int gen = generation.incrementAndGet();
        final long start = SystemClock.elapsedRealtime();
        publish(gen, Status.checking());

        try {
            io.execute(() -> {
                try {
                    Shell cached = Shell.getCachedShell();
                    if (cached != null) cached.close();
                } catch (Exception ignored) {
                    // Continue with a fresh shell if closing the cached one fails.
                }

                if (gen != generation.get()) return;

                Shell.getShell(shell -> {
                    if (gen != generation.get()) return;

                    if (!shell.isRoot()) {
                        long elapsed = SystemClock.elapsedRealtime() - start;
                        publish(gen, Status.disabled(classify(elapsed)));
                        return;
                    }

                    final List<String> output = new ArrayList<>();
                    Shell.cmd("id").to(output).submit(result -> {
                        if (gen != generation.get()) return;
                        boolean isRootUid = result.isSuccess() && containsRootUid(output);
                        publish(gen, isRootUid
                            ? Status.granted()
                            : Status.disabled(Reason.ERROR));
                    });
                });
            });
        } catch (RejectedExecutionException ignored) {
            // release() has already been called.
        }
    }

    private static boolean containsRootUid(@NonNull List<String> lines) {
        for (String line : lines) {
            if (line != null && line.contains("uid=0")) return true;
        }
        return false;
    }

    @NonNull
    private static Reason classify(long elapsedMs) {
        if (!suBinaryExists()) return Reason.NO_SU_BINARY;
        if (elapsedMs >= SHELL_TIMEOUT_SECONDS * 1000L - 500L) return Reason.TIMEOUT;
        return Reason.DENIED;
    }

    private static boolean suBinaryExists() {
        for (String path : SU_PATHS) {
            try {
                if (new File(path).exists()) return true;
            } catch (SecurityException ignored) {
                // Continue checking other common locations.
            }
        }
        return false;
    }

    private void publish(int gen, @NonNull Status status) {
        main.post(() -> {
            if (gen != generation.get()) return;
            last = status;
            Listener current = listener;
            if (current != null) current.onStatus(status);
        });
    }
}
