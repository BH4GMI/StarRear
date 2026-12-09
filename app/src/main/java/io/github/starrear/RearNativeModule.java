package io.github.starrear;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Looper;
import android.view.GestureDetector;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class RearNativeModule implements IXposedHookLoadPackage {
    private static final String HOST_PKG = "com.xiaomi.subscreencenter";
    private static final Map<Object, RearGlTextureView> NATIVE_VIEWS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, Boolean> FALLBACK_ELEMENTS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final ExecutorService IPC_EXEC = Executors.newSingleThreadExecutor();
    private static volatile boolean receiverRegistered = false;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (!HOST_PKG.equals(lp.packageName) || !HOST_PKG.equals(lp.processName)) return;
        XposedBridge.log("RearNative: attaching to " + lp.processName);
        hookWebViewScreenElement(lp);
        hookMamlView(lp);
        hookDozeService(lp);
        hookDisableLongPressWallpaper();
    }

    static void syncConfigFromProvider(Context context) {
        if (context == null) return;
        try {
            Bundle b = context.getContentResolver().call(
                    RearConfigProvider.URI,
                    RearConfigProvider.METHOD_CONFIG,
                    null,
                    null);
            if (b != null) {
                RearConfig cfg = RearConfig.fromBundle(b);
                DisplayStateHub.applyConfig(cfg);
                XposedBridge.log("RearNative: synced config char=" + cfg.activeCharacter
                        + " fps=" + cfg.activeFps + "/" + cfg.idleFps + "/" + cfg.aodFps);
            }
        } catch (Throwable t) {
            XposedBridge.log("RearNative: config sync skipped: " + t.getMessage());
        }
    }

    private static void ensureReceivers(Context context) {
        if (receiverRegistered || context == null) return;
        Context appCtx = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        synchronized (RearNativeModule.class) {
            if (receiverRegistered) return;
            try {
                BroadcastReceiver receiver = new BroadcastReceiver() {
                    @Override
                    public void onReceive(Context ctx, Intent intent) {
                        try {
                            if (intent == null) return;
                            String act = intent.getAction();
                            if (RearConfigProvider.ACTION_CONFIG_CHANGED.equals(act)) {
                                final Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
                                boolean reloadAssets = intent.getBooleanExtra(
                                        RearConfigProvider.EXTRA_RELOAD_CHARACTER_ASSETS, false);
                                IPC_EXEC.execute(() -> {
                                    syncConfigFromProvider(app);
                                    if (reloadAssets) DisplayStateHub.requestCharacterReload();
                                });
                            } else if (RearConfigProvider.ACTION_PREVIEW_SURFACE.equals(act)) {
                                Surface s = intent.getParcelableExtra("surface");
                                int mw = intent.getIntExtra("width", 0);
                                int mh = intent.getIntExtra("height", 0);
                                RearGlTextureView.attachMirrorSurface(s, mw, mh);
                            } else if (RearConfigProvider.ACTION_PREVIEW_TOUCH.equals(act)) {
                                float nx = intent.getFloatExtra("nx", 0.5f);
                                float ny = intent.getFloatExtra("ny", 0.5f);
                                int actionMasked = intent.getIntExtra("action", 0);
                                long eventTime = intent.getLongExtra("eventTime", android.os.SystemClock.uptimeMillis());
                                RearGlTextureView.dispatchMirrorTouch(nx, ny, actionMasked, eventTime);
                            } else if (RearConfigProvider.ACTION_MUSIC_STATE.equals(act)) {
                                boolean playing = intent.getBooleanExtra("playing", false);
                                boolean hasLyric = intent.getBooleanExtra("hasLyric", false);
                                String l1 = intent.getStringExtra("line1");
                                String l2 = intent.getStringExtra("line2");
                                long cver = intent.getLongExtra("coverVersion", 0L);
                                float bpm = intent.getFloatExtra("bpm", 135f);
                                float phraseEnergy = intent.getFloatExtra("phraseEnergy", 0.85f);
                                long posMs = intent.getLongExtra("posMs", 0L);
                                long posRt = intent.getLongExtra("posRealtimeMs", 0L);
                                DisplayStateHub.updateMusicState(playing, hasLyric, l1, l2,
                                        intent.getStringExtra("previousLine"), intent.getStringExtra("nextLine"),
                                        intent.getStringExtra("translation"),
                                        intent.getBooleanExtra("lowerActive", false), cver, bpm, posMs, posRt, phraseEnergy);
                            } else if (Intent.ACTION_USER_UNLOCKED.equals(act)
                                    || Intent.ACTION_USER_PRESENT.equals(act)) {
                                final Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
                                IPC_EXEC.execute(() -> {
                                    syncConfigFromProvider(app);
                                    DisplayStateHub.requestCharacterReload();
                                });
                                XposedBridge.log("RearNative: user unlocked (" + act + "), refreshing config & assets");
                            } else if (Intent.ACTION_POWER_CONNECTED.equals(act)) {
                                if (DisplayStateHub.getConfig().chargingActionEnabled) {
                                    DisplayStateHub.triggerEventAction();
                                    XposedBridge.log("RearNative: charging easter-egg triggered");
                                }
                            }
                        } catch (Throwable t) {
                            XposedBridge.log("RearNative: receiver error: " + t);
                        }
                    }
                };
                IntentFilter filter = new IntentFilter();
                filter.addAction(RearConfigProvider.ACTION_CONFIG_CHANGED);
                filter.addAction(RearConfigProvider.ACTION_PREVIEW_SURFACE);
                filter.addAction(RearConfigProvider.ACTION_PREVIEW_TOUCH);
                filter.addAction(RearConfigProvider.ACTION_MUSIC_STATE);
                filter.addAction(Intent.ACTION_POWER_CONNECTED);
                filter.addAction(Intent.ACTION_USER_UNLOCKED);
                filter.addAction(Intent.ACTION_USER_PRESENT);
                appCtx.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
                receiverRegistered = true;
                XposedBridge.log("RearNative: config receiver registered");
            } catch (Throwable t) {
                XposedBridge.log("RearNative: failed to register receivers: " + t);
            }
        }
    }

    private static Context resolveElementContext(Object element) {
        if (element == null) return null;
        try {
            Object ctx = XposedHelpers.getObjectField(element, "mWindowContext");
            if (ctx instanceof Context) return (Context) ctx;
        } catch (Throwable ignored) {}
        try {
            Object root = XposedHelpers.getObjectField(element, "mRoot");
            if (root != null) {
                Object screenCtx = XposedHelpers.callMethod(root, "getContext");
                if (screenCtx != null) {
                    Object ctx = XposedHelpers.getObjectField(screenCtx, "mContext");
                    if (ctx instanceof Context) return (Context) ctx;
                }
            }
        } catch (Throwable ignored) {}
        // Last resort: scan declared fields up the class hierarchy for any Context instance
        for (Class<?> c = element.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                    if (Context.class.isAssignableFrom(f.getType())) {
                        f.setAccessible(true);
                        Object v = f.get(element);
                        if (v instanceof Context) return (Context) v;
                    }
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static void hookWebViewScreenElement(XC_LoadPackage.LoadPackageParam lp) {
        try {
            Class<?> webCls = XposedHelpers.findClass("com.miui.maml.elements.WebViewScreenElement", lp.classLoader);
            Class<?> holderCls = XposedHelpers.findClass("com.miui.maml.elements.ViewHolderScreenElement", lp.classLoader);

            // Hook getView first; only suppress native WebView creation if getView hook succeeds.
            XposedHelpers.findAndHookMethod(webCls, "getView", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    Object element = param.thisObject;
                    if (FALLBACK_ELEMENTS.containsKey(element)) return;
                    try {
                        RearGlTextureView existing = NATIVE_VIEWS.get(element);
                        if (existing != null) {
                            param.setResult(existing);
                            return;
                        }
                        Context ctx = resolveElementContext(element);
                        if (ctx == null) {
                            FALLBACK_ELEMENTS.put(element, Boolean.TRUE);
                            XposedBridge.log("RearNative: context unavailable, falling back to stock WebView");
                            return;
                        }
                        if (Looper.myLooper() != Looper.getMainLooper()) {
                            param.setResult(new View(ctx));
                            return;
                        }
                        ensureReceivers(ctx);
                        syncConfigFromProvider(ctx);
                        RearGlTextureView glView = new RearGlTextureView(ctx, new Live2dSceneRenderer(ctx));
                        glView.setLayoutParams(new ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT));
                        NATIVE_VIEWS.put(element, glView);
                        XposedBridge.log("RearNative: mounted native GL TextureView for WebViewScreenElement");
                        param.setResult(glView);
                    } catch (Throwable t) {
                        FALLBACK_ELEMENTS.put(element, Boolean.TRUE);
                        XposedBridge.log("RearNative: getView takeover failed, falling back to stock WebView: " + t);
                    }
                }
            });

            hookOptionalMethod(webCls, "ensureWebViewCreated", new Class<?>[0], new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!FALLBACK_ELEMENTS.containsKey(param.thisObject)) {
                        param.setResult(null);
                    }
                }
            });

            hookOptionalMethod(webCls, "loadUrl", new Class<?>[]{String.class}, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (FALLBACK_ELEMENTS.containsKey(param.thisObject)) return;
                    Object url = param.args[0];
                    if (url instanceof String) {
                        try {
                            XposedHelpers.setObjectField(param.thisObject, "mCurUrl", url);
                        } catch (Throwable ignored) {}
                    }
                    param.setResult(null);
                }
            });

            hookOptionalMethod(webCls, "runjs", new Class<?>[]{String.class}, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (FALLBACK_ELEMENTS.containsKey(param.thisObject)) return;
                    try {
                        Object jsObj = param.args[0];
                        if (jsObj instanceof String) {
                            String js = (String) jsObj;
                            if (js.contains("petHostEnterAod")) {
                                DisplayStateHub.setHostAod(true);
                            } else if (js.contains("petHostExitAod")) {
                                DisplayStateHub.setHostAod(false);
                            }
                        }
                    } catch (Throwable ignored) {}
                    param.setResult(null);
                }
            });

            hookOptionalMethod(webCls, "pauseWebView", new Class<?>[]{boolean.class}, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (FALLBACK_ELEMENTS.containsKey(param.thisObject)) return;
                    try {
                        boolean paused = Boolean.TRUE.equals(param.args[0]);
                        DisplayStateHub.setMamlPaused(paused);
                    } catch (Throwable ignored) {}
                    param.setResult(null);
                }
            });

            hookOptionalMethod(webCls, "reload", new Class<?>[0], new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!FALLBACK_ELEMENTS.containsKey(param.thisObject)) param.setResult(null);
                }
            });

            hookOptionalMethod(webCls, "clearCache", new Class<?>[0], new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!FALLBACK_ELEMENTS.containsKey(param.thisObject)) param.setResult(null);
                }
            });

            hookOptionalMethod(webCls, "goBack", new Class<?>[0], new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!FALLBACK_ELEMENTS.containsKey(param.thisObject)) param.setResult(null);
                }
            });

            hookOptionalMethod(holderCls, "finish", new Class<?>[0], new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        if (!webCls.isInstance(param.thisObject)) return;
                        FALLBACK_ELEMENTS.remove(param.thisObject);
                        RearGlTextureView glView = NATIVE_VIEWS.remove(param.thisObject);
                        if (glView != null) {
                            glView.release();
                            XposedBridge.log("RearNative: released native GL TextureView");
                        }
                    } catch (Throwable t) {
                        XposedBridge.log("RearNative: finish cleanup error: " + t);
                    }
                }
            });

            XposedBridge.log("RearNative: WebViewScreenElement hooks installed");
        } catch (Throwable t) {
            XposedBridge.log("RearNative: failed to hook WebViewScreenElement (stock host unaffected): " + t);
        }
    }

    private static void hookDisableLongPressWallpaper() {
        try {
            XC_MethodHook blockLongClick = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!NATIVE_VIEWS.isEmpty()
                            && DisplayStateHub.getConfig().disableLongPressWallpaper) {
                        param.setResult(Boolean.TRUE);
                    }
                }
            };
            hookOptionalMethod(View.class, "performLongClick", new Class<?>[0], blockLongClick);
            hookOptionalMethod(View.class, "performLongClick", new Class<?>[]{float.class, float.class}, blockLongClick);

            hookOptionalMethod(GestureDetector.class, "dispatchLongPress", new Class<?>[0], new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!NATIVE_VIEWS.isEmpty()
                            && DisplayStateHub.getConfig().disableLongPressWallpaper) {
                        param.setResult(null);
                    }
                }
            });
            XposedBridge.log("RearNative: long-press wallpaper guard installed");
        } catch (Throwable t) {
            XposedBridge.log("RearNative: long-press wallpaper guard failed: " + t);
        }
    }

    private static boolean hasRearGlChild(ViewGroup vg) {
        for (int i = 0; i < vg.getChildCount(); i++) {
            View c = vg.getChildAt(i);
            if (c instanceof RearGlTextureView) return true;
            if (c instanceof ViewGroup && hasRearGlChild((ViewGroup) c)) return true;
        }
        return false;
    }

    private static boolean isMainWatchfaceMamlView(View v) {
        if (v == null) return false;
        android.view.ViewParent p = v.getParent();
        while (p instanceof View) {
            View pv = (View) p;
            String cn = pv.getClass().getName();
            if (cn.contains("MainPanel")) return true;
            p = pv.getParent();
        }
        return false;
    }

    private static void hookMamlView(XC_LoadPackage.LoadPackageParam lp) {
        try {
            Class<?> mamlCls = XposedHelpers.findClass("com.miui.maml.component.MamlView", lp.classLoader);
            XposedHelpers.findAndHookMethod(mamlCls, "onAttachedToWindow", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (!(param.thisObject instanceof ViewGroup)) return;
                        final ViewGroup mamlView = (ViewGroup) param.thisObject;
                        if (!isMainWatchfaceMamlView(mamlView)) return;
                        mamlView.post(() -> {
                            try {
                                if (!mamlView.isAttachedToWindow()) return;
                                if (hasRearGlChild(mamlView)) return;
                                if (NATIVE_VIEWS.containsKey(mamlView)) return;
                                android.view.ViewParent parent = mamlView.getParent();
                                if (!(parent instanceof ViewGroup)) return;
                                ViewGroup hostContainer = (ViewGroup) parent;
                                if (hasRearGlChild(hostContainer)) return;
                                Context ctx = hostContainer.getContext();
                                if (ctx == null) return;
                                Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
                                ensureReceivers(appCtx);
                                syncConfigFromProvider(appCtx);
                                Live2dSceneRenderer renderer = new Live2dSceneRenderer(appCtx);
                                RearGlTextureView glView = new RearGlTextureView(ctx, renderer);
                                glView.setLayoutParams(new ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT));
                                NATIVE_VIEWS.put(mamlView, glView);
                                hostContainer.addView(glView);
                                glView.bringToFront();
                                mamlView.setVisibility(View.INVISIBLE);
                                XposedBridge.log("RearNative: universal MamlView takeover attached to "
                                        + hostContainer.getClass().getSimpleName()
                                        + " (" + hostContainer.getWidth() + "x" + hostContainer.getHeight() + ")");
                            } catch (Throwable t) {
                                XposedBridge.log("RearNative: MamlView takeover failed: " + t);
                            }
                        });
                    } catch (Throwable t) {
                        XposedBridge.log("RearNative: MamlView onAttachedToWindow hook error: " + t);
                    }
                }
            });

            XposedHelpers.findAndHookMethod(mamlCls, "onDetachedFromWindow", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        RearGlTextureView v = NATIVE_VIEWS.remove(param.thisObject);
                        if (v != null) {
                            v.release();
                            XposedBridge.log("RearNative: released MamlView RearGlTextureView");
                        }
                    } catch (Throwable t) {
                        XposedBridge.log("RearNative: MamlView onDetachedFromWindow error: " + t);
                    }
                }
            });
            XposedBridge.log("RearNative: hooked MamlView universal takeover");
        } catch (Throwable t) {
            XposedBridge.log("RearNative: MamlView hook skipped: " + t);
        }
    }

    private static void hookDozeService(XC_LoadPackage.LoadPackageParam lp) {
        try {
            Class<?> service = XposedHelpers.findClass("com.xiaomi.subscreencenter.doze.DozeService", lp.classLoader);
            hookOptionalMethod(service, "onDreamingStarted", new Class<?>[0], new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        DisplayStateHub.setDozeDreaming(true);
                        cancelDozeAutoOffAlarm(param.thisObject);
                        XposedBridge.log("RearNative: DozeService onDreamingStarted -> mode=" + DisplayStateHub.getEffectiveMode());
                    } catch (Throwable t) {
                        XposedBridge.log("RearNative: onDreamingStarted hook error: " + t);
                    }
                }
            });
            hookOptionalMethod(service, "onDreamingStopped", new Class<?>[0], new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        DisplayStateHub.setDozeDreaming(false);
                        XposedBridge.log("RearNative: DozeService onDreamingStopped -> mode=" + DisplayStateHub.getEffectiveMode());
                    } catch (Throwable t) {
                        XposedBridge.log("RearNative: onDreamingStopped hook error: " + t);
                    }
                }
            });
            hookOptionalMethod(service, "setDozeScreenState", new Class<?>[]{int.class}, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (!param.hasThrowable() && param.args[0] instanceof Integer) {
                            int state = (Integer) param.args[0];
                            DisplayStateHub.setDisplayState(state);
                            XposedBridge.log("RearNative: DozeService displayState=" + state
                                    + " mode=" + DisplayStateHub.getEffectiveMode());
                        }
                    } catch (Throwable t) {
                        XposedBridge.log("RearNative: setDozeScreenState hook error: " + t);
                    }
                }
            });
            // Disable HyperOS 90s rear-screen auto-off timer when main screen is unlocked (Keyguard false)
            hookOptionalMethod(service, "b", new Class<?>[]{boolean.class}, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (!param.hasThrowable() && Boolean.FALSE.equals(param.args[0])) {
                            cancelDozeAutoOffAlarm(param.thisObject);
                        }
                    } catch (Throwable ignored) {}
                }
            });
            XposedBridge.log("RearNative: DozeService hook installed");
        } catch (Throwable t) {
            XposedBridge.log("RearNative: DozeService hook unavailable: " + t);
        }
    }

    private static void cancelDozeAutoOffAlarm(Object dozeService) {
        if (dozeService == null) return;
        try {
            Object alarm = XposedHelpers.getObjectField(dozeService, "q");
            if (alarm != null) {
                XposedHelpers.callMethod(alarm, "a");
            }
            XposedHelpers.setBooleanField(dozeService, "s", false);
            XposedBridge.log("RearNative: cancelled DozeService 90s auto-off alarm (keep rear on while main awake)");
        } catch (Throwable ignored) {
            // Host version may differ; safely ignore.
        }
    }

    private static void hookOptionalMethod(Class<?> cls, String name, Class<?>[] params, XC_MethodHook hook) {
        try {
            Object[] args = new Object[params.length + 1];
            System.arraycopy(params, 0, args, 0, params.length);
            args[params.length] = hook;
            XposedHelpers.findAndHookMethod(cls, name, args);
        } catch (Throwable ignored) {
            // Optional method may not exist in all MAML versions.
        }
    }
}
