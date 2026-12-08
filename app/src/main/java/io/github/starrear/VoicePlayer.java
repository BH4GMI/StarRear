package io.github.starrear;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.audiofx.Visualizer;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;

/**
 * Lightweight single-channel native voice player with real-time Lip-Sync envelope extraction.
 * - Uses Visualizer on the MediaPlayer's own audioSessionId for real waveform RMS mouth openness.
 * - Gracefully falls back to a natural speech syllable envelope if Visualizer is unavailable.
 * - Immediately closes mouth (0.0) when playback stops or completes.
 */
final class VoicePlayer {
    private static final String TAG = "RearNativeVoice";
    private final Object lock = new Object();
    private MediaPlayer player;
    private Visualizer visualizer;
    private byte[] waveformBuf;
    private volatile boolean playing = false;
    private volatile int speakingSlot = 0;
    private long playStartMs = 0L;
    private float smoothedLip = 0f;

    void play(Context context, String voiceFileName) {
        play(context, voiceFileName, 0);
    }

    void play(Context context, String voiceFileName, int slot) {
        if (context == null || voiceFileName == null || voiceFileName.isEmpty()) return;
        File file = new File(CharacterPack.getVoicesDir(context), voiceFileName);
        if (!file.isFile()) {
            file = CharacterPack.ensureAssetFileFromProvider(context, "voices/" + voiceFileName);
        }
        if (!file.isFile()) return;
        synchronized (lock) {
            releaseLocked();
            try {
                MediaPlayer mp = new MediaPlayer();
                player = mp;
                mp.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build());
                mp.setDataSource(file.getAbsolutePath());
                mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                    @Override
                    public void onCompletion(MediaPlayer m) {
                        synchronized (lock) {
                            if (player == m) {
                                releaseLocked();
                            }
                        }
                    }
                });
                mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                    @Override
                    public boolean onError(MediaPlayer m, int what, int extra) {
                        synchronized (lock) {
                            if (player == m) {
                                releaseLocked();
                            }
                        }
                        return true;
                    }
                });
                mp.prepare();
                attachVisualizerLocked(mp.getAudioSessionId());
                mp.start();
                speakingSlot = slot;
                playStartMs = SystemClock.uptimeMillis();
                playing = true;
            } catch (Throwable t) {
                Log.w(TAG, "Failed to play voice " + voiceFileName, t);
                releaseLocked();
            }
        }
    }

    private void attachVisualizerLocked(int sessionId) {
        if (sessionId <= 0) return;
        Visualizer v = null;
        try {
            v = new Visualizer(sessionId);
            int[] range = Visualizer.getCaptureSizeRange();
            int size = Math.max(range[0], Math.min(range[1], 128));
            v.setCaptureSize(size);
            v.setEnabled(true);
            visualizer = v;
            waveformBuf = new byte[size];
        } catch (Throwable ignored) {
            if (v != null) {
                try { v.release(); } catch (Throwable ignored2) {}
            }
            visualizer = null;
            waveformBuf = null;
        }
    }

    int getSpeakingSlot() {
        return speakingSlot;
    }

    boolean isPlaying() {
        return playing;
    }

    /**
     * Returns smoothed mouth-openness level [0..1] for the active voice clip.
     */
    float sampleLipSync(float dt) {
        float target = 0f;
        synchronized (lock) {
            if (playing && player != null) {
                boolean gotReal = false;
                if (visualizer != null && waveformBuf != null) {
                    try {
                        if (visualizer.getWaveForm(waveformBuf) == Visualizer.SUCCESS) {
                            double sumSq = 0.0;
                            for (byte b : waveformBuf) {
                                int centered = (b & 0xFF) - 128;
                                sumSq += centered * centered;
                            }
                            double rms = Math.sqrt(sumSq / waveformBuf.length) / 128.0;
                            target = (float) Math.min(1.0, Math.max(0.0, (rms - 0.025) * 4.2));
                            gotReal = true;
                        }
                    } catch (Throwable ignored) {}
                }
                if (!gotReal) {
                    // Natural Japanese speech syllable cadence fallback (~5-7 syllables/sec)
                    double t = (SystemClock.uptimeMillis() - playStartMs) / 1000.0;
                    double env = 0.5 + 0.5 * Math.sin(t * 17.5) * Math.cos(t * 6.3 + 0.7);
                    double pause = Math.sin(t * 2.6) > -0.65 ? 1.0 : 0.15;
                    target = (float) Math.min(0.92, Math.max(0.0, env * pause * 0.95));
                }
            }
        }
        float rate = target > smoothedLip ? 26f : 16f;
        smoothedLip += (target - smoothedLip) * Math.min(1f, dt * rate);
        if (smoothedLip < 0.01f && target == 0f) smoothedLip = 0f;
        return smoothedLip;
    }

    void stop() {
        synchronized (lock) {
            releaseLocked();
        }
    }

    private void releaseLocked() {
        playing = false;
        if (visualizer != null) {
            try { visualizer.setEnabled(false); } catch (Throwable ignored) {}
            try { visualizer.release(); } catch (Throwable ignored) {}
            visualizer = null;
        }
        waveformBuf = null;
        if (player != null) {
            try { player.stop(); } catch (Throwable ignored) {}
            try { player.release(); } catch (Throwable ignored) {}
            player = null;
        }
    }
}
