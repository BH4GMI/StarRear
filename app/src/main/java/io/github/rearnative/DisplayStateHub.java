package io.github.rearnative;

import android.os.SystemClock;
import android.view.Display;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

public final class DisplayStateHub {
    private static final long IDLE_TIMEOUT_MS = 5000L;

    public enum RenderMode {
        ACTIVE,
        IDLE,
        AOD,
        PAUSED
    }

    public interface Listener {
        void onRenderModeChanged(RenderMode mode);
    }

    private static volatile int displayState = Display.STATE_ON;
    private static volatile int physicalDisplayState = Display.STATE_UNKNOWN;
    private static volatile long lastPhysicalOnMs = 0L;
    private static volatile boolean hostAodFlag = false;
    private static volatile boolean mamlPaused = false;
    private static volatile RenderMode currentMode = RenderMode.ACTIVE;
    private static volatile long lastInteractionMs = SystemClock.uptimeMillis();
    private static volatile RearConfig config = RearConfig.DEFAULTS;
    private static volatile int configVersion = 0;
    private static volatile int reloadToken = 0;
    private static volatile int eventActionToken = 0;
    private static final Set<Listener> listeners = new CopyOnWriteArraySet<>();

    private DisplayStateHub() {}

    public static void addListener(Listener listener) {
        if (listener == null) return;
        listeners.add(listener);
        listener.onRenderModeChanged(getEffectiveMode());
    }

    public static void removeListener(Listener listener) {
        if (listener == null) return;
        listeners.remove(listener);
    }

    public static RenderMode getEffectiveMode() {
        RenderMode base = currentMode;
        if (base == RenderMode.ACTIVE && config.smartPower) {
            long idleElapsed = SystemClock.uptimeMillis() - lastInteractionMs;
            if (idleElapsed >= IDLE_TIMEOUT_MS) {
                return RenderMode.IDLE;
            }
        }
        return base;
    }

    public static int getTargetFps(RenderMode mode) {
        RearConfig cfg = config;
        switch (mode) {
            case ACTIVE:
                return cfg.activeFps;
            case IDLE:
                if (config.waveEnabled && isMusicLyricActive()) {
                    return Math.min(cfg.activeFps, Math.max(cfg.idleFps, 30));
                }
                return cfg.idleFps;
            case AOD:
                if (actionPlaying) {
                    return Math.max(cfg.aodFps, (cfg.activeFps + cfg.aodFps) / 2);
                }
                if (config.waveEnabled && isMusicLyricActive()) {
                    // Scale AOD refresh rate gently with track BPM (12..24 fps) for smooth low-power sway
                    int bpmFps = Math.max(12, Math.min(24, Math.round(trackBpm * 0.16f)));
                    return Math.min(cfg.activeFps, Math.max(cfg.aodFps, bpmFps));
                }
                if (isMusicLyricActive()) return cfg.aodFps;
                return cfg.dimFreeze ? 1 : cfg.aodFps;
            case PAUSED:
            default:
                return 0;
        }
    }

    public static long getFrameBudgetNs(RenderMode mode) {
        RearConfig cfg = config;
        if (mode == RenderMode.AOD && cfg.dimFreeze && !actionPlaying && !isMusicLyricActive()) {
            // AOD freeze: refresh once per minute so time badge stays accurate at near-zero power
            return 60_000_000_000L;
        }
        int fps = getTargetFps(mode);
        if (fps <= 0) return 0L;
        return 1_000_000_000L / fps;
    }

    public static int getEventActionToken() {
        return eventActionToken;
    }

    public static void triggerEventAction() {
        eventActionToken++;
        lastInteractionMs = SystemClock.uptimeMillis();
        notifyListeners(getEffectiveMode());
    }

    public static RearConfig getConfig() {
        return config;
    }

    public static int getConfigVersion() {
        return configVersion;
    }

    public static int getReloadToken() {
        return reloadToken;
    }

    public static void requestCharacterReload() {
        reloadToken++;
        notifyListeners(getEffectiveMode());
    }

    public static void applyConfig(RearConfig next) {
        if (next == null) return;
        config = next;
        configVersion++;
        notifyListeners(getEffectiveMode());
    }

    public static void notifyInteraction() {
        lastInteractionMs = SystemClock.uptimeMillis();
        if (currentMode == RenderMode.ACTIVE) {
            notifyListeners(RenderMode.ACTIVE);
        }
    }

    public static void setDisplayState(int state) {
        if (state == Display.STATE_DOZE || state == Display.STATE_DOZE_SUSPEND) {
            if (physicalDisplayState == Display.STATE_ON
                    && (SystemClock.uptimeMillis() - lastPhysicalOnMs) < 500L) {
                // Ignore stale DozeService callback arriving right after physical display woke to ON
                return;
            }
        }
        if (displayState == state) return;
        displayState = state;
        if (state == Display.STATE_ON) {
            hostAodFlag = false;
            mamlPaused = false;
            lastInteractionMs = SystemClock.uptimeMillis();
        } else if (state == Display.STATE_DOZE || state == Display.STATE_DOZE_SUSPEND) {
            hostAodFlag = true;
        }
        recompute();
    }

    public static void syncPhysicalDisplayState(int state) {
        if (state == Display.STATE_UNKNOWN) return;
        boolean changed = (physicalDisplayState != state);
        physicalDisplayState = state;
        if (state == Display.STATE_ON) {
            if (changed) {
                lastPhysicalOnMs = SystemClock.uptimeMillis();
                lastInteractionMs = lastPhysicalOnMs;
            }
            if (!dozeDreaming && (displayState != Display.STATE_ON || hostAodFlag || mamlPaused)) {
                displayState = Display.STATE_ON;
                hostAodFlag = false;
                mamlPaused = false;
                lastInteractionMs = SystemClock.uptimeMillis();
                recompute();
            } else if (displayState != Display.STATE_ON || mamlPaused) {
                displayState = Display.STATE_ON;
                mamlPaused = false;
                recompute();
            }
        } else if (state == Display.STATE_DOZE || state == Display.STATE_DOZE_SUSPEND) {
            if (displayState != state || !hostAodFlag) {
                displayState = state;
                hostAodFlag = true;
                recompute();
            }
        } else if (state == Display.STATE_OFF) {
            if (displayState != Display.STATE_OFF) {
                displayState = Display.STATE_OFF;
                recompute();
            }
        }
    }

    public static void setHostAod(boolean aod) {
        if (aod && physicalDisplayState == Display.STATE_ON) {
            // Physical rear display is currently ON; do not let stale JS/Doze call force AOD low FPS
            return;
        }
        if (hostAodFlag == aod) return;
        hostAodFlag = aod;
        if (!aod) {
            if (displayState == Display.STATE_DOZE || displayState == Display.STATE_DOZE_SUSPEND) {
                displayState = Display.STATE_ON;
            }
            lastInteractionMs = SystemClock.uptimeMillis();
        }
        recompute();
    }

    public static void setMamlPaused(boolean paused) {
        if (mamlPaused == paused) return;
        mamlPaused = paused;
        if (!paused) {
            lastInteractionMs = SystemClock.uptimeMillis();
        }
        recompute();
    }

    private static void recompute() {
        RenderMode next;
        if (displayState == Display.STATE_OFF) {
            next = RenderMode.PAUSED;
        } else if (dozeDreaming || hostAodFlag || displayState == Display.STATE_DOZE || displayState == Display.STATE_DOZE_SUSPEND) {
            next = RenderMode.AOD;
        } else if (mamlPaused) {
            next = RenderMode.PAUSED;
        } else {
            next = RenderMode.ACTIVE;
        }
        if (next == currentMode) return;
        currentMode = next;
        notifyListeners(getEffectiveMode());
    }

    private static volatile boolean dozeDreaming = false;

    static void setDozeDreaming(boolean dreaming) {
        if (dozeDreaming == dreaming && hostAodFlag == dreaming) return;
        dozeDreaming = dreaming;
        hostAodFlag = dreaming;
        if (!dreaming) {
            lastInteractionMs = SystemClock.uptimeMillis();
        }
        recompute();
    }

    private static volatile boolean actionPlaying = false;
    private static volatile boolean musicPlaying = false;
    static final class MusicWallpaper {
        final boolean active;
        final String upper;
        final String lower;
        final String previous;
        final String next;
        final String translation;
        final boolean lowerActive;
        final long coverVersion;

        MusicWallpaper(boolean active, String upper, String lower, String previous, String next,
                       String translation, boolean lowerActive, long coverVersion) {
            this.active = active;
            this.upper = upper == null ? "" : upper;
            this.lower = lower == null ? "" : lower;
            this.previous = previous == null ? "" : previous;
            this.next = next == null ? "" : next;
            this.translation = translation == null ? "" : translation;
            this.lowerActive = lowerActive;
            this.coverVersion = coverVersion;
        }
    }

    private static volatile MusicWallpaper musicWallpaper =
            new MusicWallpaper(false, "", "", "", "", "", false, 0L);
    private static volatile float trackBpm = 135f;
    private static volatile float phraseEnergy = 0.85f;
    private static volatile long trackPosMs = 0L;
    private static volatile long trackPosRealtimeMs = 0L;

    static void setActionPlaying(boolean playing) {
        actionPlaying = playing;
    }

    static void updateMusicState(boolean playing, boolean hasLyric, String l1, String l2,
                                 String previous, String next, String translation, boolean lowerActive,
                                 long coverVer, float bpm, long posMs, long posRealtimeMs, float energy) {
        musicPlaying = playing;
        musicWallpaper = new MusicWallpaper(playing && hasLyric, l1, l2, previous, next,
                translation, lowerActive, coverVer);
        if (bpm >= 55f && bpm <= 220f) {
            trackBpm = bpm;
        }
        phraseEnergy = Math.max(0.45f, Math.min(1.20f, energy));
        trackPosMs = Math.max(0L, posMs);
        trackPosRealtimeMs = posRealtimeMs;
        notifyListeners(getEffectiveMode());
    }

    static float getTrackBpm() {
        return trackBpm;
    }

    static float getPhraseEnergy() {
        return phraseEnergy;
    }

    static double getCurrentTrackPositionSec() {
        long base = trackPosMs;
        long ref = trackPosRealtimeMs;
        if (ref > 0L && musicPlaying) {
            long delta = SystemClock.elapsedRealtime() - ref;
            if (delta > 0L && delta < 300_000L) {
                base += delta;
            }
        }
        return base / 1000.0;
    }

    static boolean isMusicLyricActive() {
        return musicWallpaper.active;
    }

    static MusicWallpaper getMusicWallpaper() {
        return musicWallpaper;
    }

    private static void notifyListeners(RenderMode effective) {
        for (Listener l : listeners) {
            l.onRenderModeChanged(effective);
        }
    }
}
