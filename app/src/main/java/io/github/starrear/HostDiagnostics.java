package io.github.starrear;

import android.content.Context;
import android.os.Build;
import android.os.SystemClock;

import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Collects host-process hook / display / render diagnostics and reports them
 * back to the StarRear app via RearConfigProvider so they can be viewed or copied
 * from the settings page without root or logcat.
 */
public final class HostDiagnostics {
    public static final String MODULE_BUILD = "2026-12-15.6";
    private static final int MAX_EVENTS_CHARS = 9000;
    private static final int MAX_EVENT_DETAIL_CHARS = 400;
    private static final LinkedHashMap<String, String> FIELDS = new LinkedHashMap<>();
    private static final StringBuilder EVENTS = new StringBuilder();
    private static final long SESSION_START_MS = System.currentTimeMillis();
    private static int droppedEvents = 0;
    private static int reportAttempts = 0;
    private static int reportSuccesses = 0;
    private static int reportFailures = 0;
    private static volatile String lastReportError = "";
    private static final ExecutorService REPORT_EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "RearNativeDiag");
        t.setDaemon(true);
        return t;
    });
    private static boolean reportScheduled = false;
    private static boolean reportDirty = false;
    private static volatile long lastReportMs = 0L;

    private HostDiagnostics() {}

    public static synchronized void put(String key, String value) {
        FIELDS.put(key, value == null ? "null" : value);
    }

    public static synchronized void event(String tag, String detail) {
        long now = SystemClock.elapsedRealtime() / 1000L;
        String d = detail == null ? "null" : detail;
        if (d.length() > MAX_EVENT_DETAIL_CHARS) {
            d = d.substring(0, MAX_EVENT_DETAIL_CHARS) + "...";
        }
        EVENTS.append('[').append(now).append("s] ")
                .append(tag).append(": ").append(d)
                .append('\n');
        if (EVENTS.length() > MAX_EVENTS_CHARS) {
            EVENTS.delete(0, EVENTS.length() - MAX_EVENTS_CHARS);
            int nl = EVENTS.indexOf("\n");
            if (nl > 0) EVENTS.delete(0, nl + 1);
            droppedEvents++;
        }
    }

    public static String getProp(String key) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Method m = sp.getMethod("get", String.class);
            Object v = m.invoke(null, key);
            return v instanceof String ? (String) v : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static synchronized String snapshot(Context context) {
        StringBuilder sb = new StringBuilder();
        if (context != null) {
            sb.append("processPkg=").append(context.getPackageName()).append('\n');
        }
        sb.append("moduleBuild=").append(MODULE_BUILD).append('\n');
        sb.append("time=").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
                .format(new Date())).append('\n');
        sb.append("sessionStart=").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
                .format(new Date(SESSION_START_MS))).append('\n');
        sb.append("pid=").append(android.os.Process.myPid())
                .append(" uid=").append(android.os.Process.myUid()).append('\n');
        sb.append("report=attempts,").append(reportAttempts)
                .append(",ok,").append(reportSuccesses)
                .append(",fail,").append(reportFailures);
        if (!lastReportError.isEmpty()) sb.append(",lastError=").append(lastReportError);
        sb.append('\n');
        if (droppedEvents > 0) {
            sb.append("droppedEvents=").append(droppedEvents).append('\n');
        }
        sb.append("-- fields --\n");
        for (Map.Entry<String, String> e : FIELDS.entrySet()) {
            sb.append(e.getKey()).append('=').append(e.getValue()).append('\n');
        }
        sb.append("-- events --\n");
        sb.append(EVENTS);
        return sb.toString();
    }

    public static void report(Context context) {
        if (context == null) return;
        final Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        if (!RearConfigProvider.HOST.equals(app.getPackageName())) return;
        synchronized (HostDiagnostics.class) {
            if (reportScheduled) {
                reportDirty = true;
                return;
            }
            reportScheduled = true;
        }
        REPORT_EXEC.execute(() -> {
            while (true) {
                try {
                    long wait = 600L - (SystemClock.elapsedRealtime() - lastReportMs);
                    if (wait > 0 && wait < 600L) {
                        try { Thread.sleep(wait); } catch (InterruptedException ignored) {}
                    }
                    lastReportMs = SystemClock.elapsedRealtime();
                    reportAttempts++;
                    String payload;
                    synchronized (HostDiagnostics.class) {
                        reportDirty = false;
                        payload = snapshot(app);
                    }
                    try {
                        app.getContentResolver().call(RearConfigProvider.URI,
                                RearConfigProvider.METHOD_REPORT_DIAG, payload, null);
                        reportSuccesses++;
                        lastReportError = "";
                    } catch (Throwable t) {
                        reportFailures++;
                        lastReportError = String.valueOf(t);
                    }
                } catch (Throwable ignored) {
                }
                synchronized (HostDiagnostics.class) {
                    if (!reportDirty) {
                        reportScheduled = false;
                        return;
                    }
                }
            }
        });
    }
}
