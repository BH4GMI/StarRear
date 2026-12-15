package io.github.starrear;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.hardware.display.DisplayManager;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Self-paced EGL TextureView for MIUI rear screen:
 * - Zero Chromium/WebView overhead.
 * - Sleeps cleanly when PAUSED (0% CPU).
 * - Four-tier dynamic FPS pacing (ACTIVE / IDLE / AOD / PAUSED).
 */
public final class RearGlTextureView extends TextureView
        implements TextureView.SurfaceTextureListener, DisplayStateHub.Listener {
    private static final String TAG = "星羽背屏";
    private static final int MAX_SURFACE_RECOVERY_ATTEMPTS = 6;
    private static final long MIRROR_FRAME_BUDGET_NS = 1_000_000_000L / 30L;
    private static final ExecutorService STATUS_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean STATUS_IN_FLIGHT = new AtomicBoolean();

    private static volatile RearGlTextureView activeHostView;
    private static final Object RENDER_LOCK = new Object();
    private static final ArrayDeque<RearGlTextureView> AVAILABLE_HOSTS = new ArrayDeque<>();
    private static RenderThread lastRenderThread;
    private static final Object MIRROR_LOCK = new Object();
    private static volatile Surface pendingMirrorSurface;
    private static volatile int pendingMirrorW = 0;
    private static volatile int pendingMirrorH = 0;
    private static volatile int pendingMirrorGen = 0;

    static void attachMirrorSurface(Surface surface, int w, int h) {
        synchronized (MIRROR_LOCK) {
            pendingMirrorSurface = surface;
            pendingMirrorW = Math.max(1, w);
            pendingMirrorH = Math.max(1, h);
            pendingMirrorGen++;
        }
        RearGlTextureView host = activeHostView;
        if (host != null) {
            host.wakeRenderThread();
        }
    }

    static void dispatchMirrorTouch(float normX, float normY, int actionMasked, long eventTime) {
        RearGlTextureView host = activeHostView;
        if (host == null) return;
        host.sendTouch(normX, normY, actionMasked, eventTime);
    }

    private final SceneRenderer renderer;
    private RenderThread renderThread;
    private final Map<SurfaceTexture, RenderThread> surfaceThreads = new HashMap<>();
    private SurfaceTexture availableSurface;
    private int surfaceWidth;
    private int surfaceHeight;
    private int surfaceRecoveryAttempts;
    private volatile boolean viewVisible = true;
    private volatile boolean attached = false;
    private volatile boolean released = false;
    private volatile Display attachedDisplay = null;
    private boolean wakeGesture;
    private long wakeTapDeadline = -1L;
    private DisplayManager displayManager = null;
    private DisplayManager.DisplayListener displayListener = null;

    public RearGlTextureView(Context context, SceneRenderer renderer) {
        super(context);
        this.renderer = renderer;
        setOpaque(true);
        setSurfaceTextureListener(this);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        registerPhysicalDisplayListener();
        DisplayStateHub.addListener(this);
        wakeRenderThread();
    }

    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        if (insets != null) {
            DisplayCutout cutout = insets.getDisplayCutout();
            if (cutout != null) {
                renderer.setDisplayCutout(cutout.getSafeInsetLeft(), cutout.getSafeInsetTop(),
                        cutout.getSafeInsetRight(), cutout.getSafeInsetBottom());
            } else {
                syncDisplayCutout(getDisplay());
            }
        } else {
            syncDisplayCutout(getDisplay());
        }
        return super.onApplyWindowInsets(insets);
    }

    private void syncDisplayCutout(Display d) {
        try {
            DisplayCutout cutout = null;
            WindowInsets wi = getRootWindowInsets();
            if (wi != null) cutout = wi.getDisplayCutout();
            if (cutout == null && d != null) {
                try {
                    cutout = d.getCutout();
                } catch (Throwable ignored) {}
            }
            if (cutout != null) {
                renderer.setDisplayCutout(cutout.getSafeInsetLeft(), cutout.getSafeInsetTop(),
                        cutout.getSafeInsetRight(), cutout.getSafeInsetBottom());
            }
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        sendTouch(0f, 0f, MotionEvent.ACTION_CANCEL, android.os.SystemClock.uptimeMillis());
        unregisterPhysicalDisplayListener();
        DisplayStateHub.removeListener(this);
        wakeRenderThread();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        viewVisible = (visibility == VISIBLE);
        wakeRenderThread();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event != null) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                Display display = attachedDisplay;
                int state = display == null ? Display.STATE_UNKNOWN : display.getState();
                wakeGesture = state == Display.STATE_OFF || state == Display.STATE_DOZE
                        || state == Display.STATE_DOZE_SUSPEND;
                if (wakeGesture) {
                    wakeTapDeadline = event.getEventTime() + ViewConfiguration.getDoubleTapTimeout();
                } else {
                    wakeGesture = event.getEventTime() <= wakeTapDeadline;
                    wakeTapDeadline = -1L;
                }
                if (wakeGesture) {
                    sendTouch(0f, 0f, MotionEvent.ACTION_CANCEL, event.getEventTime());
                    DisplayStateHub.notifyInteraction();
                }
            }
            if (wakeGesture) {
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    if (action == MotionEvent.ACTION_CANCEL) {
                        wakeTapDeadline = -1L;
                    } else if (wakeTapDeadline >= 0L) {
                        wakeTapDeadline = event.getEventTime() + ViewConfiguration.getDoubleTapTimeout();
                    }
                    wakeGesture = false;
                }
                return true;
            }
            if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) {
                action = MotionEvent.ACTION_CANCEL;
            }
            sendTouch(event.getX() / Math.max(1, getWidth()), event.getY() / Math.max(1, getHeight()), action, event.getEventTime());
        }
        return true;
    }

    private void sendTouch(float x, float y, int action, long eventTime) {
        if (action != MotionEvent.ACTION_CANCEL) DisplayStateHub.notifyInteraction();
        renderer.onTouch(x, y, action, getWidth(), getHeight(), eventTime);
        wakeRenderThread();
    }

    @Override
    public void onRenderModeChanged(DisplayStateHub.RenderMode mode) {
        wakeRenderThread();
    }

    boolean isReleased() {
        return released;
    }

    public void release() {
        synchronized (RENDER_LOCK) {
            released = true;
            AVAILABLE_HOSTS.remove(this);
            availableSurface = null;
            updateActiveHost();
        }
        unregisterPhysicalDisplayListener();
        DisplayStateHub.removeListener(this);
    }

    private void registerPhysicalDisplayListener() {
        try {
            unregisterPhysicalDisplayListener();
            final Display d = getDisplay();
            attachedDisplay = d;
            if (d == null) return;
            syncDisplayCutout(d);
            try {
                Display.Mode mode = d.getMode();
                int modeW = mode != null ? mode.getPhysicalWidth() : -1;
                int modeH = mode != null ? mode.getPhysicalHeight() : -1;
                DisplayCutout cutout = null;
                WindowInsets wi = getRootWindowInsets();
                if (wi != null) cutout = wi.getDisplayCutout();
                if (cutout == null) {
                    try { cutout = d.getCutout(); } catch (Throwable ignored) {}
                }
                String cutoutStr = cutout == null ? "none"
                        : cutout.getSafeInsetLeft() + "/" + cutout.getSafeInsetTop()
                        + "/" + cutout.getSafeInsetRight() + "/" + cutout.getSafeInsetBottom();
                Log.i(TAG, "Attached rear display: id=" + d.getDisplayId()
                        + " mode=" + modeW + "x" + modeH
                        + " cutout(L/T/R/B)=" + cutoutStr);
                HostDiagnostics.event("display", "id=" + d.getDisplayId()
                        + " mode=" + modeW + "x" + modeH + " cutout=" + cutoutStr);
                HostDiagnostics.report(getContext());
            } catch (Throwable ignored) {}
            final int targetId = d.getDisplayId();
            DisplayStateHub.syncPhysicalDisplayState(d.getState());
            DisplayManager dm = (DisplayManager) getContext().getSystemService(Context.DISPLAY_SERVICE);
            if (dm == null) return;
            displayManager = dm;
            displayListener = new DisplayManager.DisplayListener() {
                @Override
                public void onDisplayAdded(int displayId) {}

                @Override
                public void onDisplayRemoved(int displayId) {}

                @Override
                public void onDisplayChanged(int displayId) {
                    if (displayId != targetId) return;
                    Display cur = displayManager != null ? displayManager.getDisplay(targetId) : null;
                    if (cur != null) {
                        attachedDisplay = cur;
                        syncDisplayCutout(cur);
                        int state = cur.getState();
                        if (state == Display.STATE_OFF || state == Display.STATE_DOZE
                                || state == Display.STATE_DOZE_SUSPEND) {
                            renderer.onTouch(0f, 0f, MotionEvent.ACTION_CANCEL, getWidth(), getHeight(),
                                    android.os.SystemClock.uptimeMillis());
                        }
                        DisplayStateHub.syncPhysicalDisplayState(state);
                        wakeRenderThread();
                    }
                }
            };
            dm.registerDisplayListener(displayListener, new Handler(Looper.getMainLooper()));
        } catch (Throwable t) {
            Log.w(TAG, "Failed to register DisplayListener", t);
        }
    }

    private void unregisterPhysicalDisplayListener() {
        if (displayManager != null && displayListener != null) {
            try {
                displayManager.unregisterDisplayListener(displayListener);
            } catch (Throwable ignored) {}
        }
        displayListener = null;
        displayManager = null;
        attachedDisplay = null;
    }

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
        synchronized (RENDER_LOCK) {
            if (released) return;
            if (activeHostView == this) {
                stopThread();
                activeHostView = null;
            }
            availableSurface = surface;
            surfaceWidth = width;
            surfaceHeight = height;
            AVAILABLE_HOSTS.remove(this);
            AVAILABLE_HOSTS.addLast(this);
            updateActiveHost();
        }
        Log.i(TAG, "Surface available: " + width + "x" + height);
        HostDiagnostics.event("render", "surfaceAvailable " + width + "x" + height);
        HostDiagnostics.report(getContext());
    }

    // Cubism's shader cache and the mirror producer must have one EGL owner.
    // The previous view can keep its last frame during the host's transition.
    private static void updateActiveHost() {
        RearGlTextureView next = AVAILABLE_HOSTS.peekLast();
        if (activeHostView == next) return;
        if (activeHostView != null) activeHostView.stopThread();
        activeHostView = next;
        if (next != null) {
            next.surfaceRecoveryAttempts = 0;
            next.startThread(next.availableSurface, next.surfaceWidth, next.surfaceHeight);
        }
    }

    private void startThread(SurfaceTexture surface, int width, int height) {
        renderThread = new RenderThread(surface, width, height, lastRenderThread);
        lastRenderThread = renderThread;
        surfaceThreads.put(surface, renderThread);
        renderThread.start();
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
        synchronized (RENDER_LOCK) {
            if (availableSurface != surface) return;
            surfaceWidth = width;
            surfaceHeight = height;
            if (renderThread != null) renderThread.updateSize(width, height);
        }
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
        synchronized (RENDER_LOCK) {
            RenderThread owner = surfaceThreads.get(surface);
            if (owner != null) {
                owner.releaseSurfaceOnExit = true;
                owner.requestStop();
            }
            if (availableSurface == surface) {
                availableSurface = null;
                AVAILABLE_HOSTS.remove(this);
                updateActiveHost();
            }
            return owner == null;
        }
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture surface) {}

    private void stopThread() {
        RenderThread t = renderThread;
        renderThread = null;
        if (t != null) t.requestStop();
    }

    private void wakeRenderThread() {
        synchronized (RENDER_LOCK) {
            if (renderThread != null) {
                renderThread.wake();
            }
        }
    }

    private static final class FrameTimings {
        private int samples;
        private long drawTotalNs;
        private long swapTotalNs;
        private long maxNs;

        void record(long drawStartNs, long swapStartNs) {
            long endNs = System.nanoTime();
            samples++;
            drawTotalNs += swapStartNs - drawStartNs;
            swapTotalNs += endNs - swapStartNs;
            maxNs = Math.max(maxNs, endNs - drawStartNs);
        }

        String summary() {
            if (samples == 0) return "n=0";
            double sampleNsPerMs = samples * 1_000_000.0;
            return String.format(Locale.ROOT, "n=%d drawAvgMs=%.2f swapAvgMs=%.2f drawSwapMaxMs=%.2f",
                    samples, drawTotalNs / sampleNsPerMs, swapTotalNs / sampleNsPerMs, maxNs / 1_000_000.0);
        }

        void reset() {
            samples = 0;
            drawTotalNs = 0L;
            swapTotalNs = 0L;
            maxNs = 0L;
        }
    }

    private final class RenderThread extends Thread {
        private final SurfaceTexture surfaceTexture;
        private RenderThread predecessor;
        private boolean releaseSurfaceOnExit;
        private final Object threadLock = new Object();
        private volatile boolean running = true;
        private int width;
        private int height;

        private EGLDisplay eglDisplay = EGL14.EGL_NO_DISPLAY;
        private EGLConfig eglConfig = null;
        private EGLContext eglContext = EGL14.EGL_NO_CONTEXT;
        private EGLSurface eglSurface = EGL14.EGL_NO_SURFACE;
        private EGLSurface mirrorEglSurface = EGL14.EGL_NO_SURFACE;
        private EGLSurface currentEglSurface = EGL14.EGL_NO_SURFACE;
        private int boundMirrorGen = -1;
        private int boundMirrorW = 0;
        private int boundMirrorH = 0;
        private long rearDueNs;
        private long mirrorDueNs;
        private DisplayStateHub.RenderMode pacingMode;
        private int pacingFps = -1;
        private boolean mirrorWasActive;

        RenderThread(SurfaceTexture surfaceTexture, int width, int height, RenderThread predecessor) {
            super("RearNativeGL");
            this.surfaceTexture = surfaceTexture;
            this.width = width;
            this.height = height;
            this.predecessor = predecessor;
        }

        void updateSize(int w, int h) {
            synchronized (threadLock) {
                width = w;
                height = h;
                threadLock.notifyAll();
            }
        }

        void wake() {
            synchronized (threadLock) {
                threadLock.notifyAll();
            }
        }

        void requestStop() {
            running = false;
            wake();
        }

        @Override
        public void run() {
            boolean rendererInitialized = false;
            try {
                if (predecessor != null) {
                    predecessor.join();
                    predecessor = null;
                }
                if (!running || released) return;
                if (!initEgl()) {
                    Log.e(TAG, "EGL init failed: 0x" + Integer.toHexString(EGL14.eglGetError()));
                    HostDiagnostics.event("render", "EGL init failed: 0x"
                            + Integer.toHexString(EGL14.eglGetError()));
                    HostDiagnostics.report(getContext());
                    return;
                }
                rendererInitialized = true;
                renderer.onSurfaceCreated();
                long startNs = System.nanoTime();
                long statWindowStartNs = startNs;
                long lastDisplaySyncNs = startNs;
                long lastDrawErrorLogNs = 0L;
                int statFrames = 0;
                int statMirrorFrames = 0;
                boolean mainFrameSubmitted = false;
                FrameTimings rearTimings = new FrameTimings();
                FrameTimings mirrorTimings = new FrameTimings();
                DisplayStateHub.RenderMode timingMode = null;

                while (running && !released) {
                    long loopNs = System.nanoTime();
                    if (loopNs - lastDisplaySyncNs >= 250_000_000L) {
                        lastDisplaySyncNs = loopNs;
                        Display d = attachedDisplay;
                        if (d != null) {
                            DisplayStateHub.syncPhysicalDisplayState(d.getState());
                        }
                    }
                    DisplayStateHub.RenderMode mode = DisplayStateHub.getEffectiveMode();
                    int targetFps = DisplayStateHub.getTargetFps(mode);
                    boolean measure = DisplayStateHub.getConfig().debugLogEnabled;
                    DisplayStateHub.RenderMode sampleMode = measure ? mode : null;
                    if (sampleMode != timingMode) {
                        rearTimings.reset();
                        mirrorTimings.reset();
                        timingMode = sampleMode;
                    }
                    syncMirrorEglSurface();
                    boolean mainShouldRender = attached && viewVisible && targetFps > 0;
                    boolean mirrorActive = (mirrorEglSurface != EGL14.EGL_NO_SURFACE);
                    if (!mainShouldRender && !mirrorActive) {
                        synchronized (threadLock) {
                            if (running && !released) {
                                try {
                                    threadLock.wait(500);
                                } catch (InterruptedException ignored) {
                                    break;
                                }
                            }
                        }
                        continue;
                    }

                    long rearBudgetNs = mainShouldRender ? DisplayStateHub.getFrameBudgetNs(mode) : 0L;
                    if (mainShouldRender && mode == DisplayStateHub.RenderMode.AOD
                            && renderer.isAodBackgroundFading()) {
                        rearBudgetNs = Math.min(rearBudgetNs, MIRROR_FRAME_BUDGET_NS);
                    }
                    if (mainShouldRender && rearBudgetNs <= 0L) {
                        rearBudgetNs = 1_000_000_000L / Math.max(1, targetFps);
                    }
                    if (mode != pacingMode || targetFps != pacingFps) {
                        pacingMode = mode;
                        pacingFps = targetFps;
                        rearDueNs = 0L;
                    }
                    if (mirrorActive && !mirrorWasActive) {
                        mirrorDueNs = 0L;
                    }
                    mirrorWasActive = mirrorActive;

                    long frameStartNs = System.nanoTime();
                    boolean drawMain = mainShouldRender && frameStartNs >= rearDueNs;
                    boolean drawMirror = mirrorActive && frameStartNs >= mirrorDueNs;
                    if (!drawMain && !drawMirror) {
                        long nextDueNs = mainShouldRender ? rearDueNs : Long.MAX_VALUE;
                        if (mirrorActive) nextDueNs = Math.min(nextDueNs, mirrorDueNs);
                        if (nextDueNs == Long.MAX_VALUE) {
                            nextDueNs = frameStartNs + 500_000_000L;
                        }
                        if (sleepUntil(nextDueNs, mode, targetFps)) {
                            rearDueNs = 0L;
                        }
                        continue;
                    }
                    int w, h;
                    synchronized (threadLock) {
                        w = width;
                        h = height;
                    }
                    double timeSec = (frameStartNs - startNs) / 1_000_000_000.0;

                    if (drawMain) {
                        if (currentEglSurface != eglSurface) {
                            if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                                throw new IllegalStateException("Rear EGL bind failed: 0x"
                                        + Integer.toHexString(EGL14.eglGetError()));
                            }
                            currentEglSurface = eglSurface;
                        }
                        renderer.onSurfaceChanged(w, h);
                        long drawStartNs = measure ? System.nanoTime() : 0L;
                        try {
                            renderer.onDrawFrame(timeSec, mode);
                        } catch (Throwable drawErr) {
                            long errNow = System.nanoTime();
                            if (errNow - lastDrawErrorLogNs >= 5_000_000_000L) {
                                lastDrawErrorLogNs = errNow;
                                Log.e(TAG, "Frame draw failed (isolated)", drawErr);
                            }
                        }
                        long swapStartNs = measure ? System.nanoTime() : 0L;
                        if (!EGL14.eglSwapBuffers(eglDisplay, eglSurface)) {
                            throw new IllegalStateException("Rear EGL swap failed: 0x"
                                    + Integer.toHexString(EGL14.eglGetError()));
                        }
                        if (measure) rearTimings.record(drawStartNs, swapStartNs);
                        statFrames++;
                        if (!mainFrameSubmitted) {
                            mainFrameSubmitted = true;
                            surfaceRecoveryAttempts = 0;
                            Log.i(TAG, "First frame submitted to rear surface: " + w + "x" + h);
                            HostDiagnostics.event("render", "firstFrame " + w + "x" + h
                                    + " mode=" + mode.name());
                            HostDiagnostics.report(getContext());
                            reportStatusSafe(String.format(Locale.ROOT,
                                    "mode=%s target=%d actual=%.1f mirror=%.1f size=%dx%d char=%s",
                                    mode.name(), targetFps, (double) targetFps, 0.0,
                                    w, h, DisplayStateHub.getConfig().activeCharacter));
                        }
                        rearDueNs = Math.max(System.nanoTime(), frameStartNs + rearBudgetNs);
                    }

                    if (drawMirror) {
                        boolean mirrorOk = false;
                        if (EGL14.eglMakeCurrent(eglDisplay, mirrorEglSurface, mirrorEglSurface, eglContext)) {
                            currentEglSurface = mirrorEglSurface;
                            renderer.setMirrorPass(true);
                            try {
                                renderer.onSurfaceChanged(boundMirrorW, boundMirrorH);
                                DisplayStateHub.RenderMode mirrorMode =
                                        (mode == DisplayStateHub.RenderMode.PAUSED) ? DisplayStateHub.RenderMode.ACTIVE : mode;
                                long drawStartNs = measure ? System.nanoTime() : 0L;
                                try {
                                    renderer.onDrawFrame(timeSec, mirrorMode);
                                } catch (Throwable drawErr) {
                                    long errNow = System.nanoTime();
                                    if (errNow - lastDrawErrorLogNs >= 5_000_000_000L) {
                                        lastDrawErrorLogNs = errNow;
                                        Log.e(TAG, "Mirror frame draw failed (isolated)", drawErr);
                                    }
                                }
                                long swapStartNs = measure ? System.nanoTime() : 0L;
                                if (EGL14.eglSwapBuffers(eglDisplay, mirrorEglSurface)) {
                                    if (measure) mirrorTimings.record(drawStartNs, swapStartNs);
                                    statMirrorFrames++;
                                    mirrorOk = true;
                                }
                            } finally {
                                renderer.setMirrorPass(false);
                            }
                        }
                        if (!mirrorOk) {
                            if (EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                                currentEglSurface = eglSurface;
                            } else {
                                currentEglSurface = EGL14.EGL_NO_SURFACE;
                            }
                            EGL14.eglDestroySurface(eglDisplay, mirrorEglSurface);
                            mirrorEglSurface = EGL14.EGL_NO_SURFACE;
                        } else {
                            if (EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                                currentEglSurface = eglSurface;
                            } else {
                                currentEglSurface = EGL14.EGL_NO_SURFACE;
                            }
                        }
                        renderer.onSurfaceChanged(w, h);
                        mirrorDueNs = Math.max(System.nanoTime(), frameStartNs + MIRROR_FRAME_BUDGET_NS);
                    }

                    long statNowNs = System.nanoTime();
                    if (statNowNs - statWindowStartNs >= 10_000_000_000L) {
                        double fps = statFrames * 1_000_000_000.0 / (statNowNs - statWindowStartNs);
                        double mirrorFps = statMirrorFrames * 1_000_000_000.0 / (statNowNs - statWindowStartNs);
                        RearConfig curCfg = DisplayStateHub.getConfig();
                        String heartbeat = String.format(Locale.ROOT,
                                "mode=%s target=%d actual=%.1f mirror=%.1f size=%dx%d char=%s",
                                mode.name(), targetFps, fps, mirrorFps, w, h, curCfg.activeCharacter);
                        if (curCfg.debugLogEnabled) {
                            Log.i(TAG, "Render heartbeat: " + heartbeat);
                            if (measure) {
                                Log.i(TAG, "Frame timings: mode=" + mode.name()
                                        + " rear[" + rearTimings.summary() + "]"
                                        + " mirror[" + mirrorTimings.summary() + "]");
                            }
                        }
                        reportStatusSafe(heartbeat);
                        statWindowStartNs = statNowNs;
                        statFrames = 0;
                        statMirrorFrames = 0;
                        rearTimings.reset();
                        mirrorTimings.reset();
                    }

                    long nextDueNs = mainShouldRender ? rearDueNs : Long.MAX_VALUE;
                    if (mirrorActive) {
                        nextDueNs = Math.min(nextDueNs, mirrorDueNs);
                    }
                    if (nextDueNs == Long.MAX_VALUE) {
                        nextDueNs = statNowNs + 500_000_000L;
                    }
                    if (sleepUntil(nextDueNs, mode, targetFps)) {
                        rearDueNs = 0L;
                    }
                }
            } catch (Throwable t) {
                Log.e(TAG, "Render loop crashed", t);
                HostDiagnostics.event("render", "renderLoopCrash: " + t);
                HostDiagnostics.report(getContext());
            } finally {
                if (rendererInitialized) {
                    try {
                        renderer.onRelease();
                    } catch (Throwable ignored) {}
                }
                try {
                    releaseEgl();
                } finally {
                    synchronized (RENDER_LOCK) {
                        surfaceThreads.remove(surfaceTexture, this);
                        if (releaseSurfaceOnExit) surfaceTexture.release();
                        if (lastRenderThread == this) lastRenderThread = null;
                    }
                }
                if (running && !released) {
                    if (surfaceRecoveryAttempts >= MAX_SURFACE_RECOVERY_ATTEMPTS) {
                        Log.e(TAG, "EGL recovery limit reached (" + MAX_SURFACE_RECOVERY_ATTEMPTS
                                + "), stopping further retries");
                    } else {
                        long backoffMs = Math.min(3000L, 350L << Math.min(3, surfaceRecoveryAttempts));
                        postDelayed(() -> {
                            synchronized (RENDER_LOCK) {
                                if (renderThread != this || released || !attached
                                        || !isAvailable() || getSurfaceTexture() != surfaceTexture) return;
                                surfaceRecoveryAttempts++;
                                Log.w(TAG, "Recreating EGL for existing rear surface, attempt "
                                        + surfaceRecoveryAttempts + "/" + MAX_SURFACE_RECOVERY_ATTEMPTS);
                                startThread(surfaceTexture, getWidth(), getHeight());
                            }
                        }, backoffMs);
                    }
                }
            }
        }

        private void reportStatusSafe(String status) {
            if (!STATUS_IN_FLIGHT.compareAndSet(false, true)) return;
            STATUS_EXECUTOR.execute(() -> {
                try {
                    if (released || !running) return;
                    getContext().getContentResolver().call(
                            RearConfigProvider.URI, RearConfigProvider.METHOD_REPORT_STATUS, status, null);
                } catch (Throwable ignored) {
                } finally {
                    STATUS_IN_FLIGHT.set(false);
                }
            });
        }

        private boolean initEgl() {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) return false;
            int[] version = new int[2];
            if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) return false;

            int[] configAttribs = {
                    EGL14.EGL_RED_SIZE, 8,
                    EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    EGL14.EGL_NONE
            };
            EGLConfig[] configs = new EGLConfig[1];
            int[] numConfigs = new int[1];
            if (!EGL14.eglChooseConfig(eglDisplay, configAttribs, 0, configs, 0, 1, numConfigs, 0)
                    || numConfigs[0] <= 0) {
                return false;
            }
            eglConfig = configs[0];

            int[] contextAttribs = {
                    EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
                    EGL14.EGL_NONE
            };
            eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, contextAttribs, 0);
            if (eglContext == EGL14.EGL_NO_CONTEXT) return false;

            int[] surfaceAttribs = { EGL14.EGL_NONE };
            eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, configs[0], surfaceTexture, surfaceAttribs, 0);
            if (eglSurface == EGL14.EGL_NO_SURFACE) return false;

            if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return false;
            currentEglSurface = eglSurface;
            return true;
        }

        private Surface boundMirrorSurface;

        private void syncMirrorEglSurface() {
            Surface s;
            int targetW;
            int targetH;
            synchronized (MIRROR_LOCK) {
                int gen = pendingMirrorGen;
                if (gen == boundMirrorGen) return;
                boundMirrorGen = gen;
                s = pendingMirrorSurface;
                targetW = pendingMirrorW;
                targetH = pendingMirrorH;
            }
            if (mirrorEglSurface != EGL14.EGL_NO_SURFACE) {
                if (EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                    currentEglSurface = eglSurface;
                } else {
                    currentEglSurface = EGL14.EGL_NO_SURFACE;
                }
                EGL14.eglDestroySurface(eglDisplay, mirrorEglSurface);
                mirrorEglSurface = EGL14.EGL_NO_SURFACE;
            }
            if (boundMirrorSurface != null && boundMirrorSurface != s) {
                try { boundMirrorSurface.release(); } catch (Throwable ignored) {}
            }
            boundMirrorSurface = s;
            if (s != null && s.isValid() && eglConfig != null) {
                try {
                    mirrorEglSurface = EGL14.eglCreateWindowSurface(
                            eglDisplay, eglConfig, s, new int[]{EGL14.EGL_NONE}, 0);
                    if (mirrorEglSurface == EGL14.EGL_NO_SURFACE) {
                        Log.w(TAG, "eglCreateWindowSurface returned EGL_NO_SURFACE for mirror");
                    } else {
                        int[] extent = new int[2];
                        boolean queried = EGL14.eglQuerySurface(eglDisplay, mirrorEglSurface,
                                EGL14.EGL_WIDTH, extent, 0)
                                && EGL14.eglQuerySurface(eglDisplay, mirrorEglSurface, EGL14.EGL_HEIGHT, extent, 1);
                        boundMirrorW = queried && extent[0] > 0 ? extent[0] : targetW;
                        boundMirrorH = queried && extent[1] > 0 ? extent[1] : targetH;
                        Log.i(TAG, "Mirror preview surface attached: " + boundMirrorW + "x" + boundMirrorH);
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "Failed to create mirror EGLSurface", t);
                    mirrorEglSurface = EGL14.EGL_NO_SURFACE;
                }
            }
        }

        private boolean sleepUntil(long deadlineNs, DisplayStateHub.RenderMode mode, int targetFps) {
            int sleptCfgVer = DisplayStateHub.getConfigVersion();
            int sleptEventTok = DisplayStateHub.getEventActionToken();
            DisplayStateHub.MusicWallpaper sleptWallpaper = DisplayStateHub.getMusicWallpaper();
            int sleptMirrorGen = pendingMirrorGen;
            while (running && !released) {
                long remNs = deadlineNs - System.nanoTime();
                if (remNs <= 1_000_000L) {
                    return false;
                }
                if (DisplayStateHub.getEffectiveMode() != mode
                        || DisplayStateHub.getTargetFps(mode) != targetFps
                        || DisplayStateHub.getConfigVersion() != sleptCfgVer
                        || DisplayStateHub.getEventActionToken() != sleptEventTok
                        || DisplayStateHub.getMusicWallpaper() != sleptWallpaper
                        || pendingMirrorGen != sleptMirrorGen) {
                    return true;
                }
                long sleepMs = remNs / 1_000_000L;
                int sleepRemNs = (int) (remNs % 1_000_000L);
                synchronized (threadLock) {
                    if (running && !released) {
                        try {
                            threadLock.wait(sleepMs, sleepRemNs);
                        } catch (InterruptedException ignored) {
                            running = false;
                            return false;
                        }
                    }
                }
            }
            return false;
        }

        private void releaseEgl() {
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                if (mirrorEglSurface != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglDestroySurface(eglDisplay, mirrorEglSurface);
                    mirrorEglSurface = EGL14.EGL_NO_SURFACE;
                }
                if (eglSurface != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglDestroySurface(eglDisplay, eglSurface);
                }
                if (eglContext != EGL14.EGL_NO_CONTEXT) {
                    EGL14.eglDestroyContext(eglDisplay, eglContext);
                }
                EGL14.eglTerminate(eglDisplay);
            }
            eglSurface = EGL14.EGL_NO_SURFACE;
            currentEglSurface = EGL14.EGL_NO_SURFACE;
            eglContext = EGL14.EGL_NO_CONTEXT;
            eglDisplay = EGL14.EGL_NO_DISPLAY;
            if (boundMirrorSurface != null) {
                synchronized (MIRROR_LOCK) {
                    if (boundMirrorSurface != pendingMirrorSurface) {
                        boundMirrorSurface.release();
                    }
                }
                boundMirrorSurface = null;
            }
        }
    }
}
