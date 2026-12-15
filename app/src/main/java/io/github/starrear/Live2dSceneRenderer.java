package io.github.starrear;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.util.Log;
import android.view.MotionEvent;

import com.live2d.sdk.cubism.core.ICubismLogger;
import com.live2d.sdk.cubism.framework.CubismDefaultParameterId;
import com.live2d.sdk.cubism.framework.CubismFramework;
import com.live2d.sdk.cubism.framework.CubismFrameworkConfig;
import com.live2d.sdk.cubism.framework.ICubismLoadFileFunction;
import com.live2d.sdk.cubism.framework.effect.CubismLook;
import com.live2d.sdk.cubism.framework.id.CubismIdManager;
import com.live2d.sdk.cubism.framework.math.CubismMatrix44;
import com.live2d.sdk.cubism.framework.math.CubismModelMatrix;
import com.live2d.sdk.cubism.framework.model.CubismModel;
import com.live2d.sdk.cubism.framework.model.CubismUserModel;
import com.live2d.sdk.cubism.framework.motion.CubismExpressionMotion;
import com.live2d.sdk.cubism.framework.motion.CubismExpressionUpdater;
import com.live2d.sdk.cubism.framework.motion.CubismMotion;
import com.live2d.sdk.cubism.framework.physics.CubismPhysics;
import com.live2d.sdk.cubism.framework.rendering.CubismRenderer;
import com.live2d.sdk.cubism.framework.rendering.android.CubismRendererAndroid;
import com.live2d.sdk.cubism.framework.rendering.android.CubismShaderAndroid;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.Set;
import java.nio.charset.StandardCharsets;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Native OpenGL ES 2.0 Live2D renderer for MIUI rear screen.
 * - Zero Chromium/WebView overhead.
 * - Live hot-swap, background color, framing, interaction switches, and timed idle actions.
 */
public final class Live2dSceneRenderer implements SceneRenderer {
    private static final String TAG = "RearNativeL2D";
    private static final java.util.concurrent.ExecutorService CATALOG_EXECUTOR =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final String MODULE_PKG = "io.github.starrear";
    private static final int CAMERA_CUTOUT_PX = 296;
    private static final int LEGACY_WIDTH = 904;
    private static final int LEGACY_HEIGHT = 572;
    private static final float CAMERA_CUTOUT_FRACTION = CAMERA_CUTOUT_PX / (float) LEGACY_WIDTH;
    private static final int PRIORITY_IDLE = 1;
    private static final int PRIORITY_NORMAL = 2;
    private static final int PRIORITY_FORCE = 3;

    private final Context context;
    private final CharacterSnapshot characterSnapshot = new CharacterSnapshot();
    private boolean mirrorPass;
    private int snapshotConfigVersion = -1;
    private int snapshotReloadToken = -1;
    private DisplayStateHub.RenderMode snapshotMode;
    private boolean sceneValid;
    private double sceneTimeSec = Double.NaN;
    private boolean sceneAllowWave;
    private boolean sceneSnapshotAllowed;
    private boolean sceneCached;
    private boolean sceneMusicWallpaper;
    private DisplayStateHub.MusicWallpaper sceneWallpaper;
    private int sceneConfigVersion = -1;
    private int sceneReloadToken = -1;
    private DisplayStateHub.RenderMode sceneMode = DisplayStateHub.RenderMode.PAUSED;
    private final BackgroundMediaRenderer bgMedia;
    private final MusicBackdropRenderer musicBackdrop;
    private final OverlayBadgeRenderer badgeRenderer = new OverlayBadgeRenderer();
    private final VoicePlayer voicePlayer = new VoicePlayer();
    private final AudioSpectrumTracker audioSpectrum;
    private volatile boolean useFallback = false;
    private String loadErrorMessage = "";
    private int errorTexId = 0;
    private boolean errorTexDirty = false;
    private int retryCount = 0;
    private double lastRetrySec = -1.0;

    private AssetManager moduleAssets;
    private CharacterPack pack;
    private RearLive2dModel l2dModel;
    private final int[] glTextures = new int[16];
    private int glTextureCount = 0;

    // Optional second character slot for Duo mode (null / zero overhead when duoEnabled=false)
    private CharacterPack pack2;
    private RearLive2dModel l2dModel2;
    private final int[] glTextures2 = new int[16];
    private int glTextureCount2 = 0;
    private String loadedSecondCharId = "";
    private float appliedScaleMul2 = 1.0f;
    private float appliedOffsetX2 = -0.55f;
    private float appliedOffsetY2 = 0.0f;
    private int interactionIndex2 = 0;
    private volatile String pendingAction2 = null;
    private volatile String pendingVoiceFile = null;
    private volatile int pendingVoiceSlot = 0;

    private String loadedCharacterId = "";
    private int appliedReloadToken = -1;
    private float appliedScaleMul = 1.0f;
    private float appliedOffsetXDelta = 0.0f;
    private float appliedOffsetYDelta = 0.0f;

    private final CubismMatrix44 projection = CubismMatrix44.create();
    private final CubismMatrix44 mvp = CubismMatrix44.create();

    private int viewWidth = LEGACY_WIDTH;
    private int viewHeight = LEGACY_HEIGHT;
    private boolean projectionDirty = true;
    private volatile int displayCutoutLeft = -1;
    private volatile int displayCutoutTop = 0;
    private volatile int displayCutoutRight = 0;
    private volatile int displayCutoutBottom = 0;
    private double lastTimeSec = -1.0;
    private double lastAutoActionSec = -1.0;
    private double lastVoiceActiveSec = -1.0;
    private boolean musicWasPlayingBeforeVoice = false;
    private boolean firstFrameLogged = false;
    private int interactionIndex = 0;
    private int appliedEventToken = DisplayStateHub.getEventActionToken();
    private int appliedPreviewActionToken = DisplayStateHub.getPreviewActionToken();
    private int lastHourlyTriggeredHour = -1;
    private long lastHourlyMinuteBucket = -1L;
    private final RearTouchGesture touchGesture = new RearTouchGesture();
    private RearTouchGesture.Tap earlyTap;
    private RearLive2dModel earlyTapModel;
    private String earlyTapAction;
    private boolean earlyTapSecond;
    private final int doubleTapSlop;
    private volatile String pendingAction = null;

    // Smooth transition state for AOD, paused and active rendering.
    private double aodBackgroundFadeStartSec;
    private DisplayStateHub.RenderMode lastMode = null;
    private float currentBrightness = 1.0f;
    private float startBrightness = 1.0f;
    private float targetBrightness = 1.0f;
    private float currentBgScale = 1.0f;
    private float startBgScale = 1.0f;
    private float targetBgScale = 1.0f;
    private float currentLyricScale = 1.0f;
    private float startLyricScale = 1.0f;
    private float targetLyricScale = 1.0f;
    private float brightAnimElapsed = 1.0f;
    private float brightAnimDuration = 0.0f;
    private float currentPhysicsWeight = 0.0f;
    private float startPhysicsWeight = 0.0f;
    private float targetPhysicsWeight = 0.0f;
    private float physicsAnimElapsed = 1.0f;
    private float physicsAnimDuration = 0.0f;

    public Live2dSceneRenderer(Context context) {
        doubleTapSlop = android.view.ViewConfiguration.get(context).getScaledDoubleTapSlop();
        this.context = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;
        this.bgMedia = new BackgroundMediaRenderer(this.context);
        this.musicBackdrop = new MusicBackdropRenderer(this.context);
        this.audioSpectrum = new AudioSpectrumTracker();
    }

    @Override
    public void onSurfaceCreated() {
        useFallback = false;
        loadErrorMessage = "";
        retryCount = 0;
        lastRetrySec = -1.0;
        releaseErrorTexture();
        lastTimeSec = -1.0;
        lastAutoActionSec = -1.0;
        firstFrameLogged = false;
        loadedCharacterId = "";
        appliedReloadToken = DisplayStateHub.getReloadToken();
        resetTransitionState();
        characterSnapshot.invalidate();
        sceneValid = false;
        sceneTimeSec = Double.NaN;

        try {
            ensureFrameworkStarted();
            CubismShaderAndroid.deleteInstance();
            while (GLES20.glGetError() != GLES20.GL_NO_ERROR) {
                // Drain stale GL errors across context switches
            }
            CATALOG_EXECUTOR.execute(this::scanAndReportCharacters);

            RearConfig cfg = DisplayStateHub.getConfig();
            loadCharacterIntoGl(cfg.activeCharacter, cfg);
        } catch (Throwable t) {
            Log.e(TAG, "Failed to initialize Live2D scene", t);
            releaseNativeResources();
            enterErrorState(t);
        }
    }

    @Override
    public void onSurfaceChanged(int width, int height) {
        int nextW = Math.max(1, width);
        int nextH = Math.max(1, height);
        boolean sizeChanged = (nextW != viewWidth || nextH != viewHeight || projectionDirty);
        viewWidth = nextW;
        viewHeight = nextH;
        if (useFallback) {
            errorTexDirty = true;
            return;
        }
        if (sizeChanged) {
            updateProjection(viewWidth, viewHeight, effectiveCutoutLeft(), effectiveCutoutRight());
            projectionDirty = false;
        }
        if (l2dModel != null) {
            l2dModel.setRenderTargetSize(viewWidth, viewHeight);
        }
        if (l2dModel2 != null) {
            l2dModel2.setRenderTargetSize(viewWidth, viewHeight);
        }
    }

    @Override
    public void setMirrorPass(boolean mirror) {
        mirrorPass = mirror;
    }

    @Override
    public void setDisplayCutout(int leftPx, int topPx, int rightPx, int bottomPx) {
        int l = Math.max(0, leftPx);
        int t = Math.max(0, topPx);
        int r = Math.max(0, rightPx);
        int b = Math.max(0, bottomPx);
        if (displayCutoutLeft == l && displayCutoutTop == t
                && displayCutoutRight == r && displayCutoutBottom == b) {
            return;
        }
        displayCutoutLeft = l;
        displayCutoutTop = t;
        displayCutoutRight = r;
        displayCutoutBottom = b;
        projectionDirty = true;
    }

    @Override
    public void onDrawFrame(double timeSeconds, DisplayStateHub.RenderMode mode) {
        RearConfig cfg = DisplayStateHub.getConfig();
        int reloadToken = DisplayStateHub.getReloadToken();

        if (!cfg.activeCharacter.equals(loadedCharacterId) || reloadToken != appliedReloadToken) {
            appliedReloadToken = reloadToken;
            hotSwapCharacter(cfg);
        } else if (!useFallback && l2dModel != null
                && (Float.compare(cfg.scaleMultiplier, appliedScaleMul) != 0
                || Float.compare(cfg.offsetXDelta, appliedOffsetXDelta) != 0
                || Float.compare(cfg.offsetYDelta, appliedOffsetYDelta) != 0)) {
            l2dModel.applyFraming(cfg.scaleMultiplier, cfg.offsetXDelta, cfg.offsetYDelta);
            appliedScaleMul = cfg.scaleMultiplier;
            appliedOffsetXDelta = cfg.offsetXDelta;
            appliedOffsetYDelta = cfg.offsetYDelta;
        }

        // Sync optional second character for Duo mode
        if (!useFallback) {
            syncSecondCharacter(cfg);
        }

        if (useFallback || l2dModel == null) {
            if (isUserUnlockedSafe()) {
                double retryInterval = retryCount < 5 ? 3.0 : 8.0;
                if (lastRetrySec < 0.0 || (timeSeconds - lastRetrySec) >= retryInterval) {
                    lastRetrySec = timeSeconds;
                    retryCount++;
                    errorTexDirty = true;
                    RearNativeModule.syncConfigFromProvider(context);
                    cfg = DisplayStateHub.getConfig();
                    hotSwapCharacter(cfg);
                }
            }
            if (useFallback || l2dModel == null) {
                drawErrorFrame();
                return;
            }
        }

        if (!sceneValid || timeSeconds != sceneTimeSec) {
            updateScene(timeSeconds, mode, cfg, reloadToken);
            sceneTimeSec = timeSeconds;
            sceneValid = true;
        }
        submitFrame(cfg, mode);
    }

    /**
     * Advances every per-frame simulation exactly once per scene instant. The rear and mirror passes
     * of one tick share this result instead of stepping physics, spectrum and lip-sync twice (the
     * second pass used to run with a degenerate 1 ms delta).
     */
    private void updateScene(double timeSeconds, DisplayStateHub.RenderMode mode, RearConfig cfg, int reloadToken) {
        boolean resumedFromPause = lastTimeSec >= 0.0 && (timeSeconds - lastTimeSec) > 0.35;
        float dt;
        if (lastTimeSec < 0.0 || resumedFromPause) {
            dt = 1.0f / 60.0f;
            if (lastTimeSec < 0.0) {
                lastAutoActionSec = timeSeconds;
            }
        } else {
            dt = (float) (timeSeconds - lastTimeSec);
            if (dt < 0.001f) dt = 0.001f;
            if (dt > 0.1f) dt = 0.1f;
        }
        lastTimeSec = timeSeconds;

        if (mode == DisplayStateHub.RenderMode.AOD && lastMode != mode) {
            voicePlayer.stop();
        }
        updateModeTransitions(mode, cfg, resumedFromPause, dt, timeSeconds);

        // External event trigger (e.g. power connected easter egg)
        int eventTok = DisplayStateHub.getEventActionToken();
        if (eventTok != appliedEventToken) {
            appliedEventToken = eventTok;
            if (hasUsableAction(pack)) {
                pendingAction = pickAction(pack, cfg, interactionIndex);
                interactionIndex++;
                lastAutoActionSec = timeSeconds;
                if (cfg.voiceEnabled && !pack.chargingVoice.isEmpty()) {
                    pendingVoiceFile = pack.chargingVoice;
                }
            }
        }

        // Settings page preview: show one specific action even if it is not selected.
        int previewTok = DisplayStateHub.getPreviewActionToken();
        if (previewTok != appliedPreviewActionToken) {
            appliedPreviewActionToken = previewTok;
            String previewAction = DisplayStateHub.getPreviewActionName();
            if (previewAction != null && !previewAction.isEmpty()) {
                pendingAction = previewAction;
                lastAutoActionSec = timeSeconds;
            }
        }

        // Hourly chime easter egg (minute-bucket cached: zero per-frame Calendar GC)
        if (cfg.hourlyActionEnabled
                && hasUsableAction(pack)
                && (mode == DisplayStateHub.RenderMode.ACTIVE || mode == DisplayStateHub.RenderMode.IDLE)) {
            long minBucket = System.currentTimeMillis() / 60000L;
            if (minBucket != lastHourlyMinuteBucket) {
                lastHourlyMinuteBucket = minBucket;
                Calendar cal = Calendar.getInstance();
                int hour = cal.get(Calendar.HOUR_OF_DAY);
                int minute = cal.get(Calendar.MINUTE);
                if (minute == 0 && hour != lastHourlyTriggeredHour) {
                    lastHourlyTriggeredHour = hour;
                    if (pendingAction == null) {
                        pendingAction = pickAction(pack, cfg, interactionIndex);
                        interactionIndex++;
                        lastAutoActionSec = timeSeconds;
                    }
                }
            }
        }

        // Timed idle interaction while rear display is awake.
        if (cfg.idleActionEnabled
                && (mode == DisplayStateHub.RenderMode.ACTIVE || mode == DisplayStateHub.RenderMode.IDLE)
                && hasUsableAction(pack)) {
            if (lastAutoActionSec < 0.0) {
                lastAutoActionSec = timeSeconds;
            } else if ((timeSeconds - lastAutoActionSec) >= cfg.idleActionIntervalSec) {
                lastAutoActionSec = timeSeconds;
                if (pendingAction == null) {
                    pendingAction = pickAction(pack, cfg, interactionIndex);
                    interactionIndex++;
                }
            }
        }

        String action = pendingAction;
        if (action != null) {
            pendingAction = null;
            l2dModel.triggerAction(action);
        }
        String action2 = pendingAction2;
        if (action2 != null && l2dModel2 != null) {
            pendingAction2 = null;
            l2dModel2.triggerAction(action2);
        }
        updateTapAction(cfg, mode, android.os.SystemClock.uptimeMillis());
        String voiceFile = pendingVoiceFile;
        if (voiceFile != null) {
            int slot = pendingVoiceSlot;
            pendingVoiceFile = null;
            if (cfg.voiceEnabled && mode != DisplayStateHub.RenderMode.AOD) {
                voicePlayer.play(context, voiceFile, slot);
            }
        }
        RearTouchGesture.Position gaze = cfg.eyeFollowEnabled ? touchGesture.target() : null;
        float gazeX1 = 0f;
        float gazeX2 = 0f;
        float gazeY = gaze == null ? 0f : 1f - gaze.y * 2f;
        if (gaze != null) {
            if (cfg.duoEnabled && pack2 != null && l2dModel2 != null) {
                float aspect = (float) viewWidth / (float) Math.max(1, viewHeight);
                float touchModelX = (gaze.x * 2.0f - 1.0f) * aspect - effectiveCutoutNetFraction() * aspect;
                float x1 = (pack != null ? pack.offsetX : 0f) + cfg.offsetXDelta;
                float x2 = pack2.offsetX + cfg.secondOffsetX;
                gazeX1 = Math.max(-1f, Math.min(1f, (touchModelX - x1) * 1.15f));
                gazeX2 = Math.max(-1f, Math.min(1f, (touchModelX - x2) * 1.15f));
            } else {
                float leftFrac = effectiveLeftSafeFraction();
                float rightFrac = effectiveRightSafeFraction();
                float span = Math.max(0.2f, rightFrac - leftFrac);
                gazeX1 = Math.max(-1f, Math.min(1f,
                        (gaze.x - leftFrac) / span * 2f - 1f));
                gazeX2 = gazeX1;
            }
        }
        l2dModel.setLookTarget(gazeX1, gazeY, gaze != null, timeSeconds);
        if (l2dModel2 != null) l2dModel2.setLookTarget(gazeX2, gazeY, gaze != null, timeSeconds);

        boolean voiceSpeaking = voicePlayer.isPlaying();
        if (voiceSpeaking) {
            lastVoiceActiveSec = timeSeconds;
        }
        boolean voiceCooldown = voiceSpeaking || (lastVoiceActiveSec >= 0.0 && (timeSeconds - lastVoiceActiveSec) < 0.65);
        if (!voiceCooldown) {
            musicWasPlayingBeforeVoice = audioSpectrum.isMusicActive();
        }

        boolean allowWave = (mode != DisplayStateHub.RenderMode.PAUSED);
        sceneAllowWave = allowWave;
        boolean isAodMode = (mode == DisplayStateHub.RenderMode.AOD);
        // A recognized music session may start while the character is still speaking.
        boolean suppressWave = voiceCooldown && !musicWasPlayingBeforeVoice
                && !DisplayStateHub.isMusicLyricActive();
        audioSpectrum.update(cfg.waveEnabled, allowWave, suppressWave, isAodMode, dt, timeSeconds);

        float swayBlend = (cfg.waveEnabled && !suppressWave)
                ? (audioSpectrum.getMusicBlend() * audioSpectrum.getSwayAmpFactor() * 0.9f) : 0f;
        float swayPhase = audioSpectrum.getSwayPhase();
        float nodPhase = audioSpectrum.getNodPhase();
        boolean isAodSway = audioSpectrum.isAodSway();
        float beatPulse = audioSpectrum.getBeatPulse();

        float lipLevel = voicePlayer.sampleLipSync(dt);
        int lipSlot = voicePlayer.getSpeakingSlot();
        float lip1 = (lipSlot == 0) ? lipLevel : 0f;
        float lip2 = (lipSlot == 1) ? lipLevel : 0f;

        float physicsWeight = currentPhysicsWeight;
        DisplayStateHub.MusicWallpaper wallpaper = DisplayStateHub.getMusicWallpaper();
        boolean snapshotAllowed = !mirrorPass && mode == DisplayStateHub.RenderMode.AOD && cfg.dimFreeze
                && gaze == null && !l2dModel.isLookSettling()
                && (l2dModel2 == null || !l2dModel2.isLookSettling())
                && action == null && action2 == null && !voiceCooldown
                && !wallpaper.active && !audioSpectrum.isMusicActive()
                && !l2dModel.isPlayingInteraction()
                && (l2dModel2 == null || !l2dModel2.isPlayingInteraction());
        int configVersion = DisplayStateHub.getConfigVersion();
        sceneMusicWallpaper = wallpaper.active;
        sceneWallpaper = wallpaper;
        sceneSnapshotAllowed = snapshotAllowed;
        sceneConfigVersion = configVersion;
        sceneReloadToken = reloadToken;
        sceneMode = mode;
        if (!mirrorPass && (!snapshotAllowed || snapshotConfigVersion != configVersion
                || snapshotReloadToken != reloadToken || snapshotMode != mode)) {
            characterSnapshot.invalidate();
        }
        boolean cached = snapshotAllowed && characterSnapshot.matches(viewWidth, viewHeight);
        sceneCached = cached;
        if (!cached) {
            float ambientScale = !isAodMode ? 1.0f : (cfg.dimFreeze ? 0.0f : 0.72f);
            float motionGain = (cfg.motionAmplitudePercent - 100) / 100f;
            l2dModel.update(dt, physicsWeight, swayBlend, swayPhase, nodPhase, ambientScale,
                    isAodSway, beatPulse, lip1, 0f, motionGain);
            if (l2dModel2 != null) {
                l2dModel2.update(dt, physicsWeight, swayBlend * 0.88f, swayPhase + 0.85f,
                        nodPhase + 0.42f, ambientScale, isAodSway, beatPulse, lip2, 2.1f, motionGain);
            }
        }

        boolean actPlaying = l2dModel.isPlayingInteraction()
                || (l2dModel2 != null && l2dModel2.isPlayingInteraction());
        DisplayStateHub.setActionPlaying(actPlaying);
    }

    private void submitFrame(RearConfig cfg, DisplayStateHub.RenderMode mode) {
        // Clear full OLED surface including camera side with user-selected background color or custom media.
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
        GLES20.glViewport(0, 0, viewWidth, viewHeight);
        float bgScale = currentBgScale;
        float r = (Color.red(cfg.bgColor) / 255.0f) * bgScale;
        float g = (Color.green(cfg.bgColor) / 255.0f) * bgScale;
        float b = (Color.blue(cfg.bgColor) / 255.0f) * bgScale;
        GLES20.glClearColor(r, g, b, 1f);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);

        bgMedia.sync(cfg);
        bgMedia.setPlaybackActive(mode == DisplayStateHub.RenderMode.ACTIVE
                || mode == DisplayStateHub.RenderMode.IDLE);
        // AOD layered brightness: character stays at 1.0 (OLED dims in AOD, no dark flash on wake);
        // background & lyric/wave transition smoothly between AOD levels and active levels
        float charBright = currentBrightness;
        float lyricWaveBright = currentLyricScale;
        boolean musicWallpaper = sceneMusicWallpaper;
        if (musicWallpaper) {
            musicBackdrop.drawBackdrop(cfg.bgColor, sceneWallpaper, viewWidth, viewHeight, bgScale,
                    (float) sceneTimeSec);
        } else {
            musicBackdrop.releaseLyrics();
            bgMedia.draw(viewWidth, viewHeight, bgScale);
        }
        if (cfg.waveEnabled && sceneAllowWave) {
            float waveBlend = audioSpectrum.getMusicBlend() * (musicWallpaper ? 0.26f : 1f);
            bgMedia.drawWave(cfg.waveColor, audioSpectrum.getBands(),
                    audioSpectrum.getBassEnergy(), waveBlend, lyricWaveBright, viewWidth, viewHeight);
        }
        if (musicWallpaper) musicBackdrop.drawLyrics(sceneWallpaper, viewWidth, viewHeight, lyricWaveBright);
        if (projectionDirty) {
            updateProjection(viewWidth, viewHeight, effectiveCutoutLeft(), effectiveCutoutRight());
            projectionDirty = false;
        }

        if (!mirrorPass && sceneCached) {
            musicBackdrop.drawTextureQuad(characterSnapshot.texture(), charBright, 1f, -1f, true);
        } else if (!mirrorPass && sceneSnapshotAllowed && characterSnapshot.begin(viewWidth, viewHeight)) {
            boolean captured = false;
            try {
                drawCharacters(1f, 1f);
                captured = true;
            } finally {
                characterSnapshot.end(captured);
            }
            snapshotConfigVersion = sceneConfigVersion;
            snapshotReloadToken = sceneReloadToken;
            snapshotMode = sceneMode;
            musicBackdrop.drawTextureQuad(characterSnapshot.texture(), charBright, 1f, -1f, true);
        } else {
            drawCharacters(charBright, 1f);
        }

        // Draw optional Name / Time HUD badges (no debug subtitle)
        badgeRenderer.draw(cfg, pack != null ? pack.displayName : "",
                viewWidth, viewHeight, lyricWaveBright, !musicWallpaper);

        if (!firstFrameLogged) {
            firstFrameLogged = true;
            int glErr = GLES20.glGetError();
            // Optional one-shot diagnostic for devices whose secondary screencap is black.
            if (Log.isLoggable("RearMeshProbe", Log.DEBUG) && viewWidth >= 128 && viewHeight >= 128) {
                java.nio.ByteBuffer pixels = java.nio.ByteBuffer.allocateDirect(128 * 128 * 4);
                GLES20.glReadPixels((viewWidth - 128)/2, (viewHeight - 128)/2, 128, 128,
                        GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels);
                int lit = 0, colored = 0;
                for (int i = 0; i < pixels.capacity(); i += 4) {
                    int red = pixels.get(i) & 255, green = pixels.get(i+1) & 255, blue = pixels.get(i+2) & 255;
                    if (red + green + blue > 30) lit++;
                    if (Math.max(red, Math.max(green, blue)) - Math.min(red, Math.min(green, blue)) > 16) colored++;
                }
                Log.d("RearMeshProbe", "Center 128x128 lit=" + lit + " colored=" + colored + " error=" + GLES20.glGetError());
            }
            CubismModel cm = l2dModel.getModel();
            CubismRendererAndroid cra = l2dModel.getAndroidRenderer();
            float[] m = mvp.getArray();
            Log.i(TAG, String.format(
                    "First frame diag: char=%s canvas=%.2fx%.2f drawables=%d drawn=%d culled=%d blend=%s mask=%s mvp=[%.3f,%.3f,tx=%.3f,ty=%.3f] glErr=0x%x",
                    pack.id, cm.getCanvasWidth(), cm.getCanvasHeight(),
                    cm.getDrawableCount(), cra.getLastDrawnCount(), cra.getLastCulledCount(),
                    cm.isBlendModeEnabled(), cm.isUsingMasking(),
                    m[0], m[5], m[12], m[13], glErr));
        }
    }

    private void drawCharacters(float brightness, float opacity) {
        if (l2dModel2 != null) {
            l2dModel2.getAndroidRenderer().setModelColor(brightness, brightness, brightness, opacity);
            mvp.setMatrix(projection);
            l2dModel2.draw(mvp);
        }
        l2dModel.getAndroidRenderer().setModelColor(brightness, brightness, brightness, opacity);
        mvp.setMatrix(projection);
        l2dModel.draw(mvp);
    }

    @Override
    public void onTouch(float normalizedX, float normalizedY, int actionMasked, int width, int height, long eventTime) {
        if (useFallback) {
            return;
        }
        float x = Math.max(0f, Math.min(1f, normalizedX));
        float y = Math.max(0f, Math.min(1f, normalizedY));
        if (actionMasked == MotionEvent.ACTION_DOWN) {
            touchGesture.down(x, y, width, height, eventTime, doubleTapSlop);
        } else if (actionMasked == MotionEvent.ACTION_MOVE) {
            touchGesture.move(x, y, eventTime);
        } else if (actionMasked == MotionEvent.ACTION_UP) {
            touchGesture.up(x, y, eventTime, android.view.ViewConfiguration.getDoubleTapTimeout());
        } else if (actionMasked == MotionEvent.ACTION_CANCEL) {
            touchGesture.cancel();
        }
    }

    private void updateTapAction(RearConfig cfg, DisplayStateHub.RenderMode mode, long now) {
        boolean allowTap = cfg.touchActionEnabled && (mode == DisplayStateHub.RenderMode.ACTIVE
                || mode == DisplayStateHub.RenderMode.IDLE);
        if (mode == DisplayStateHub.RenderMode.AOD || mode == DisplayStateHub.RenderMode.PAUSED) {
            touchGesture.cancel();
            l2dModel.cancelTapAction();
            if (l2dModel2 != null) l2dModel2.cancelTapAction();
        } else if (!cfg.touchActionEnabled) {
            touchGesture.cancelPendingTap();
        }
        if (earlyTap != null) {
            RearLive2dModel currentModel = earlyTapSecond ? l2dModel2 : l2dModel;
            if (earlyTapModel != currentModel) {
                clearEarlyTap();
            } else if (!allowTap || earlyTap.cancelled) {
                earlyTapModel.cancelTapAction();
                clearEarlyTap();
            } else if (now > earlyTap.confirmAfter) {
                confirmEarlyTap(cfg);
            }
        }
        if (!allowTap || earlyTap != null) return;
        RearTouchGesture.Tap tap = touchGesture.takeReadyTap(now);
        if (tap == null || tap.cancelled) return;

        earlyTapSecond = false;
        if (cfg.duoEnabled && pack2 != null && l2dModel2 != null) {
            float aspect = (float) viewWidth / (float) Math.max(1, viewHeight);
            float touchModelX = (tap.x * 2.0f - 1.0f) * aspect - effectiveCutoutNetFraction() * aspect;
            float x1 = pack.offsetX + cfg.offsetXDelta;
            float x2 = pack2.offsetX + cfg.secondOffsetX;
            earlyTapSecond = Math.abs(touchModelX - x2) < Math.abs(touchModelX - x1);
        }
        earlyTapModel = earlyTapSecond ? l2dModel2 : l2dModel;
        CharacterPack targetPack = earlyTapSecond ? pack2 : pack;
        earlyTapAction = pickAction(targetPack, cfg,
                earlyTapSecond ? interactionIndex2 : interactionIndex);
        earlyTap = tap;

        if (earlyTapAction != null) earlyTapModel.startEarlyTapAction(earlyTapAction);
        if (now > tap.confirmAfter) confirmEarlyTap(cfg);
    }

    private void confirmEarlyTap(RearConfig cfg) {
        if (earlyTapAction != null) {
            earlyTapModel.confirmEarlyTapAction(earlyTapAction);
            if (earlyTapSecond) {
                interactionIndex2++;
            } else {
                interactionIndex++;
                lastAutoActionSec = lastTimeSec;
            }
        }
        CharacterPack targetPack = earlyTapSecond ? pack2 : pack;
        if (cfg.voiceEnabled && !targetPack.voices.isEmpty() && shouldPlayVoiceForAction(earlyTapAction)) {
            pendingVoiceSlot = earlyTapSecond ? 1 : 0;
            pendingVoiceFile = pickVoiceFile(targetPack, cfg, earlyTapSecond ? interactionIndex2 : interactionIndex);
        }
        clearEarlyTap();
    }

    private void clearEarlyTap() {
        earlyTap = null;
        earlyTapModel = null;
        earlyTapAction = null;
    }

    private static boolean shouldPlayVoiceForAction(String action) {
        if (action == null || action.isEmpty()) return true;
        String lower = action.toLowerCase(java.util.Locale.US);
        // Mute angry, serious, and eyes-closed / contemplative / sad actions
        return !lower.contains("angry")
                && !lower.contains("serious")
                && !lower.contains("sad")
                && !lower.contains("cry")
                && !lower.contains("wink")
                && !lower.contains("shame")
                && !lower.contains("thinking")
                && !lower.contains("sigh")
                && !lower.contains("sleep")
                && !lower.contains("close")
                && !lower.contains("kandou");
    }

    @Override
    public void onRelease() {
        try {
            audioSpectrum.release();
            voicePlayer.stop();
            badgeRenderer.release();
            characterSnapshot.release();
            musicBackdrop.release();
            bgMedia.release();
            releaseSecondCharacter();
            releaseNativeResources();
            releaseErrorTexture();
        } finally {
            CubismShaderAndroid.deleteInstance();
        }
    }

    private static boolean hasUsableAction(CharacterPack p) {
        if (p == null) return false;
        if (!p.interactionActions.isEmpty()) return true;
        for (String group : p.motions.keySet()) {
            if (group != null && !group.isEmpty()
                    && !group.equals(p.idleGroup) && !group.startsWith("idle")) {
                return true;
            }
        }
        return false;
    }

    private static String pickAction(CharacterPack p, RearConfig cfg, int seq) {
        if (p == null) return null;
        List<String> all = new ArrayList<>();
        for (String group : p.motions.keySet()) {
            if (group == null || group.isEmpty()) continue;
            if (group.equals(p.idleGroup) || group.startsWith("idle")) continue;
            if (!all.contains(group)) all.add(group);
        }
        if (all.isEmpty()) return null;
        String selected = cfg != null ? cfg.selectedActions : "*";
        List<String> pool = new ArrayList<>();
        if (selected == null || selected.isEmpty() || "*".equals(selected)) {
            pool.addAll(all);
        } else {
            java.util.HashSet<String> set = new java.util.HashSet<>();
            for (String part : selected.split(",")) {
                String t = part.trim();
                if (!t.isEmpty()) set.add(t);
            }
            for (String action : all) {
                if (set.contains(action)) pool.add(action);
            }
            if (pool.isEmpty()) pool.addAll(all);
        }
        return pool.get(Math.abs(seq) % pool.size());
    }

    private static String pickVoiceFile(CharacterPack p, RearConfig cfg, int seq) {
        if (p == null || p.voices.isEmpty()) return null;
        if (RearConfig.VOICE_MODE_FIXED.equals(cfg.voiceMode)
                && !cfg.fixedVoiceFile.isEmpty()
                && p.voices.contains(cfg.fixedVoiceFile)) {
            return cfg.fixedVoiceFile;
        }
        return p.voices.get(Math.abs(seq) % p.voices.size());
    }

    private void syncSecondCharacter(RearConfig cfg) {
        if (!cfg.duoEnabled) {
            if (l2dModel2 != null || !loadedSecondCharId.isEmpty()) {
                releaseSecondCharacter();
            }
            return;
        }
        if (!cfg.secondCharacter.equals(loadedSecondCharId) || l2dModel2 == null) {
            releaseSecondCharacter();
            try {
                pack2 = CharacterPack.loadById(context, cfg.secondCharacter);
                if (!"cubism4".equalsIgnoreCase(pack2.format)) {
                    pack2 = null;
                    loadedSecondCharId = cfg.secondCharacter;
                    return;
                }
                l2dModel2 = new RearLive2dModel(pack2);
                l2dModel2.loadAndSetup(Math.max(1, viewWidth), Math.max(1, viewHeight),
                        cfg.secondScale, cfg.secondOffsetX, cfg.secondOffsetY);
                glTextureCount2 = uploadTexturesFor(pack2, l2dModel2, glTextures2);
                l2dModel2.playIdle(PRIORITY_IDLE);
                loadedSecondCharId = cfg.secondCharacter;
                appliedScaleMul2 = cfg.secondScale;
                appliedOffsetX2 = cfg.secondOffsetX;
                appliedOffsetY2 = cfg.secondOffsetY;
                Log.i(TAG, "Loaded Duo 2nd character: " + pack2.id);
            } catch (Throwable t) {
                Log.w(TAG, "Failed to load Duo 2nd character " + cfg.secondCharacter, t);
                releaseSecondCharacter();
                loadedSecondCharId = cfg.secondCharacter;
            }
        } else if (Float.compare(cfg.secondScale, appliedScaleMul2) != 0
                || Float.compare(cfg.secondOffsetX, appliedOffsetX2) != 0
                || Float.compare(cfg.secondOffsetY, appliedOffsetY2) != 0) {
            l2dModel2.applyFraming(cfg.secondScale, cfg.secondOffsetX, cfg.secondOffsetY);
            appliedScaleMul2 = cfg.secondScale;
            appliedOffsetX2 = cfg.secondOffsetX;
            appliedOffsetY2 = cfg.secondOffsetY;
        }
    }

    private void releaseSecondCharacter() {
        if (glTextureCount2 > 0) {
            try { GLES20.glDeleteTextures(glTextureCount2, glTextures2, 0); } catch (Throwable ignored) {}
            glTextureCount2 = 0;
        }
        if (l2dModel2 != null) {
            try { l2dModel2.releaseModel(); } catch (Throwable ignored) {}
            l2dModel2 = null;
        }
        pack2 = null;
        loadedSecondCharId = "";
    }

    private int uploadTexturesFor(CharacterPack targetPack, RearLive2dModel targetModel, int[] targetIds) {
        int count = Math.min(targetPack.textureFiles.size(), targetIds.length);
        if (count == 0) return 0;
        GLES20.glGenTextures(count, targetIds, 0);
        int uploaded = 0;
        int maxTexDim = Math.max(viewWidth, viewHeight) > 1024 ? 1024 : 768;
        for (int i = 0; i < count; i++) {
            File texFile = targetPack.textureFiles.get(i);
            Bitmap bmp = decodeTextureDownsampled(texFile, maxTexDim);
            if (bmp == null) continue;
            try {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, targetIds[i]);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);
                GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
                targetModel.getAndroidRenderer().bindTexture(i, targetIds[i]);
            } finally {
                bmp.recycle();
            }
        }
        targetModel.getAndroidRenderer().isPremultipliedAlpha(true);
        return count;
    }

    private void enterErrorState(Throwable t) {
        useFallback = true;
        String cls = (t != null) ? t.getClass().getSimpleName() : "Error";
        String msg = (t != null && t.getMessage() != null) ? t.getMessage() : "";
        if (msg.length() > 140) msg = msg.substring(0, 140) + "...";
        loadErrorMessage = "RearNative 加载失败\n" + cls + (msg.isEmpty() ? "" : (": " + msg));
        errorTexDirty = true;
    }

    private void releaseErrorTexture() {
        if (errorTexId != 0) {
            GLES20.glDeleteTextures(1, new int[]{errorTexId}, 0);
            errorTexId = 0;
        }
        errorTexDirty = false;
    }

    private void drawErrorFrame() {
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
        GLES20.glViewport(0, 0, viewWidth, viewHeight);
        GLES20.glClearColor(0.06f, 0.07f, 0.11f, 1f);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        if (errorTexDirty || errorTexId == 0) {
            uploadErrorTexture();
        }
        if (errorTexId != 0) {
            musicBackdrop.drawTextureQuad(errorTexId, 1f, 1f, 1f, false);
        }
    }

    private boolean isUserUnlockedSafe() {
        try {
            android.os.UserManager um = (android.os.UserManager) context.getSystemService(Context.USER_SERVICE);
            return um == null || um.isUserUnlocked();
        } catch (Throwable ignored) {
            return true;
        }
    }

    private void uploadErrorTexture() {
        errorTexDirty = false;
        int w = Math.max(256, viewWidth);
        int h = Math.max(160, viewHeight);
        boolean locked = !isUserUnlockedSafe();
        boolean warmingUp = locked || retryCount < 3;
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        try {
            android.graphics.Canvas c = new android.graphics.Canvas(bmp);

            // Deep starry night gradient backdrop
            android.graphics.Paint bgPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            bgPaint.setShader(new android.graphics.LinearGradient(
                    0f, 0f, w, h,
                    new int[]{Color.rgb(15, 20, 38), Color.rgb(26, 30, 56), Color.rgb(18, 24, 44)},
                    new float[]{0f, 0.55f, 1f},
                    android.graphics.Shader.TileMode.CLAMP));
            c.drawRect(0f, 0f, w, h, bgPaint);

            // Subtle decorative stars & soft glow
            int safeLeft = Math.round(w * (effectiveLeftSafeFraction() + 0.04f));
            int safeRight = Math.round(w * (effectiveRightSafeFraction() - 0.04f));
            float cx = (safeLeft + safeRight) * 0.5f;
            float cy = h * 0.5f;
            android.graphics.Paint glowPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            glowPaint.setShader(new android.graphics.RadialGradient(
                    cx, cy, Math.max(w, h) * 0.42f,
                    Color.argb(65, 130, 195, 255), Color.argb(0, 130, 195, 255),
                    android.graphics.Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, Math.max(w, h) * 0.42f, glowPaint);

            android.graphics.Paint starPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            float[][] stars = {
                    {0.38f, 0.18f, 3.2f, 210}, {0.84f, 0.22f, 2.5f, 180},
                    {0.44f, 0.78f, 2.2f, 160}, {0.78f, 0.76f, 3.0f, 195},
                    {0.62f, 0.15f, 2.0f, 150}, {0.90f, 0.52f, 2.4f, 170},
                    {0.48f, 0.28f, 1.8f, 140}, {0.72f, 0.84f, 2.1f, 155}
            };
            for (float[] st : stars) {
                starPaint.setColor(Color.argb((int) st[3], 220, 238, 255));
                c.drawCircle(w * st[0], h * st[1], st[2], starPaint);
            }

            // Title badge: StarRear
            android.text.TextPaint titlePaint = new android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            titlePaint.setColor(Color.rgb(235, 244, 255));
            titlePaint.setFakeBoldText(true);
            titlePaint.setTextSize(Math.max(24f, h * 0.072f));
            titlePaint.setTextAlign(android.graphics.Paint.Align.CENTER);
            c.drawText("✦ 星羽背屏 ✦", cx, cy - h * 0.08f, titlePaint);

            // Friendly subtitle or gentle error guide
            String msg;
            if (locked) {
                msg = "等待解锁手机以同步角色资源…";
            } else if (warmingUp) {
                msg = "正在唤醒背屏角色…";
            } else if (loadErrorMessage != null && !loadErrorMessage.isEmpty()) {
                msg = loadErrorMessage;
            } else {
                msg = "请打开「星羽背屏」导入角色资源包";
            }

            android.text.TextPaint tp = new android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            tp.setColor(warmingUp ? Color.rgb(188, 212, 245) : Color.rgb(255, 206, 206));
            tp.setTextSize(Math.max(18f, h * 0.046f));
            int textW = Math.max(140, safeRight - safeLeft);
            android.text.StaticLayout layout = android.text.StaticLayout.Builder
                    .obtain(msg, 0, msg.length(), tp, textW)
                    .setAlignment(android.text.Layout.Alignment.ALIGN_CENTER)
                    .setLineSpacing(6f, 1.15f)
                    .build();
            c.save();
            c.translate(safeLeft, cy + h * 0.02f);
            layout.draw(c);
            c.restore();

            if (errorTexId == 0) {
                int[] ids = new int[1];
                GLES20.glGenTextures(1, ids, 0);
                errorTexId = ids[0];
            }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, errorTexId);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        } catch (Throwable ignored) {
        } finally {
            bmp.recycle();
        }
    }

    private void hotSwapCharacter(RearConfig cfg) {
        long t0 = System.nanoTime();
        releaseNativeResources();
        resetTransitionState();
        try {
            ensureFrameworkStarted();
            loadCharacterIntoGl(cfg.activeCharacter, cfg);
            useFallback = false;
            loadErrorMessage = "";
            retryCount = 0;
            releaseErrorTexture();
            firstFrameLogged = false;
            long ms = (System.nanoTime() - t0) / 1_000_000L;
            Log.i(TAG, "Hot-swapped character -> " + pack.id + " in " + ms + "ms");
        } catch (Throwable t) {
            Log.e(TAG, "Hot-swap failed for " + cfg.activeCharacter, t);
            releaseNativeResources();
            loadedCharacterId = cfg.activeCharacter;
            enterErrorState(t);
        }
    }

    private void loadCharacterIntoGl(String characterId, RearConfig cfg) throws Exception {
        pack = CharacterPack.loadById(context, characterId);
        if (!"cubism4".equalsIgnoreCase(pack.format)) {
            throw new UnsupportedOperationException("Unsupported character format: " + pack.format);
        }

        l2dModel = new RearLive2dModel(pack);
        l2dModel.loadAndSetup(Math.max(1, viewWidth), Math.max(1, viewHeight),
                cfg.scaleMultiplier, cfg.offsetXDelta, cfg.offsetYDelta);
        uploadTextures();
        l2dModel.playIdle(PRIORITY_IDLE);

        loadedCharacterId = characterId;
        appliedScaleMul = cfg.scaleMultiplier;
        appliedOffsetXDelta = cfg.offsetXDelta;
        appliedOffsetYDelta = cfg.offsetYDelta;

        Log.i(TAG, "Loaded Live2D character: " + pack.id
                + " (baseScale=" + pack.displayScale + ", mul=" + cfg.scaleMultiplier
                + ", textures=" + glTextureCount + ")");
    }

    private void scanAndReportCharacters() {
        try {
            List<CharacterPack.Summary> list = CharacterPack.listAvailable(context);
            String json = CharacterPack.serializeSummaries(list);
            context.getContentResolver().call(
                    RearConfigProvider.URI,
                    RearConfigProvider.METHOD_REPORT_CHARACTERS,
                    json,
                    null);
            Log.i(TAG, "Reported available characters: " + list.size());
        } catch (Throwable t) {
            Log.w(TAG, "Failed to report character list", t);
        }
    }

    private boolean isLegacy17Pro() {
        return viewWidth == LEGACY_WIDTH && viewHeight == LEGACY_HEIGHT;
    }

    private int effectiveCutoutLeft() {
        if (isLegacy17Pro()) return CAMERA_CUTOUT_PX;
        if (displayCutoutLeft > 0 || displayCutoutRight > 0) return Math.max(0, displayCutoutLeft);
        return Math.round(viewWidth * CAMERA_CUTOUT_FRACTION);
    }

    private int effectiveCutoutRight() {
        if (isLegacy17Pro()) return 0;
        if (displayCutoutLeft > 0 || displayCutoutRight > 0) return Math.max(0, displayCutoutRight);
        return 0;
    }

    private float effectiveCutoutNetFraction() {
        return (float) (effectiveCutoutLeft() - effectiveCutoutRight()) / (float) Math.max(1, viewWidth);
    }

    private float effectiveLeftSafeFraction() {
        return (float) effectiveCutoutLeft() / (float) Math.max(1, viewWidth);
    }

    private float effectiveRightSafeFraction() {
        return 1f - (float) effectiveCutoutRight() / (float) Math.max(1, viewWidth);
    }

    private void updateProjection(int vw, int vh, int cutoutLeft, int cutoutRight) {
        projection.loadIdentity();
        float aspect = (float) vw / (float) Math.max(1, vh);
        projection.scale(1.0f / aspect, 1.0f);
        int netCutout = cutoutLeft - cutoutRight;
        if (netCutout != 0) {
            projection.translateX((float) netCutout / (float) Math.max(1, vw));
        }
    }

    private void ensureFrameworkStarted() {
        if (!CubismFramework.isStarted()) {
            CubismFramework.Option option = new CubismFramework.Option();
            option.loggingLevel = CubismFrameworkConfig.LogLevel.WARNING;
            option.setLogFunction(new ICubismLogger() {
                @Override
                public void print(String message) {
                    Log.d(TAG, message);
                }
            });
            option.loadFileFunction = new ICubismLoadFileFunction() {
                @Override
                public byte[] load(String filePath) {
                    return loadModuleAssetBytes(filePath);
                }
            };
            CubismFramework.startUp(option);
        }
        if (!CubismFramework.isInitialized()) {
            CubismFramework.initialize();
        }
    }

    private byte[] loadModuleAssetBytes(String filePath) {
        try {
            if (moduleAssets == null) {
                Context pkgCtx = context.createPackageContext(MODULE_PKG, Context.CONTEXT_IGNORE_SECURITY);
                moduleAssets = pkgCtx.getAssets();
            }
            try (InputStream in = moduleAssets.open(filePath)) {
                return readStreamBytes(in);
            }
        } catch (Throwable primaryErr) {
            try (InputStream in = Live2dSceneRenderer.class.getClassLoader()
                    .getResourceAsStream("assets/" + filePath)) {
                if (in != null) {
                    return readStreamBytes(in);
                }
            } catch (Throwable ignored) {}
            Log.e(TAG, "Shader/asset load failed: " + filePath, primaryErr);
            return null;
        }
    }

    private static byte[] readStreamBytes(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) >= 0) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private void uploadTextures() throws IOException {
        List<File> files = pack.textureFiles;
        glTextureCount = Math.min(files.size(), glTextures.length);
        if (glTextureCount <= 0) return;

        GLES20.glGenTextures(glTextureCount, glTextures, 0);
        CubismRendererAndroid renderer = l2dModel.getAndroidRenderer();
        int maxTexDim = Math.max(viewWidth, viewHeight) > 1024 ? 1024 : 768;
        for (int i = 0; i < glTextureCount; i++) {
            File texFile = files.get(i);
            Bitmap bmp = decodeTextureDownsampled(texFile, maxTexDim);
            if (bmp == null) {
                throw new IOException("Failed to decode texture: " + texFile);
            }
            try {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, glTextures[i]);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);
                GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
                renderer.bindTexture(i, glTextures[i]);
            } finally {
                bmp.recycle();
            }
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        renderer.isPremultipliedAlpha(true);
    }

    private void releaseNativeResources() {
        if (glTextureCount > 0) {
            try {
                GLES20.glDeleteTextures(glTextureCount, glTextures, 0);
            } catch (Throwable ignored) {}
            glTextureCount = 0;
        }
        if (l2dModel != null) {
            try {
                l2dModel.releaseModel();
            } catch (Throwable ignored) {}
            l2dModel = null;
        }
    }

    /**
     * Downsamples oversized Live2D atlases (e.g. 2048x2048 -> 1024x1024) for the 904x572 rear OLED.
     * Cuts GPU VRAM & heap peak by ~75% while preserving crisp supersampled quality.
     */
    private static Bitmap decodeTextureDownsampled(File texFile, int maxDim) {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(texFile.getAbsolutePath(), opts);
        int sample = 1;
        int w = opts.outWidth;
        int h = opts.outHeight;
        while ((w / sample) > maxDim || (h / sample) > maxDim) {
            sample <<= 1;
        }
        BitmapFactory.Options dec = new BitmapFactory.Options();
        dec.inSampleSize = sample;
        dec.inPreferredConfig = Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeFile(texFile.getAbsolutePath(), dec);
    }

    private static byte[] readFileBytes(File file) throws IOException {
        return Files.readAllBytes(file.toPath());
    }

    private void resetTransitionState() {
        lastMode = null;
        currentBrightness = startBrightness = targetBrightness = 1.0f;
        currentBgScale = startBgScale = targetBgScale = 1.0f;
        currentLyricScale = startLyricScale = targetLyricScale = 1.0f;
        currentPhysicsWeight = startPhysicsWeight = targetPhysicsWeight = 0.0f;
        brightAnimElapsed = 1.0f;
        brightAnimDuration = 0.0f;
        physicsAnimElapsed = 1.0f;
        physicsAnimDuration = 0.0f;
    }

    @Override
    public boolean isAodBackgroundFading() {
        return !useFallback && lastMode == DisplayStateHub.RenderMode.AOD
                && brightAnimElapsed < brightAnimDuration;
    }

    private void updateModeTransitions(
            DisplayStateHub.RenderMode mode,
            RearConfig cfg,
            boolean resumedFromPause,
            float dt,
            double timeSeconds) {
        // Keep character brightness at 1.0 in AOD so AOD -> ACTIVE never flashes dark
        float wantBright = 1.0f;
        float wantBg = (mode == DisplayStateHub.RenderMode.AOD) ? cfg.aodBgBrightness : cfg.bgBrightness;
        float wantLyric = (mode == DisplayStateHub.RenderMode.AOD) ? cfg.aodLyricBrightness : 1.0f;
        float wantPhys = (mode == DisplayStateHub.RenderMode.ACTIVE && l2dModel.hasPhysics()) ? 1.0f : 0.0f;

        if (lastMode == null) {
            currentBrightness = startBrightness = targetBrightness = wantBright;
            currentBgScale = startBgScale = targetBgScale = wantBg;
            currentLyricScale = startLyricScale = targetLyricScale = wantLyric;
            currentPhysicsWeight = startPhysicsWeight = targetPhysicsWeight = wantPhys;
            brightAnimElapsed = 1.0f;
            brightAnimDuration = 0.0f;
            physicsAnimElapsed = 1.0f;
            physicsAnimDuration = 0.0f;
            if (wantPhys > 0.5f) {
                l2dModel.stabilizePhysicsForWake();
            }
            lastMode = mode;
            return;
        }

        boolean modeChanged = (mode != lastMode);
        boolean brightTargetChanged = Math.abs(wantBright - targetBrightness) > 0.005f
                || Math.abs(wantBg - targetBgScale) > 0.005f
                || Math.abs(wantLyric - targetLyricScale) > 0.005f;
        boolean physTargetChanged = Math.abs(wantPhys - targetPhysicsWeight) > 0.005f;

        if (resumedFromPause || modeChanged || brightTargetChanged || physTargetChanged) {
            if (resumedFromPause && mode != DisplayStateHub.RenderMode.AOD) {
                startBrightness = 0.15f;
                currentBrightness = 0.15f;
                targetBrightness = wantBright;
                startBgScale = 0.08f;
                currentBgScale = 0.08f;
                targetBgScale = wantBg;
                startLyricScale = 0.15f;
                currentLyricScale = 0.15f;
                targetLyricScale = wantLyric;
                brightAnimElapsed = 0.0f;
                brightAnimDuration = 0.28f;
            } else if (modeChanged || brightTargetChanged) {
                if (mode == DisplayStateHub.RenderMode.AOD) {
                    startBrightness = currentBrightness = targetBrightness = wantBright;
                    startBgScale = currentBgScale;
                    targetBgScale = wantBg;
                    startLyricScale = currentLyricScale = targetLyricScale = wantLyric;
                    aodBackgroundFadeStartSec = timeSeconds;
                    brightAnimElapsed = 0.0f;
                    brightAnimDuration = startBgScale == targetBgScale ? 0.0f : 0.75f;
                } else {
                    startBrightness = currentBrightness;
                    targetBrightness = wantBright;
                    startBgScale = currentBgScale;
                    targetBgScale = wantBg;
                    startLyricScale = currentLyricScale;
                    targetLyricScale = wantLyric;
                    brightAnimElapsed = 0.0f;
                    brightAnimDuration = 0.24f;
                }
            }

            if (physTargetChanged) {
                if (wantPhys > 0.5f && currentPhysicsWeight <= 0.001f) {
                    l2dModel.stabilizePhysicsForWake();
                }
                startPhysicsWeight = currentPhysicsWeight;
                targetPhysicsWeight = wantPhys;
                physicsAnimElapsed = 0.0f;
                physicsAnimDuration = (wantPhys > 0.5f) ? 0.45f : 0.50f;
            }

            if (modeChanged || resumedFromPause) {
                Log.i(TAG, String.format(
                        "Mode transition: %s -> %s (resumed=%s, bright %.2f->%.2f in %.2fs, phys %.2f->%.2f in %.2fs)",
                        lastMode, mode, resumedFromPause,
                        startBrightness, targetBrightness, brightAnimDuration,
                        startPhysicsWeight, targetPhysicsWeight, physicsAnimDuration));
            }
            lastMode = mode;
        }

        if (brightAnimDuration > 0.0f && brightAnimElapsed < brightAnimDuration) {
            float elapsed = mode == DisplayStateHub.RenderMode.AOD
                    ? (float) (timeSeconds - aodBackgroundFadeStartSec)
                    : brightAnimElapsed + dt;
            brightAnimElapsed = Math.min(brightAnimDuration, elapsed);
            float t = brightAnimElapsed / brightAnimDuration;
            float easeOut = 1.0f - (1.0f - t) * (1.0f - t) * (1.0f - t);
            currentBrightness = startBrightness + (targetBrightness - startBrightness) * easeOut;
            currentBgScale = startBgScale + (targetBgScale - startBgScale) * easeOut;
            currentLyricScale = startLyricScale + (targetLyricScale - startLyricScale) * easeOut;
        } else {
            currentBrightness = targetBrightness;
            currentBgScale = targetBgScale;
            currentLyricScale = targetLyricScale;
        }

        if (physicsAnimDuration > 0.0f && physicsAnimElapsed < physicsAnimDuration) {
            physicsAnimElapsed = Math.min(physicsAnimDuration, physicsAnimElapsed + dt);
            float t = physicsAnimElapsed / physicsAnimDuration;
            float smooth = t * t * (3.0f - 2.0f * t);
            currentPhysicsWeight = startPhysicsWeight + (targetPhysicsWeight - startPhysicsWeight) * smooth;
        } else {
            currentPhysicsWeight = targetPhysicsWeight;
        }
    }

    private static final class RearLive2dModel extends CubismUserModel {
        private final CharacterPack pack;
        private final Map<String, CubismMotion> motionCache = new HashMap<>();
        private final Map<String, CubismExpressionMotion> expressionCache = new HashMap<>();
        private CubismPhysics physics;
        private int[] physicsParamIndices = new int[0];
        private float[] physicsParamSnapshot = new float[0];
        private float[] motionNeutral;
        private float[] motionMin;
        private float[] motionMax;
        private int idxMouthOpenY = -1;
        private int idxAngleX = -1;
        private int idxAngleY = -1;
        private int idxAngleZ = -1;
        private int idxBodyAngleX = -1;
        private int idxBodyAngleY = -1;
        private int idxBodyAngleZ = -1;
        private int idxEyeBallX = -1;
        private int idxEyeBallY = -1;
        private int idxBreath = -1;
        private float eyeDragX = 0f;
        private float eyeDragY = 0f;
        private float headDragX = 0f;
        private float headDragY = 0f;
        private float bodyDragX = 0f;
        private float bodyDragY = 0f;
        private float lookTargetX;
        private float lookTargetY;
        private static final double LOOK_RETURN_SECONDS = 0.46;
        private boolean trackingLook;
        private double lookTrackStart = -1.0;
        private double lookReturnStart = -1.0;
        private double lookFrameTime;
        private float eyeReturnX, eyeReturnY;
        private float headReturnX, headReturnY;
        private float bodyReturnX, bodyReturnY;
        private boolean playingInteraction = false;
        private boolean playingTapAction;
        private float[] earlyTapParameters;
        private float interactionBlend = 0.0f;
        private float dragFocus = 0.0f;
        private float idleClock = 0.0f;
        private float idleGazeTimer = 2.4f;
        private float idleGazeTargetX = 0.0f;
        private float idleGazeTargetY = 0.0f;
        private float idleGazeX = 0.0f;
        private float idleGazeY = 0.0f;
        private int idleGazeStep = 0;

        RearLive2dModel(CharacterPack pack) {
            this.pack = pack;
        }

        void loadAndSetup(int renderW, int renderH, float scaleMul, float offsetXDelta, float offsetYDelta) throws IOException {
            byte[] mocBytes = readFileBytes(pack.mocFile);
            loadModel(mocBytes, false);
            if (getModel() == null) {
                throw new IllegalStateException("CubismModel creation failed for " + pack.mocFile);
            }

            applyFraming(scaleMul, offsetXDelta, offsetYDelta);

            if (!pack.expressions.isEmpty()) {
                updateScheduler.addUpdatableList(new CubismExpressionUpdater(expressionManager));
            }
            CubismIdManager ids = CubismFramework.getIdManager();
            updateScheduler.sortUpdatableList();

            CubismModel cmInit = getModel();
            cmInit.saveParameters();
            idxMouthOpenY = cmInit.getParameterIndex(ids.getId(CubismDefaultParameterId.ParameterId.MOUTH_OPEN_Y.getId()));
            idxAngleX = cmInit.getParameterIndex(ids.getId(CubismDefaultParameterId.ParameterId.ANGLE_X.getId()));
            idxAngleY = cmInit.getParameterIndex(ids.getId(CubismDefaultParameterId.ParameterId.ANGLE_Y.getId()));
            idxAngleZ = cmInit.getParameterIndex(ids.getId(CubismDefaultParameterId.ParameterId.ANGLE_Z.getId()));
            idxBodyAngleX = cmInit.getParameterIndex(ids.getId(CubismDefaultParameterId.ParameterId.BODY_ANGLE_X.getId()));
            idxBodyAngleY = cmInit.getParameterIndex(ids.getId(CubismDefaultParameterId.ParameterId.BODY_ANGLE_Y.getId()));
            idxBodyAngleZ = cmInit.getParameterIndex(ids.getId(CubismDefaultParameterId.ParameterId.BODY_ANGLE_Z.getId()));
            idxEyeBallX = cmInit.getParameterIndex(ids.getId(CubismDefaultParameterId.ParameterId.EYE_BALL_X.getId()));
            idxEyeBallY = cmInit.getParameterIndex(ids.getId(CubismDefaultParameterId.ParameterId.EYE_BALL_Y.getId()));
            idxBreath = cmInit.getParameterIndex(ids.getId(CubismDefaultParameterId.ParameterId.BREATH.getId()));

            if (pack.physicsFile != null && pack.physicsFile.isFile()) {
                try {
                    byte[] physBytes = readFileBytes(pack.physicsFile);
                    physics = CubismPhysics.create(physBytes);
                    Set<String> outIds = extractPhysicsOutputParamIds(physBytes);
                    List<Integer> idxList = new ArrayList<>();
                    CubismModel cm = getModel();
                    for (String pid : outIds) {
                        int pIdx = cm.getParameterIndex(ids.getId(pid));
                        if (pIdx >= 0) {
                            idxList.add(pIdx);
                        }
                    }
                    physicsParamIndices = new int[idxList.size()];
                    for (int i = 0; i < idxList.size(); i++) {
                        physicsParamIndices[i] = idxList.get(i);
                    }
                    physicsParamSnapshot = new float[physicsParamIndices.length];
                    physics.stabilization(cm);
                } catch (Throwable t) {
                    Log.w(TAG, "Failed to initialize live CubismPhysics for " + pack.id, t);
                    physics = null;
                    physicsParamIndices = new int[0];
                    physicsParamSnapshot = new float[0];
                }
            }

            CubismRenderer renderer = CubismRendererAndroid.create(renderW, renderH);
            setupRenderer(renderer);
            getAndroidRenderer().setDrawableClippingMaskBufferSize(256.0f, 256.0f);
            getAndroidRenderer().setAnisotropy(0.0f);
            cmInit.enableRearMesh(mocBytes);
        }

        private static Set<String> extractPhysicsOutputParamIds(byte[] physBytes) throws Exception {
            Set<String> out = new LinkedHashSet<>();
            JSONObject root = new JSONObject(new String(physBytes, StandardCharsets.UTF_8));
            JSONArray settings = root.optJSONArray("PhysicsSettings");
            if (settings == null) return out;
            for (int i = 0; i < settings.length(); i++) {
                JSONObject item = settings.optJSONObject(i);
                if (item == null) continue;
                JSONArray outputs = item.optJSONArray("Output");
                if (outputs == null) outputs = item.optJSONArray("Outputs");
                if (outputs == null) continue;
                for (int j = 0; j < outputs.length(); j++) {
                    JSONObject o = outputs.optJSONObject(j);
                    if (o == null) continue;
                    JSONObject dest = o.optJSONObject("Destination");
                    if (dest == null) continue;
                    String id = dest.optString("Id", "");
                    if (!id.isEmpty()) {
                        out.add(id);
                    }
                }
            }
            return out;
        }

        void applyFraming(float scaleMul, float offsetXDelta, float offsetYDelta) {
            CubismModelMatrix mm = getModelMatrix();
            mm.setHeight(2.0f * pack.displayScale * scaleMul);
            mm.translate(pack.offsetX + offsetXDelta, pack.offsetY + offsetYDelta);
        }

        CubismRendererAndroid getAndroidRenderer() {
            return getRenderer();
        }

        boolean isPlayingInteraction() {
            return playingInteraction;
        }

        void setLookTarget(float x, float y, boolean tracking, double timeSeconds) {
            if (tracking) {
                if (!trackingLook) {
                    lookTrackStart = timeSeconds;
                }
                lookReturnStart = -1.0;
            } else if (trackingLook) {
                lookReturnStart = timeSeconds;
                eyeReturnX = eyeDragX;
                eyeReturnY = eyeDragY;
                headReturnX = headDragX;
                headReturnY = headDragY;
                bodyReturnX = bodyDragX;
                bodyReturnY = bodyDragY;
            }
            trackingLook = tracking;
            lookFrameTime = timeSeconds;
            lookTargetX = x;
            lookTargetY = y;
        }

        boolean isLookSettling() {
            return lookReturnStart >= 0.0;
        }

        private void updateLookPosition(float dt) {
            if (trackingLook) {
                // Soft capture ramp over first 0.20s prevents snap jump when crossing drag threshold
                float captureT = lookTrackStart >= 0.0
                        ? Math.max(0f, Math.min(1f, (float) ((lookFrameTime - lookTrackStart) / 0.20)))
                        : 1f;
                float ramp = captureT * captureT * (3f - 2f * captureT);
                float eyeTau = 0.090f + (0.035f - 0.090f) * ramp;
                float headTau = 0.180f + (0.110f - 0.180f) * ramp;
                float bodyTau = 0.240f + (0.190f - 0.240f) * ramp;

                float eyeFollow = (float) -Math.expm1(-dt / eyeTau);
                float headFollow = (float) -Math.expm1(-dt / headTau);
                float bodyFollow = (float) -Math.expm1(-dt / bodyTau);

                eyeDragX += (lookTargetX - eyeDragX) * eyeFollow;
                eyeDragY += (lookTargetY - eyeDragY) * eyeFollow;
                headDragX += (lookTargetX - headDragX) * headFollow;
                headDragY += (lookTargetY - headDragY) * headFollow;
                bodyDragX += (lookTargetX - bodyDragX) * bodyFollow;
                bodyDragY += (lookTargetY - bodyDragY) * bodyFollow;
            } else if (lookReturnStart >= 0.0) {
                double elapsed = Math.max(0.0, lookFrameTime - lookReturnStart);
                float progress = (float) (elapsed / LOOK_RETURN_SECONDS);
                if (progress >= 1f) {
                    eyeDragX = eyeDragY = 0f;
                    headDragX = headDragY = 0f;
                    bodyDragX = bodyDragY = 0f;
                    lookReturnStart = -1.0;
                } else {
                    // Critically damped smoothstep return: eyes settle first, head & body follow smoothly
                    float eyeP = Math.min(1f, (float) (elapsed / 0.32));
                    float eyeRem = 1f - eyeP * eyeP * (3f - 2f * eyeP);
                    float hbRem = 1f - progress * progress * (3f - 2f * progress);
                    eyeDragX = eyeReturnX * eyeRem;
                    eyeDragY = eyeReturnY * eyeRem;
                    headDragX = headReturnX * hbRem;
                    headDragY = headReturnY * hbRem;
                    bodyDragX = bodyReturnX * hbRem;
                    bodyDragY = bodyReturnY * hbRem;
                }
            }
        }

        boolean hasPhysics() {
            return physics != null && physicsParamIndices.length > 0;
        }

        void stabilizePhysicsForWake() {
            CubismModel m = getModel();
            if (physics != null && m != null) {
                physics.stabilization(m);
            }
        }

        private static void addSoftClamped(CubismModel m, int idx, float delta, float limit) {
            if (idx < 0 || Math.abs(delta) < 0.0001f) return;
            float cur = m.getParameterValue(idx);
            if ((cur > 0f && delta > 0f) || (cur < 0f && delta < 0f)) {
                float ratio = Math.min(1f, Math.abs(cur) / limit);
                float headroom = Math.max(0f, 1f - ratio * ratio);
                delta *= headroom;
            }
            m.addParameterValue(idx, delta);
        }

        void update(float deltaTimeSeconds, float livePhysicsWeight,
                    float swayBlend, float swayPhase, float nodPhase, float ambientScale, boolean isAodSway,
                    float beatPulse, float lipSyncLevel, float phaseOffset, float motionGain) {
            CubismModel m = getModel();
            if (m == null) return;

            m.loadParameters();
            if (motionManager.isFinished()) {
                if (playingInteraction) {
                    playingInteraction = false;
                    playingTapAction = false;
                    resetToNeutralExpression();
                }
                playIdle(PRIORITY_IDLE);
            }
            motionManager.updateMotion(m, deltaTimeSeconds);
            m.saveParameters();

            updateScheduler.onLateUpdate(m, deltaTimeSeconds);
            updateLookPosition(deltaTimeSeconds);

            // Smooth asymmetric interaction envelope: 0.42s in, 0.85s out for seamless return to sway
            if (playingInteraction) {
                interactionBlend = Math.min(1.0f, interactionBlend + deltaTimeSeconds / 0.42f);
            } else {
                interactionBlend = Math.max(0.0f, interactionBlend - deltaTimeSeconds / 0.85f);
            }
            float actEnv = interactionBlend * interactionBlend * (3.0f - 2.0f * interactionBlend);

            // Apply 3-tier Eye-Lead / Head-Mid / Body-Slow gaze with action protection
            float lookHeadW = 1.0f - 0.65f * actEnv; // 35% head/body drag during interaction
            float lookEyeW = 1.0f - 0.30f * actEnv;  // 70% eye drag during interaction
            if (Math.abs(headDragX) > 0.0005f || Math.abs(headDragY) > 0.0005f
                    || Math.abs(eyeDragX) > 0.0005f || Math.abs(eyeDragY) > 0.0005f
                    || Math.abs(bodyDragX) > 0.0005f) {
                addSoftClamped(m, idxAngleX, headDragX * 25.0f * lookHeadW, 29.0f);
                addSoftClamped(m, idxAngleY, headDragY * 25.0f * lookHeadW, 29.0f);
                addSoftClamped(m, idxAngleZ, headDragX * headDragY * -20.0f * lookHeadW, 29.0f);
                addSoftClamped(m, idxBodyAngleX, bodyDragX * 8.0f * lookHeadW, 10.0f);
                if (idxEyeBallX >= 0) m.addParameterValue(idxEyeBallX, eyeDragX * lookEyeW);
                if (idxEyeBallY >= 0) m.addParameterValue(idxEyeBallY, eyeDragY * lookEyeW);
            }

            // Real-time Lip Sync for voice playback (cached index, zero per-frame ID lookup)
            if (lipSyncLevel > 0.005f && idxMouthOpenY >= 0) {
                float curMouth = m.getParameterValue(idxMouthOpenY);
                m.setParameterValue(idxMouthOpenY, Math.max(curMouth, lipSyncLevel));
            }

            // Dynamic drag focus envelope: soft release so sway rejoins smoothly without snapping
            float dragMag = Math.min(1.0f, (float) Math.hypot(headDragX, headDragY));
            float targetDragFocus = trackingLook ? 1.0f : Math.min(1.0f, dragMag * 1.3f);
            float focusRate = targetDragFocus > dragFocus ? 5.0f : 2.2f;
            dragFocus += (targetDragFocus - dragFocus) * Math.min(1.0f, deltaTimeSeconds * focusRate);

            // Keep the beat visible during tap actions while still giving the motion priority.
            float bodySwayW = swayBlend * (1.0f - 0.24f * actEnv) * (1.0f - 0.38f * dragFocus);
            float headSwayW = swayBlend * (1.0f - 0.43f * actEnv) * (1.0f - 0.58f * dragFocus);
            float vorSwayW = swayBlend * (1.0f - 0.80f * actEnv) * (1.0f - 0.85f * dragFocus);

            if (bodySwayW > 0.008f || headSwayW > 0.008f) {
                // Soft-peak tanh wave + head-after-body lag + phase-offset 3D yaw (elliptical depth)
                float bodyWave = (float) Math.tanh(Math.sin(swayPhase) * 1.15) / 0.8178f;
                float headWave = (float) Math.tanh(Math.sin(swayPhase - 0.42) * 1.15) / 0.8178f;
                float yawWave = (float) Math.tanh(Math.sin(swayPhase - 0.85) * 1.15) / 0.8178f;
                float slowEnv = 0.90f + 0.10f * (float) Math.sin(swayPhase * 0.17);

                float headZ = headWave * 5.0f * slowEnv * headSwayW;
                float bodyZ = bodyWave * 2.2f * slowEnv * bodySwayW;
                float headX = yawWave * 3.6f * slowEnv * headSwayW;
                float bodyX = bodyWave * 1.4f * slowEnv * bodySwayW;

                float headY = -beatPulse * 1.8f;
                float bodyY = -beatPulse * 0.7f;
                if (!isAodSway) {
                    // The head marks the beat sharply. The torso follows with a softer, delayed pulse.
                    float c = 0.5f + 0.5f * (float) Math.cos(nodPhase);
                    float headDip = (float) Math.pow(c, 1.65) - 0.36f;
                    headY = -headDip * 4.8f - beatPulse * 2.2f;
                    bodyY = -0.78f * (float) Math.cos(nodPhase - 0.55f) - beatPulse * 0.35f;
                }
                headY *= headSwayW;
                bodyY *= bodySwayW;

                addSoftClamped(m, idxAngleZ, headZ, 28.0f);
                addSoftClamped(m, idxBodyAngleZ, bodyZ, 10.0f);
                addSoftClamped(m, idxAngleX, headX, 28.0f);
                addSoftClamped(m, idxBodyAngleX, bodyX, 10.0f);
                addSoftClamped(m, idxAngleY, headY, 28.0f);
                addSoftClamped(m, idxBodyAngleY, bodyY, 10.0f);

                // Subtle VOR eye counter-compensation keeps gaze alive instead of drifting mechanically
                if (idxEyeBallX >= 0 && vorSwayW > 0.01f) {
                    m.addParameterValue(idxEyeBallX, -headWave * 0.14f * vorSwayW);
                }
                // Subtle chest/shoulder breath coupling on beat trough
                if (idxBreath >= 0 && bodySwayW > 0.01f) {
                    float breathPulse = (0.5f - 0.5f * (float) Math.cos(swayPhase * 2.0)) * 0.28f * bodySwayW;
                    m.addParameterValue(idxBreath, breathPulse);
                }
            }

            // Ambient living idle while not frozen and not driven by music sway:
            // organic breathing, gentle posture/head drift, and occasional subtle gaze glances.
            if (ambientScale > 0.01f) {
                float stepDt = Math.min(0.15f, Math.max(0f, deltaTimeSeconds));
                idleClock += stepDt;
                idleGazeTimer -= stepDt;
                if (idleGazeTimer <= 0f) {
                    idleGazeStep++;
                    if ((idleGazeStep & 1) == 1) {
                        // Deterministic pseudo-random glance target (zero allocation)
                        float h1 = (float) Math.sin(idleGazeStep * 12.9898 + phaseOffset * 4.13) * 43758.5453f;
                        float r1 = h1 - (float) Math.floor(h1);
                        float h2 = (float) Math.sin(idleGazeStep * 78.233 + phaseOffset * 7.71) * 24634.6345f;
                        float r2 = h2 - (float) Math.floor(h2);
                        float dir = (r1 < 0.5f) ? -1f : 1f;
                        idleGazeTargetX = dir * (0.24f + 0.26f * Math.abs(r1 * 2f - 1f));
                        idleGazeTargetY = -0.10f + 0.34f * r2;
                        idleGazeTimer = 1.6f + 1.1f * r2;
                    } else {
                        idleGazeTargetX = 0f;
                        idleGazeTargetY = 0f;
                        float h3 = (float) Math.sin(idleGazeStep * 37.719 + phaseOffset * 2.31) * 19341.231f;
                        float r3 = h3 - (float) Math.floor(h3);
                        idleGazeTimer = 2.6f + 1.8f * r3;
                    }
                }
                float gazeAlpha = (float) -Math.expm1(-stepDt / 0.16);
                idleGazeX += (idleGazeTargetX - idleGazeX) * gazeAlpha;
                idleGazeY += (idleGazeTargetY - idleGazeY) * gazeAlpha;

                float ambientBase = ambientScale * Math.max(0f, 1.0f - Math.min(1.0f, swayBlend * 1.15f));
                float ambientBodyW = ambientBase * (1.0f - 0.55f * actEnv) * (1.0f - 0.50f * dragFocus);
                float ambientHeadW = ambientBase * (1.0f - 0.72f * actEnv) * (1.0f - 0.75f * dragFocus);
                float ambientEyeW = ambientBase * (1.0f - 0.85f * actEnv) * (1.0f - 0.90f * dragFocus);

                if (ambientBodyW > 0.01f || ambientHeadW > 0.01f) {
                    float t = idleClock + phaseOffset;
                    float breath = 0.5f - 0.5f * (float) Math.cos(t * 1.65);

                    float bodyZ = (0.65f * (float) Math.sin(t * 0.88)
                            + 0.35f * (float) Math.sin(t * 0.53 + 1.1)) * 1.65f * ambientBodyW;
                    float bodyX = (0.60f * (float) Math.sin(t * 0.67 + 0.5)
                            + 0.40f * (float) Math.sin(t * 0.41 + 2.3)) * 1.35f * ambientBodyW;
                    float bodyY = (breath - 0.5f) * 1.30f * ambientBodyW;

                    float headZ = (0.65f * (float) Math.sin(t * 0.88 - 0.35)
                            + 0.35f * (float) Math.sin(t * 0.53 + 0.75)) * 3.60f * ambientHeadW;
                    float headX = ((0.60f * (float) Math.sin(t * 0.67 + 0.15)
                            + 0.40f * (float) Math.sin(t * 0.41 + 1.95)) * 4.20f
                            + idleGazeX * 4.6f) * ambientHeadW;
                    float headY = ((0.55f * (float) Math.sin(t * 0.79 + 0.9)
                            + 0.45f * (float) Math.cos(t * 1.65 - 0.4)) * 2.00f
                            + idleGazeY * 3.2f) * ambientHeadW;

                    addSoftClamped(m, idxBodyAngleZ, bodyZ, 10.0f);
                    addSoftClamped(m, idxBodyAngleX, bodyX, 10.0f);
                    addSoftClamped(m, idxBodyAngleY, bodyY, 10.0f);
                    addSoftClamped(m, idxAngleZ, headZ, 28.0f);
                    addSoftClamped(m, idxAngleX, headX, 28.0f);
                    addSoftClamped(m, idxAngleY, headY, 28.0f);

                    if (idxBreath >= 0 && ambientBodyW > 0.01f) {
                        m.addParameterValue(idxBreath, breath * 0.36f * ambientBodyW);
                    }
                    if (ambientEyeW > 0.01f) {
                        if (idxEyeBallX >= 0) m.addParameterValue(idxEyeBallX, idleGazeX * 0.68f * ambientEyeW);
                        if (idxEyeBallY >= 0) m.addParameterValue(idxEyeBallY, idleGazeY * 0.58f * ambientEyeW);
                    }
                }
            }

            if (physics != null && livePhysicsWeight > 0.001f) {
                boolean blendPhysics = livePhysicsWeight < 0.999f;
                if (blendPhysics) {
                    for (int i = 0; i < physicsParamIndices.length; i++) {
                        physicsParamSnapshot[i] = m.getParameterValue(physicsParamIndices[i]);
                    }
                }
                physics.evaluate(m, deltaTimeSeconds);
                if (blendPhysics) {
                    for (int i = 0; i < physicsParamIndices.length; i++) {
                        int idx = physicsParamIndices[i];
                        float liveVal = m.getParameterValue(idx);
                        m.setParameterValue(idx,
                                physicsParamSnapshot[i] + (liveVal - physicsParamSnapshot[i]) * livePhysicsWeight);
                    }
                }
            }

            if (motionGain != 0f) {
                if (motionNeutral == null) captureMotionRanges(m);
                // Apply only to the rendered pose. The motion state saved above stays unscaled.
                for (int i = 0; i < motionNeutral.length; i++) {
                    if (motionMin[i] >= motionMax[i] || (i == idxMouthOpenY && lipSyncLevel > 0.005f)) {
                        continue;
                    }
                    float original = m.getParameterValue(i);
                    float scaled = scaleMotion(original, motionNeutral[i], motionMin[i], motionMax[i], motionGain);
                    if (scaled != original) m.setParameterValue(i, scaled);
                }
            }
            m.update();
        }

        private void captureMotionRanges(CubismModel model) {
            int count = model.getParameterCount();
            motionNeutral = new float[count];
            motionMin = new float[count];
            motionMax = new float[count];
            for (int i = 0; i < count; i++) {
                if (model.isRepeat(i)) continue;
                motionNeutral[i] = model.getParameterDefaultValue(i);
                motionMin[i] = model.getParameterMinimumValue(i);
                motionMax[i] = model.getParameterMaximumValue(i);
            }
        }

        private static float scaleMotion(float value, float neutral, float min, float max, float gain) {
            float delta = value - neutral;
            float range = delta < 0f ? neutral - min : max - neutral;
            if (range <= 0f || Math.abs(delta) >= range) return value;
            float progress = delta / range;
            float squared = progress * progress;
            return value + delta * gain * (1f - squared * squared);
        }

        void draw(CubismMatrix44 vpMatrix) {
            CubismMatrix44.multiply(
                    getModelMatrix().getArray(),
                    vpMatrix.getArray(),
                    vpMatrix.getArray());
            CubismRendererAndroid r = getAndroidRenderer();
            r.setMvpMatrix(vpMatrix);
            r.drawModel();
        }

        void playIdle(int priority) {
            String group = pack.idleGroup;
            if (group == null || group.isEmpty()) return;
            startMotionGroup(group, 0, priority, true);
        }

        void triggerAction(String actionName) {
            if (actionName == null || actionName.isEmpty()) return;
            if (startMotionGroup(actionName, 0, PRIORITY_FORCE, false)) {
                playingInteraction = true;
                playingTapAction = false;
                applyInteractionExpression(actionName);
            }
        }

        void startEarlyTapAction(String actionName) {
            CubismModel model = getModel();
            if (earlyTapParameters == null) earlyTapParameters = new float[model.getParameterCount()];
            model.loadParameters();
            for (int i = 0; i < earlyTapParameters.length; i++) {
                earlyTapParameters[i] = model.getParameterValue(i);
            }
            if (startMotionGroup(actionName, 0, PRIORITY_FORCE, false)) {
                playingInteraction = true;
                playingTapAction = true;
                Log.d(TAG, "Early tap action: " + actionName);
            }
        }

        void confirmEarlyTapAction(String actionName) {
            if (playingTapAction) applyInteractionExpression(actionName);
        }

        void cancelTapAction() {
            if (!playingTapAction) return;
            playingTapAction = false;
            playingInteraction = false;
            interactionBlend = 0f;
            motionManager.stopAllMotions();
            CubismModel model = getModel();
            motionManager.updateMotion(model, 0f);
            for (int i = 0; i < earlyTapParameters.length; i++) {
                model.setParameterValue(i, earlyTapParameters[i]);
            }
            model.saveParameters();
            expressionManager.stopAllMotions();
            resetToNeutralExpression();
            Log.d(TAG, "Tap action cancelled");
        }

        private void applyInteractionExpression(String actionName) {
            String exprName = pack.interactionExpressions.get(actionName);
            if ((exprName == null || exprName.isEmpty()) && pack.expressions.containsKey("exp_" + actionName)) {
                exprName = "exp_" + actionName;
            }
            if (exprName != null && !exprName.isEmpty()) {
                startExpressionByName(exprName);
            } else {
                resetToNeutralExpression();
            }
            Log.i(TAG, "Play action: " + actionName + " (expr=" + exprName + ")");
        }

        private void resetToNeutralExpression() {
            if (pack.expressions.containsKey("exp_idle01")) {
                startExpressionByName("exp_idle01");
            } else {
                expressionManager.stopAllMotions();
            }
        }

        private boolean startMotionGroup(String group, int index, int priority, boolean loop) {
            List<File> files = pack.motions.get(group);
            if (files == null || files.isEmpty()) return false;
            int idx = index % files.size();
            String cacheKey = group + "_" + idx;

            if (priority == PRIORITY_FORCE) {
                motionManager.setReservationPriority(priority);
            } else if (!motionManager.reserveMotion(priority)) {
                return false;
            }

            CubismMotion motion = motionCache.get(cacheKey);
            if (motion == null) {
                try {
                    byte[] bytes = readFileBytes(files.get(idx));
                    motion = loadMotion(bytes, false);
                    if (motion != null) {
                        motion.setFadeInTime(0.35f);
                        motion.setFadeOutTime(0.35f);
                        motion.setLoop(loop);
                        motionCache.put(cacheKey, motion);
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "Failed to load motion " + cacheKey, t);
                }
            }
            if (motion != null) {
                motion.setLoop(loop);
                motionManager.startMotionPriority(motion, priority);
                return true;
            }
            return false;
        }

        private void startExpressionByName(String name) {
            File file = pack.expressions.get(name);
            if (file == null) return;
            CubismExpressionMotion expr = expressionCache.get(name);
            if (expr == null) {
                try {
                    byte[] bytes = readFileBytes(file);
                    expr = loadExpression(bytes);
                    if (expr != null) {
                        expressionCache.put(name, expr);
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "Failed to load expression " + name, t);
                }
            }
            if (expr != null) {
                expressionManager.startMotionPriority(expr, PRIORITY_NORMAL);
            }
        }

        void releaseModel() {
            if (getModel() != null) getModel().releaseRearMesh();
            physics = null;
            physicsParamIndices = new int[0];
            physicsParamSnapshot = new float[0];
            motionCache.clear();
            expressionCache.clear();
            delete();
        }
    }
}
