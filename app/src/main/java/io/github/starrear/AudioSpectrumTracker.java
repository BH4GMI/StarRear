package io.github.starrear;

import android.media.audiofx.Visualizer;
import android.util.Log;

import java.util.Arrays;

/**
 * Real-time system audio FFT spectrum & beat tracker backed by android.media.audiofx.Visualizer(0).
 * - Computes 28 smoothed log-spaced frequency bands, bass energy, beat pulse, and rhythm sway phase.
 * - Automatically suspends capture when wave is disabled or no music is playing (0% audio CPU).
 * - Gracefully falls back to music-active-gated rhythm envelope if host process lacks RECORD_AUDIO.
 */
final class AudioSpectrumTracker {
    private static final String TAG = "RearNativeAudio";
    static final int BAND_COUNT = 28;
    private static final float INV_LOG_97 = (float) (1.0 / Math.log1p(96.0));
    private static final float[] FALLBACK_BAND_SCALE = createFallbackBandScale();

    private Visualizer visualizer;
    private boolean visualizerFailed = false;
    private byte[] rawFft;
    private int cachedBins = -1;
    private final int[] bandBinStart = new int[BAND_COUNT];
    private final int[] bandBinEnd = new int[BAND_COUNT];
    private final float[] smoothedBands = new float[BAND_COUNT];
    private int fallbackTick;
    private boolean fallbackBandsValid;
    private float bassEnergy = 0f;
    private float bassAvg = 0.12f;
    private float beatPulse = 0f;
    private float swayPhase = 0f;
    private float nodPhase = 0f;
    private float musicBlend = 0f;
    private boolean lastMusicActive = false;
    private float smoothedBpm = 120f;
    private float smoothedPhraseEnergy = 1.0f;
    private boolean lastAodMode = false;

    // Real-time Low-Frequency Onset + Median IBI BPM estimator (zero per-frame alloc)
    private static final int ENERGY_HIST_SIZE = 43;
    private final float[] bassHistory = new float[ENERGY_HIST_SIZE];
    private int bassHistIdx = 0;
    private final long[] onsetTimesMs = new long[8];
    private final long[] onsetSortedBuf = new long[8];
    private final long[] onsetIbiBuf = new long[8];
    private int onsetCount = 0;
    private long lastOnsetMs = 0L;
    private float estimatedBpm = 120f;

    AudioSpectrumTracker() {}

    void update(boolean enabled, boolean allowActive, boolean suppressForVoice, boolean isAod, float dt, double timeSec) {
        lastAodMode = isAod;
        boolean musicPlaying = DisplayStateHub.isMusicLyricActive();
        if (!musicPlaying && lastMusicActive) {
            releaseVisualizer();
            musicBlend = 0f;
            bassEnergy = 0f;
            beatPulse = 0f;
            fallbackBandsValid = false;
            Arrays.fill(smoothedBands, 0f);
        }
        lastMusicActive = musicPlaying;
        if (!musicPlaying) return;

        if (!enabled || !allowActive || suppressForVoice) {
            releaseVisualizer();
            decayToZero(dt);
            return;
        }

        // Smooth 0.45s ease-in instead of snapping 0 -> 1
        musicBlend = Math.min(1.0f, musicBlend + dt / 0.45f);

        // Real-time low-frequency Onset + Median IBI BPM tracking, falling back to track BPM from song data
        boolean hasRealFft = false;
        if (!visualizerFailed) {
            hasRealFft = sampleOnsetBpm(dt);
        } else {
            estimatedBpm = DisplayStateHub.getTrackBpm();
            bassEnergy = 0.45f;
            beatPulse = 0f;
        }

        if (hasRealFft) {
            fallbackBandsValid = false;
        } else {
            updateFallbackBands((int) Math.floor(timeSec * 12.0));
        }

        // Smooth BPM and LRC phrase energy for C1-continuous phase velocity (zero jumps across tempo changes)
        float targetBpm = Math.max(60.0f, Math.min(220.0f, estimatedBpm));
        smoothedBpm += (targetBpm - smoothedBpm) * Math.min(1.0f, dt * 2.5f);
        float targetEnergy = DisplayStateHub.getPhraseEnergy();
        smoothedPhraseEnergy += (targetEnergy - smoothedPhraseEnergy) * Math.min(1.0f, dt * 1.4f);

        // Always use Half-Time (0.5x BPM) for relaxed bar-level body/head sway + true 1x BPM beat nod
        float swayBpm = smoothedBpm * 0.5f;
        if (isAod) {
            swayBpm = Math.min(swayBpm, 65.0f);
        }
        // True 1x BPM nod (2*PI per beat), softly capped <=145 BPM so 180+ BPM stays crisp without jitter
        float nodBpm = isAod ? 0f : (smoothedBpm <= 135.0f
                ? smoothedBpm
                : 135.0f + 12.0f * (float) Math.tanh((smoothedBpm - 135.0f) / 35.0f));

        swayPhase += dt * (float) (Math.PI * (swayBpm / 60.0f));
        if (swayPhase > Math.PI * 200.0) {
            swayPhase -= (float) (Math.PI * 200.0);
        }
        nodPhase += dt * (float) (2.0 * Math.PI * (nodBpm / 60.0f));
        if (nodPhase > Math.PI * 200.0) {
            nodPhase -= (float) (Math.PI * 200.0);
        }
    }

    private void updateFallbackBands(int tick) {
        if (fallbackBandsValid && tick == fallbackTick) return;
        fallbackTick = tick;
        fallbackBandsValid = true;
        for (int i = 0; i < BAND_COUNT; i++) {
            int h = (tick * 1103515245) ^ (i * 0x9E3779B9);
            h = ((h >>> 16) ^ h) * 0x45d9f3b;
            h = (h >>> 16) ^ h;
            float rnd = (h & 0xFFFF) / 65535.0f;
            smoothedBands[i] = (0.08f + 0.92f * rnd) * FALLBACK_BAND_SCALE[i];
        }
    }

    private static float[] createFallbackBandScale() {
        float[] scale = new float[BAND_COUNT];
        for (int i = 0; i < BAND_COUNT; i++) {
            float norm = (float) i / (BAND_COUNT - 1);
            float centerEnv = (float) Math.sin(norm * Math.PI);
            scale[i] = 0.28f + 0.72f * centerEnv;
        }
        return scale;
    }

    private boolean sampleOnsetBpm(float dt) {
        if (!sampleVisualizer(dt)) {
            bassEnergy = 0.45f;
            beatPulse = 0f;
            return false;
        }
        // Adaptive moving-average threshold on sub-bass energy (<150 Hz)
        float avg = 0f;
        for (float v : bassHistory) avg += v;
        avg /= ENERGY_HIST_SIZE;
        bassHistory[bassHistIdx] = bassEnergy;
        bassHistIdx = (bassHistIdx + 1) % ENERGY_HIST_SIZE;

        long nowMs = android.os.SystemClock.uptimeMillis();
        if (bassEnergy > avg * 1.35f && bassEnergy > 0.08f && (nowMs - lastOnsetMs) > 250L) {
            lastOnsetMs = nowMs;
            onsetTimesMs[onsetCount % onsetTimesMs.length] = nowMs;
            onsetCount++;
            int n = Math.min(onsetCount, onsetTimesMs.length);
            if (n >= 4) {
                System.arraycopy(onsetTimesMs, 0, onsetSortedBuf, 0, n);
                java.util.Arrays.sort(onsetSortedBuf, 0, n);
                int valid = 0;
                for (int i = 1; i < n; i++) {
                    long d = onsetSortedBuf[i] - onsetSortedBuf[i - 1];
                    if (d >= 300L && d <= 1000L) {
                        onsetIbiBuf[valid++] = d;
                    }
                }
                if (valid >= 2) {
                    java.util.Arrays.sort(onsetIbiBuf, 0, valid);
                    long medianIbi = onsetIbiBuf[valid / 2];
                    float bpm = 60000.0f / medianIbi;
                    if (bpm >= 65f && bpm <= 185f) {
                        estimatedBpm += (bpm - estimatedBpm) * 0.25f;
                    }
                }
            }
        }
        return true;
    }

    private boolean sampleVisualizer(float dt) {
        if (visualizer == null) {
            Visualizer v = null;
            try {
                v = new Visualizer(0);
                int[] range = Visualizer.getCaptureSizeRange();
                int size = Math.min(512, Math.max(range[0], Math.min(range[1], 256)));
                v.setCaptureSize(size);
                v.setEnabled(true);
                visualizer = v;
                rawFft = new byte[size];
                Log.i(TAG, "Real audio Visualizer(0) attached, captureSize=" + size);
            } catch (Throwable t) {
                if (v != null) {
                    try { v.release(); } catch (Throwable ignored) {}
                }
                visualizerFailed = true;
                Log.w(TAG, "Visualizer(0) unavailable in this process, using music-gated fallback: " + t.getMessage());
                releaseVisualizer();
                return false;
            }
        }

        try {
            if (visualizer.getFft(rawFft) != Visualizer.SUCCESS) {
                return false;
            }
        } catch (Throwable t) {
            releaseVisualizer();
            return false;
        }

        int bins = rawFft.length / 2;
        if (bins < 8) return false;
        if (bins != cachedBins) {
            cachedBins = bins;
            for (int i = 0; i < BAND_COUNT; i++) {
                float f0 = (float) i / BAND_COUNT;
                float f1 = (float) (i + 1) / BAND_COUNT;
                int b0 = Math.max(1, Math.min(bins - 1, (int) Math.floor(Math.pow(bins - 1, f0))));
                int b1 = Math.max(b0 + 1, Math.min(bins, (int) Math.ceil(Math.pow(bins - 1, f1))));
                bandBinStart[i] = b0;
                bandBinEnd[i] = b1;
            }
        }

        // Compute 28 log-spaced frequency bands from FFT bins
        float bassSum = 0f;
        int bassCount = 0;
        for (int i = 0; i < BAND_COUNT; i++) {
            int b0 = bandBinStart[i];
            int b1 = bandBinEnd[i];

            float maxMagSq = 0f;
            for (int b = b0; b < b1; b++) {
                float re = rawFft[b * 2];
                float im = rawFft[b * 2 + 1];
                float magSq = re * re + im * im;
                if (magSq > maxMagSq) maxMagSq = magSq;
            }
            // Logarithmic perceptual scaling
            float level = (float) (Math.log1p(Math.sqrt(maxMagSq)) * INV_LOG_97);
            if (level < 0.04f) level = 0f;
            if (level > 1.0f) level = 1.0f;

            float rate = level > smoothedBands[i] ? 22f : 8.5f;
            smoothedBands[i] += (level - smoothedBands[i]) * Math.min(1f, dt * rate);

            if (i < 5) {
                bassSum += smoothedBands[i];
                bassCount++;
            }
        }

        float curBass = bassCount > 0 ? (bassSum / bassCount) : 0f;
        bassEnergy += (curBass - bassEnergy) * Math.min(1f, dt * 14f);
        bassAvg += (curBass - bassAvg) * Math.min(1f, dt * 1.8f);

        float transientDiff = curBass - bassAvg * 1.18f;
        if (transientDiff > 0.06f) {
            beatPulse = Math.min(1.0f, Math.max(beatPulse, transientDiff * 3.2f));
        } else {
            beatPulse *= (float) Math.exp(-dt * 10.0);
        }
        return true;
    }

    private void decayToZero(float dt) {
        fallbackBandsValid = false;
        float decay = (float) Math.exp(-dt * 6.0);
        musicBlend *= decay;
        bassEnergy *= decay;
        beatPulse *= decay;
        for (int i = 0; i < BAND_COUNT; i++) {
            smoothedBands[i] *= decay;
        }
        if (musicBlend < 0.005f) {
            musicBlend = 0f;
        }
    }

    float[] getBands() {
        return smoothedBands;
    }

    float getMusicBlend() {
        return musicBlend;
    }

    float getBassEnergy() {
        return bassEnergy;
    }

    float getBeatPulse() {
        return beatPulse;
    }

    float getSwayPhase() {
        return swayPhase;
    }

    float getNodPhase() {
        return nodPhase;
    }

    boolean isAodSway() {
        return lastAodMode;
    }

    /**
     * Sway amplitude inversely proportional to BPM: slower songs sway broader, faster songs stay tighter.
     */
    float getSwayAmpFactor() {
        float bpm = Math.max(70.0f, Math.min(200.0f, smoothedBpm));
        float baseAmp = (float) Math.pow(115.0f / bpm, 0.78);
        baseAmp = Math.max(0.62f, Math.min(1.24f, baseAmp));
        return Math.min(1.28f, baseAmp * smoothedPhraseEnergy);
    }

    boolean isMusicActive() {
        return lastMusicActive;
    }

    void release() {
        releaseVisualizer();
    }

    private void releaseVisualizer() {
        if (visualizer != null) {
            try { visualizer.setEnabled(false); } catch (Throwable ignored) {}
            try { visualizer.release(); } catch (Throwable ignored) {}
            visualizer = null;
        }
    }
}
