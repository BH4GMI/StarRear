package io.github.starrear;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    private static final Map<Object, Object> FALLBACK_LINKED_MAML =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Set<String> LOGGED_SKIPPED_CHAINS =
            Collections.synchronizedSet(new HashSet<>());
    private static final Set<Class<?>> HOOKED_GESTURE_CLASSES =
            Collections.synchronizedSet(new HashSet<>());
    private static final Set<Class<?>> LOGGED_MAML_CLASSES =
            Collections.synchronizedSet(new HashSet<>());
    private static boolean dynamicGestureHooked = false;
    private static final ExecutorService IPC_EXEC = Executors.newSingleThreadExecutor();
    private static volatile boolean receiverRegistered = false;
    private static volatile boolean initialConfigSynced = false;
    private static final Set<View> TRACKED_MAML_VIEWS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<View, Boolean>()));

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if ("android".equals(lp.packageName) && "android".equals(lp.processName)) {
            hookRearCoverGuide(lp.classLoader);
            return;
        }
        if (!HOST_PKG.equals(lp.packageName)) return;
        XposedBridge.log("RearNative: attaching to " + lp.processName);
        HostDiagnostics.put("process", lp.processName);
        HostDiagnostics.put("package", lp.packageName);
        HostDiagnostics.event("attach", "process=" + lp.processName);
        hookWebViewScreenElement(lp);
        hookMamlView(lp);
        hookDozeService(lp);
        hookDisableLongPressWallpaper(lp);
        hookHostLifecycleDiagnostics(lp);
        hookActivityGenericFallback(lp);
        try {
            HostDiagnostics.put("host.dexClasses",
                    String.valueOf(HostClassFinder.classNames(lp.classLoader).size()));
        } catch (Throwable ignored) {}
        Context appCtx = currentAppContext();
        if (appCtx != null) {
            ensureConfigSynced(appCtx);
            HostDiagnostics.report(appCtx);
            reportHostStatus(appCtx, "host=starting process=" + lp.processName);
        }
    }

    private static Context currentAppContext() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object app = at.getMethod("currentApplication").invoke(null);
            if (app instanceof Context) return (Context) app;
        } catch (Throwable ignored) {}
        return null;
    }

    private static String parentChain(View v) {
        StringBuilder chain = new StringBuilder();
        android.view.ViewParent p = v != null ? v.getParent() : null;
        while (p instanceof View) {
            View pv = (View) p;
            if (chain.length() > 0) chain.append(" -> ");
            chain.append(pv.getClass().getName());
            p = pv.getParent();
        }
        return chain.toString();
    }

    private static void hookRearCoverGuide(ClassLoader loader) {
        try {
            XposedHelpers.findAndHookMethod("com.android.server.power.DualScreenCoverManager",
                    loader, "showCoverView", int.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            // Suppress rear cover guide on any non-default display.
                            int displayId = (int) param.args[0];
                            if (displayId != android.view.Display.DEFAULT_DISPLAY) {
                                param.setResult(null);
                                XposedBridge.log("RearNative: suppressed rear cover guide on display " + displayId);
                            }
                        }
                    });
            XposedBridge.log("RearNative: rear cover guide hook installed");
        } catch (Throwable t) {
            XposedBridge.log("RearNative: rear cover guide hook unavailable: " + t);
        }
    }

    static boolean syncConfigFromProvider(Context context) {
        if (context == null) return false;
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
                        + " fps=" + cfg.activeFps + "/" + cfg.idleFps + "/" + cfg.aodFps
                        + " disableModule=" + cfg.disableModule);
                return true;
            }
        } catch (Throwable t) {
            XposedBridge.log("RearNative: config sync skipped: " + t.getMessage());
        }
        return false;
    }

    private static void ensureConfigSynced(Context context) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        ensureReceivers(appCtx);
        if (!initialConfigSynced) {
            synchronized (RearNativeModule.class) {
                if (!initialConfigSynced) {
                    initialConfigSynced = syncConfigFromProvider(appCtx);
                }
            }
        }
    }

    private static boolean isModuleDisabled(Context context) {
        if (context != null) ensureConfigSynced(context);
        return DisplayStateHub.getConfig().disableModule;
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
                                final boolean wasDisabled = DisplayStateHub.getConfig().disableModule;
                                IPC_EXEC.execute(() -> {
                                    boolean synced = syncConfigFromProvider(app);
                                    initialConfigSynced = initialConfigSynced || synced;
                                    boolean nowDisabled = DisplayStateHub.getConfig().disableModule;
                                    if (synced && wasDisabled != nowDisabled) {
                                        new Handler(Looper.getMainLooper()).post(
                                                () -> applyModuleToggle(nowDisabled, app));
                                    }
                                    if (reloadAssets && !nowDisabled) DisplayStateHub.requestCharacterReload();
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
                            } else if (RearConfigProvider.ACTION_PREVIEW_ACTION.equals(act)) {
                                String actionName = intent.getStringExtra(RearConfigProvider.EXTRA_PREVIEW_ACTION);
                                DisplayStateHub.triggerPreviewAction(actionName);
                                XposedBridge.log("RearNative: preview action " + actionName);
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
                            } else if (Intent.ACTION_USER_UNLOCKED.equals(act)) {
                                final Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
                                IPC_EXEC.execute(() -> {
                                    syncConfigFromProvider(app);
                                    DisplayStateHub.requestCharacterReload();
                                });
                                XposedBridge.log("RearNative: user unlocked, refreshing config & assets");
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
                filter.addAction(RearConfigProvider.ACTION_PREVIEW_ACTION);
                filter.addAction(RearConfigProvider.ACTION_MUSIC_STATE);
                filter.addAction(Intent.ACTION_POWER_CONNECTED);
                filter.addAction(Intent.ACTION_USER_UNLOCKED);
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
                    if (isModuleDisabled(resolveElementContext(element))) return;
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
                        Context appCtx = ctx.getApplicationContext() != null
                                ? ctx.getApplicationContext() : ctx;
                        RearGlTextureView glView = createRearGlView(ctx, appCtx);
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
                    if (FALLBACK_ELEMENTS.containsKey(param.thisObject) || isModuleDisabled(null)) return;
                    param.setResult(null);
                }
            });

            hookOptionalMethod(webCls, "loadUrl", new Class<?>[]{String.class}, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (FALLBACK_ELEMENTS.containsKey(param.thisObject) || isModuleDisabled(null)) return;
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
                    if (FALLBACK_ELEMENTS.containsKey(param.thisObject) || isModuleDisabled(null)) return;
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
                    if (FALLBACK_ELEMENTS.containsKey(param.thisObject) || isModuleDisabled(null)) return;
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
                    if (FALLBACK_ELEMENTS.containsKey(param.thisObject) || isModuleDisabled(null)) return;
                    param.setResult(null);
                }
            });

            hookOptionalMethod(webCls, "clearCache", new Class<?>[0], new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (FALLBACK_ELEMENTS.containsKey(param.thisObject) || isModuleDisabled(null)) return;
                    param.setResult(null);
                }
            });

            hookOptionalMethod(webCls, "goBack", new Class<?>[0], new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (FALLBACK_ELEMENTS.containsKey(param.thisObject) || isModuleDisabled(null)) return;
                    param.setResult(null);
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
            HostDiagnostics.put("hook.webviewScreenElement", "ok");
            HostDiagnostics.event("hook", "WebViewScreenElement=ok");
        } catch (Throwable t) {
            XposedBridge.log("RearNative: failed to hook WebViewScreenElement (stock host unaffected): " + t);
            HostDiagnostics.put("hook.webviewScreenElement", "failed: " + t);
            HostDiagnostics.event("hook", "WebViewScreenElement=failed: " + t);
        }
    }

    private static volatile boolean statusReportWarned = false;

    private static void reportHostStatus(Context context, String status) {
        if (context == null || status == null) return;
        final Context appCtx = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        IPC_EXEC.execute(() -> {
            try {
                appCtx.getContentResolver().call(
                        RearConfigProvider.URI, RearConfigProvider.METHOD_REPORT_STATUS, status, null);
            } catch (Throwable t) {
                if (!statusReportWarned) {
                    statusReportWarned = true;
                    XposedBridge.log("RearNative: host status report failed: " + t);
                }
            }
        });
    }

    private static Class<?> findMainPanelClass(ClassLoader loader) {
        Class<?> cls = XposedHelpers.findClassIfExists(
                "com.xiaomi.subscreencenter.MainPanel", loader);
        if (cls != null) return cls;
        for (Class<?> candidate : HostClassFinder.loadMatching(loader, "MainPanel")) {
            if (ViewGroup.class.isAssignableFrom(candidate)) return candidate;
        }
        return null;
    }

    private static boolean isGestureRunnableClass(Class<?> cls, Class<?> mainPanelCls) {
        if (cls == null || !Runnable.class.isAssignableFrom(cls)) return false;
        try {
            for (Constructor<?> ctor : cls.getDeclaredConstructors()) {
                Class<?>[] ps = ctor.getParameterTypes();
                if (mainPanelCls == null) {
                    if (ps.length == 2 && ps[1] == Context.class) return true;
                    continue;
                }
                if (ps.length < 2 || ps.length > 4) continue;
                boolean hasContext = false;
                boolean hasPanel = false;
                for (Class<?> p : ps) {
                    if (p == Context.class) {
                        hasContext = true;
                    } else if (p == mainPanelCls
                            || p.isAssignableFrom(mainPanelCls)
                            || mainPanelCls.isAssignableFrom(p)) {
                        hasPanel = true;
                    }
                }
                if (hasContext && hasPanel) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static boolean installLongPressGuard(Class<?> gesture, String source) {
        if (gesture == null || !Runnable.class.isAssignableFrom(gesture)) return false;
        if (!HOOKED_GESTURE_CLASSES.add(gesture)) return true;
        try {
            XposedHelpers.findAndHookMethod(gesture, "run", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (DisplayStateHub.getConfig().disableLongPressWallpaper
                            && !DisplayStateHub.getConfig().disableModule) {
                        param.setResult(null);
                        XposedBridge.log("RearNative: blocked system wallpaper long press");
                    }
                }
            });
            XposedBridge.log("RearNative: long-press wallpaper guard installed on "
                    + gesture.getName() + " (" + source + ")");
            HostDiagnostics.put("hook.longPressWallpaper", "ok:" + gesture.getName());
            HostDiagnostics.event("hook", "longPressWallpaper=ok:" + gesture.getName()
                    + " source=" + source);
            return true;
        } catch (Throwable t) {
            HOOKED_GESTURE_CLASSES.remove(gesture);
            return false;
        }
    }

    private static void discoverGestureRunnables(Object root, Class<?> mainPanelCls) {
        if (root == null) return;
        IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<>();
        discoverGestureRunnables(root, mainPanelCls, 0, seen, new int[]{0});
    }

    private static void discoverGestureRunnables(Object obj, Class<?> mainPanelCls,
            int depth, IdentityHashMap<Object, Boolean> seen, int[] visited) {
        if (obj == null || depth > 5 || visited[0] > 400) return;
        if (seen.put(obj, Boolean.TRUE) != null) return;
        visited[0]++;
        // Root MainPanel is itself a View; only skip nested Views so its own
        // fields (gesture manager -> runnable list) are still traversed.
        if (depth > 0 && obj instanceof View) return;
        if (obj instanceof Runnable && isGestureRunnableClass(obj.getClass(), mainPanelCls)) {
            if (installLongPressGuard(obj.getClass(), "field-scan")) {
                dynamicGestureHooked = true;
            }
            return;
        }
        if (obj instanceof Collection) {
            int n = 0;
            for (Object item : (Collection<?>) obj) {
                discoverGestureRunnables(item, mainPanelCls, depth + 1, seen, visited);
                if (++n >= 64) break;
            }
            return;
        }
        if (obj instanceof Map) {
            int n = 0;
            for (Object item : ((Map<?, ?>) obj).values()) {
                discoverGestureRunnables(item, mainPanelCls, depth + 1, seen, visited);
                if (++n >= 64) break;
            }
            return;
        }
        if (obj.getClass().isArray()) return;
        String cn = obj.getClass().getName();
        if (cn.startsWith("android.") || cn.startsWith("java.") || cn.startsWith("javax.")
                || cn.startsWith("kotlin.") || cn.startsWith("androidx.")
                || cn.startsWith("io.github.starrear")) return;
        for (Class<?> c = obj.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                for (Field f : c.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                    if (f.getType().isPrimitive()) continue;
                    f.setAccessible(true);
                    Object v = f.get(obj);
                    if (v == null) continue;
                    discoverGestureRunnables(v, mainPanelCls, depth + 1, seen, visited);
                    if (visited[0] > 400) return;
                }
            } catch (Throwable ignored) {}
        }
    }

    private static void hookDisableLongPressWallpaper(XC_LoadPackage.LoadPackageParam lp) {
        try {
            Class<?> mainPanel = findMainPanelClass(lp.classLoader);
            // Known obfuscated names first (17 Pro: k2.r, 18 Pro: U1.C).
            // Future updates are covered dynamically when MainPanel is constructed.
            String[] candidates = {"k2.r", "U1.C"};
            boolean installed = false;
            StringBuilder tried = new StringBuilder();
            for (String name : candidates) {
                try {
                    Class<?> gesture = XposedHelpers.findClassIfExists(name, lp.classLoader);
                    if (gesture == null) {
                        tried.append(name).append("=missing; ");
                        continue;
                    }
                    if (mainPanel != null && !isGestureRunnableClass(gesture, mainPanel)) {
                        tried.append(name).append("=signature; ");
                        continue;
                    }
                    if (installLongPressGuard(gesture, "known:" + name)) {
                        installed = true;
                        break;
                    }
                    tried.append(name).append("=hookErr; ");
                } catch (Throwable t) {
                    tried.append(name).append("=err(").append(t.getClass().getSimpleName()).append("); ");
                }
            }
            if (!installed) {
                XposedBridge.log("RearNative: long-press wallpaper guard not installed yet, candidates: " + tried);
                HostDiagnostics.put("hook.longPressWallpaper", "pending: " + tried);
                HostDiagnostics.event("hook", "longPressWallpaper=pending dynamic=" + tried);
            }
        } catch (Throwable t) {
            XposedBridge.log("RearNative: long-press wallpaper guard failed: " + t);
            HostDiagnostics.put("hook.longPressWallpaper", "failed: " + t);
            HostDiagnostics.event("hook", "longPressWallpaper=failed: " + t);
        }
    }

    private static boolean hasRearGlChild(ViewGroup vg) {
        for (int i = 0; i < vg.getChildCount(); i++) {
            View c = vg.getChildAt(i);
            if (c instanceof RearGlTextureView && !((RearGlTextureView) c).isReleased()) {
                return true;
            }
            if (c instanceof ViewGroup && hasRearGlChild((ViewGroup) c)) return true;
        }
        return false;
    }

    private static boolean isMainWatchfaceMamlView(View v) {
        if (v == null) return false;
        StringBuilder chain = new StringBuilder();
        boolean inMainPanel = false;
        boolean inWidgetParent = false;
        boolean inOverlayPanel = false;
        android.view.ViewParent p = v.getParent();
        while (p instanceof View) {
            View pv = (View) p;
            String cn = pv.getClass().getName();
            String id = viewIdName(pv);
            if (chain.length() > 0) chain.append(" -> ");
            chain.append(cn);
            if (cn.contains("MainPanel") || "main_panel".equals(id)) inMainPanel = true;
            if ("subscreen_widget_parent".equals(id) || "widget_parent".equals(id)
                    || "main_panel_content".equals(id)) {
                inWidgetParent = true;
            }
            if (cn.contains("SmartAssistant") || cn.contains("NotificationPanel")
                    || cn.contains("AssistantPanel") || id.contains("assistant")
                    || id.contains("notification")) {
                inOverlayPanel = true;
            }
            p = pv.getParent();
        }
        // The rear-screen overlay panels (pull-down assistant / notification shade)
        // also host MamlViews; never take those over, otherwise the character appears
        // inside the pull-down panel instead of replacing the wallpaper.
        if (inOverlayPanel) return false;
        if (inMainPanel || inWidgetParent) return true;
        // Fallback for future host layouts where the MainPanel class was renamed:
        // accept a MamlView on a secondary display only when its parent chain looks
        // like an obvious rear-screen container (never preview/settings screens).
        try {
            Display d = v.getDisplay();
            if (d != null && d.getDisplayId() != Display.DEFAULT_DISPLAY) return true;
        } catch (Throwable ignored) {}
        String s = chain.toString();
        if (s.contains("Preview") || s.contains("Setting")) return false;
        return s.contains("SubScreen") || s.contains("Subscreen") || s.contains("Rear")
                || s.contains("Cover") || s.contains("Watchface") || s.contains("Widget");
    }

    private static String viewIdName(View v) {
        try {
            if (v == null || v.getId() == View.NO_ID) return "";
            return v.getResources().getResourceEntryName(v.getId());
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static boolean isMainPanelLike(View v, Class<?> mainPanelCls) {
        if (v == null) return false;
        if (mainPanelCls != null && mainPanelCls.isInstance(v)) return true;
        if (v.getClass().getName().contains("MainPanel")) return true;
        String id = viewIdName(v);
        return "main_panel".equals(id);
    }

    private static RearGlTextureView createRearGlView(Context viewCtx, Context appCtx) {
        ensureReceivers(appCtx);
        syncConfigFromProvider(appCtx);
        initialConfigSynced = true;
        Live2dSceneRenderer renderer = new Live2dSceneRenderer(appCtx);
        RearGlTextureView glView = new RearGlTextureView(viewCtx, renderer);
        glView.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        return glView;
    }

    private static View findMainPanelAncestor(View v) {
        if (v == null) return null;
        android.view.ViewParent p = v.getParent();
        while (p instanceof View) {
            View pv = (View) p;
            if (isMainPanelLike(pv, null)) return pv;
            p = pv.getParent();
        }
        return null;
    }

    private static View findMainPanelDescendant(View root, Class<?> mainPanelCls, int[] visited) {
        if (root == null || visited[0] > 400) return null;
        visited[0]++;
        if (isMainPanelLike(root, mainPanelCls)) return root;
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View found = findMainPanelDescendant(vg.getChildAt(i), mainPanelCls, visited);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static ViewGroup resolveWidgetContainer(ViewGroup mp) {
        if (mp == null) return null;
        Context ctx = mp.getContext();
        String pkg = ctx != null ? ctx.getPackageName() : HOST_PKG;
        String[] idNames = {"subscreen_widget_parent", "widget_parent", "main_panel_content",
                "widget_container", "main_panel"};
        for (String name : idNames) {
            try {
                int id = mp.getResources().getIdentifier(name, "id", pkg);
                if (id == 0) continue;
                View found = mp.findViewById(id);
                if (found instanceof ViewGroup && found != mp) return (ViewGroup) found;
            } catch (Throwable ignored) {}
        }
        // Layout id changed: use the largest FrameLayout-like child of MainPanel.
        ViewGroup best = null;
        long bestArea = -1;
        for (int i = 0; i < mp.getChildCount(); i++) {
            View c = mp.getChildAt(i);
            if (!(c instanceof ViewGroup)) continue;
            ViewGroup vg = (ViewGroup) c;
            long area = (long) Math.max(1, vg.getWidth()) * Math.max(1, vg.getHeight());
            if (area > bestArea) {
                bestArea = area;
                best = vg;
            }
        }
        return best != null ? best : mp;
    }

    private static String describeWidgetList(List<?> list) {
        if (list == null) return "null";
        StringBuilder sb = new StringBuilder("count=").append(list.size());
        int limit = Math.min(list.size(), 8);
        for (int i = 0; i < limit; i++) {
            Object item = list.get(i);
            if (item == null) {
                sb.append(" [").append(i).append("]=null");
                continue;
            }
            sb.append(" [").append(i).append("]").append(item.getClass().getSimpleName());
            String type = readFieldString(item, "f6827b", "b", "type");
            String id = readFieldString(item, "f6826a", "a", "id");
            String path = readFieldString(item, "f6830f", "f", "path");
            if (type != null) sb.append(" type=").append(type);
            if (id != null) sb.append(" id=").append(id);
            if (path != null) sb.append(" path=").append(path);
        }
        if (list.size() > limit) sb.append(" ...");
        return sb.toString();
    }

    private static String readFieldString(Object obj, String... names) {
        if (obj == null) return null;
        for (String name : names) {
            try {
                Object v = XposedHelpers.getObjectField(obj, name);
                if (v != null) return String.valueOf(v);
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static String describeDisplay(Context ctx) {
        if (ctx == null) return "ctx=null";
        try {
            if (ctx instanceof android.app.Activity) {
                Display d = ((android.app.Activity) ctx).getDisplay();
                if (d != null) {
                    return "activityDisplay=" + d.getDisplayId()
                            + " mode=" + d.getMode().getPhysicalWidth()
                            + "x" + d.getMode().getPhysicalHeight();
                }
            }
        } catch (Throwable ignored) {}
        try {
            android.util.DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
            return "metrics=" + dm.widthPixels + "x" + dm.heightPixels;
        } catch (Throwable ignored) {}
        return "unknown";
    }

    private static void scheduleMainPanelFallback(final ViewGroup mp, final Class<?> mainPanelCls,
            final int attempt) {
        if (mp == null) return;
        long delay = attempt == 0 ? 1500L : 500L;
        mp.postDelayed(() -> {
            try {
                if (isModuleDisabled(mp.getContext())) return;
                if (!mp.isAttachedToWindow()) {
                    if (attempt < 12) scheduleMainPanelFallback(mp, mainPanelCls, attempt + 1);
                    return;
                }
                if (!mainPanelCls.equals(mp.getClass())) return;
                if (NATIVE_VIEWS.containsKey(mp) || hasRearGlChild(mp)) return;
                ViewGroup container = resolveWidgetContainer(mp);
                if (container == null) container = mp;
                Context ctx = container.getContext();
                if (ctx == null) return;
                Context appCtx = ctx.getApplicationContext() != null
                        ? ctx.getApplicationContext() : ctx;
                RearGlTextureView glView = createRearGlView(ctx, appCtx);
                NATIVE_VIEWS.put(mp, glView);
                container.addView(glView);
                glView.bringToFront();
                String info = "container=" + container.getClass().getName()
                        + " size=" + container.getWidth() + "x" + container.getHeight()
                        + " display=" + describeDisplay(ctx)
                        + " visible=" + (mp.getVisibility() == View.VISIBLE);
                XposedBridge.log("RearNative: MainPanel fallback attached " + info);
                HostDiagnostics.put("mainPanel.lastFallback", info);
                HostDiagnostics.event("mainPanel.fallback", info);
                HostDiagnostics.report(appCtx);
                reportHostStatus(appCtx, "mode=" + DisplayStateHub.getEffectiveMode().name()
                        + " host=mainPanelFallback");
            } catch (Throwable t) {
                XposedBridge.log("RearNative: MainPanel fallback failed: " + t);
                HostDiagnostics.event("mainPanel.fallback.failed", String.valueOf(t));
                HostDiagnostics.report(mp.getContext());
            }
        }, delay);
    }

    private static void releaseMainPanelFallback(View mp) {
        if (mp == null) return;
        RearGlTextureView v = NATIVE_VIEWS.remove(mp);
        if (v == null) return;
        try {
            HostDiagnostics.event("mainPanel.fallback.released", "view=" + v);
            HostDiagnostics.report(v.getContext());
        } catch (Throwable ignored) {}
        v.release();
        new Handler(Looper.getMainLooper()).post(() -> {
            if (v.getParent() instanceof ViewGroup) {
                ((ViewGroup) v.getParent()).removeView(v);
            }
        });
        synchronized (FALLBACK_LINKED_MAML) {
            Iterator<Map.Entry<Object, Object>> it = FALLBACK_LINKED_MAML.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<Object, Object> e = it.next();
                if (e.getValue() != mp) continue;
                it.remove();
                final Object mamlObj = e.getKey();
                if (mamlObj instanceof View) {
                    final View mv = (View) mamlObj;
                    new Handler(Looper.getMainLooper()).post(() -> {
                        if (mv.getVisibility() == View.INVISIBLE) mv.setVisibility(View.VISIBLE);
                    });
                }
            }
        }
    }

    private static void takeoverMamlView(final ViewGroup mamlView) {
        try {
            if (!mamlView.isAttachedToWindow()) return;
            Context ctx0 = mamlView.getContext();
            if (isModuleDisabled(ctx0)) {
                if (mamlView.getVisibility() == View.INVISIBLE) mamlView.setVisibility(View.VISIBLE);
                HostDiagnostics.event("maml.stock", "display=" + describeDisplay(ctx0)
                        + " parents=[" + parentChain(mamlView) + "]");
                HostDiagnostics.report(ctx0);
                return;
            }
            if (hasRearGlChild(mamlView)) return;
            if (NATIVE_VIEWS.containsKey(mamlView)) return;
            View mainPanelAncestor = findMainPanelAncestor(mamlView);
            if (mainPanelAncestor instanceof ViewGroup
                    && NATIVE_VIEWS.containsKey(mainPanelAncestor)) {
                RearGlTextureView fallback = NATIVE_VIEWS.get(mainPanelAncestor);
                if (fallback != null && !fallback.isReleased()) {
                    FALLBACK_LINKED_MAML.put(mamlView, mainPanelAncestor);
                    mamlView.setVisibility(View.INVISIBLE);
                    if (fallback.getParent() instanceof ViewGroup) fallback.bringToFront();
                    HostDiagnostics.event("maml.attach.reuseFallback",
                            "mainPanel=" + mainPanelAncestor.getClass().getName()
                                    + " display=" + describeDisplay(mamlView.getContext())
                                    + " parents=[" + parentChain(mamlView) + "]");
                    HostDiagnostics.report(mamlView.getContext());
                    return;
                }
            }
            android.view.ViewParent parent = mamlView.getParent();
            if (!(parent instanceof ViewGroup)) return;
            ViewGroup hostContainer = (ViewGroup) parent;
            // The host switches rear widgets by adding the next MamlView
            // before removing the old one from the same container. The old
            // takeover still has its GL child at that moment, so do not skip
            // this MamlView: attach its own view and let the old detach clean up.
            Context ctx = hostContainer.getContext();
            if (ctx == null) return;
            Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
            RearGlTextureView glView = createRearGlView(ctx, appCtx);
            glView.setTag(mamlView.getVisibility());
            NATIVE_VIEWS.put(mamlView, glView);
            hostContainer.addView(glView);
            glView.bringToFront();
            mamlView.setVisibility(View.INVISIBLE);
            XposedBridge.log("RearNative: universal MamlView takeover attached to "
                    + hostContainer.getClass().getSimpleName()
                    + " (" + hostContainer.getWidth() + "x" + hostContainer.getHeight() + ")");
            String chain = parentChain(mamlView);
            android.view.Display dv = mamlView.getDisplay();
            int displayId = dv != null ? dv.getDisplayId() : -1;
            HostDiagnostics.put("maml.lastTakeover",
                    "container=" + hostContainer.getClass().getName()
                            + " size=" + hostContainer.getWidth() + "x" + hostContainer.getHeight()
                            + " display=" + displayId
                            + " parents=[" + chain + "]");
            HostDiagnostics.event("maml.takeover",
                    "container=" + hostContainer.getClass().getName()
                            + " size=" + hostContainer.getWidth() + "x" + hostContainer.getHeight()
                            + " display=" + displayId
                            + " parents=[" + chain + "]");
            HostDiagnostics.report(appCtx);
            reportHostStatus(appCtx, "mode="
                    + DisplayStateHub.getEffectiveMode().name() + " host=mounted");
        } catch (Throwable t) {
            XposedBridge.log("RearNative: MamlView takeover failed: " + t);
            HostDiagnostics.event("maml.takeover.failed", String.valueOf(t));
            HostDiagnostics.report(mamlView.getContext());
        }
    }

    private static void applyModuleToggle(boolean disabled, Context context) {
        try {
            if (disabled) {
                releaseAllNativeViews();
                XposedBridge.log("RearNative: module disabled -> released native views, stock wallpaper restored");
                HostDiagnostics.put("module.state", "disabled:stock-wallpaper");
                HostDiagnostics.event("module", "disabled -> stock wallpaper");
            } else {
                XposedBridge.log("RearNative: module enabled -> re-taking over tracked MamlViews");
                HostDiagnostics.put("module.state", "enabled");
                HostDiagnostics.event("module", "enabled -> custom wallpaper");
                retakeoverTrackedMamlViews();
            }
            HostDiagnostics.report(context);
            if (context != null) {
                reportHostStatus(context, "mode=" + DisplayStateHub.getEffectiveMode().name()
                        + " module=" + (disabled ? "disabled" : "enabled"));
            }
        } catch (Throwable t) {
            XposedBridge.log("RearNative: module toggle failed: " + t);
            HostDiagnostics.event("module.toggle.failed", String.valueOf(t));
        }
    }

    private static void releaseAllNativeViews() {
        List<Map.Entry<Object, RearGlTextureView>> snapshot;
        synchronized (NATIVE_VIEWS) {
            snapshot = new ArrayList<>(NATIVE_VIEWS.entrySet());
        }
        for (Map.Entry<Object, RearGlTextureView> e : snapshot) {
            Object key = e.getKey();
            RearGlTextureView v = e.getValue();
            try {
                if (key instanceof View) {
                    View kv = (View) key;
                    if (isMainPanelLike(kv, null)) {
                        releaseMainPanelFallback(kv);
                        continue;
                    }
                    NATIVE_VIEWS.remove(key);
                    if (v != null) {
                        v.release();
                        if (v.getParent() instanceof ViewGroup) {
                            ((ViewGroup) v.getParent()).removeView(v);
                        }
                    }
                    if (kv.getVisibility() == View.INVISIBLE) {
                        Object tag = v != null ? v.getTag() : null;
                        kv.setVisibility(tag instanceof Integer ? (Integer) tag : View.VISIBLE);
                    }
                    TRACKED_MAML_VIEWS.add(kv);
                } else {
                    NATIVE_VIEWS.remove(key);
                    if (v != null) {
                        v.release();
                        if (v.getParent() instanceof ViewGroup) {
                            ((ViewGroup) v.getParent()).removeView(v);
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        synchronized (FALLBACK_LINKED_MAML) {
            for (Object mamlObj : new ArrayList<>(FALLBACK_LINKED_MAML.keySet())) {
                FALLBACK_LINKED_MAML.remove(mamlObj);
                if (mamlObj instanceof View) {
                    View mv = (View) mamlObj;
                    if (mv.getVisibility() == View.INVISIBLE) mv.setVisibility(View.VISIBLE);
                    TRACKED_MAML_VIEWS.add(mv);
                }
            }
        }
    }

    private static void retakeoverTrackedMamlViews() {
        List<View> views;
        synchronized (TRACKED_MAML_VIEWS) {
            views = new ArrayList<>(TRACKED_MAML_VIEWS);
        }
        int count = 0;
        for (View v : views) {
            try {
                if (!(v instanceof ViewGroup)) continue;
                ViewGroup vg = (ViewGroup) v;
                if (!vg.isAttachedToWindow()) continue;
                if (NATIVE_VIEWS.containsKey(vg) || hasRearGlChild(vg)) continue;
                takeoverMamlView(vg);
                if (++count >= 32) break;
            } catch (Throwable ignored) {}
        }
        XposedBridge.log("RearNative: re-takeover pass finished, tracked=" + views.size()
                + " attached=" + count);
    }

    private static Class<?> findLauncherClass(ClassLoader loader) {
        Class<?> exact = XposedHelpers.findClassIfExists(
                "com.xiaomi.subscreencenter.SubScreenLauncher", loader);
        if (exact != null) return exact;
        for (Class<?> candidate : HostClassFinder.loadMatching(loader, "Launcher")) {
            if (Activity.class.isAssignableFrom(candidate)
                    && candidate.getName().startsWith("com.xiaomi.subscreencenter.")) {
                return candidate;
            }
        }
        return null;
    }

    private static String findPanelFieldName(Object activity) {
        if (activity == null) return "?";
        View best = null;
        for (Class<?> c = activity.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                for (Field f : c.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                    if (!View.class.isAssignableFrom(f.getType())) continue;
                    f.setAccessible(true);
                    Object v = f.get(activity);
                    if (!(v instanceof View)) continue;
                    View view = (View) v;
                    if (isMainPanelLike(view, null)) return f.getName() + ":" + view.getClass().getSimpleName();
                    if (view.getClass().getSimpleName().contains("Panel")) best = view;
                }
            } catch (Throwable ignored) {}
        }
        return best != null ? best.getClass().getSimpleName() : "null";
    }

    private static void hookHostLifecycleDiagnostics(XC_LoadPackage.LoadPackageParam lp) {
        StringBuilder status = new StringBuilder();
        try {
            Class<?> mainPanel = findMainPanelClass(lp.classLoader);
            if (mainPanel == null) {
                HostDiagnostics.put("hook.mainPanel", "missing");
                status.append("mainPanel=missing; ");
            } else {
                XposedBridge.hookAllConstructors(mainPanel, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            Object obj = param.thisObject;
                            if (!(obj instanceof ViewGroup)) return;
                            final ViewGroup mp = (ViewGroup) obj;
                            Context ctx = mp.getContext();
                            HostDiagnostics.event("mainPanel.ctor", "class=" + mp.getClass().getName()
                                    + " display=" + describeDisplay(ctx));
                            HostDiagnostics.report(ctx);
                            discoverGestureRunnables(mp, mainPanel);
                            scheduleMainPanelFallback(mp, mainPanel, 0);
                        } catch (Throwable t) {
                            HostDiagnostics.event("mainPanel.ctor.err", String.valueOf(t));
                        }
                    }
                });
                final XC_MethodHook widgetsHook = new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            List<?> widgets = param.args.length > 1 && param.args[1] instanceof List
                                    ? (List<?>) param.args[1] : null;
                            Context ctx = param.thisObject instanceof View
                                    ? ((View) param.thisObject).getContext() : null;
                            String info = "method=" + param.method.getName()
                                    + " source=" + param.args[0] + " " + describeWidgetList(widgets);
                            HostDiagnostics.put("mainPanel.lastWidgets", info);
                            HostDiagnostics.event("mainPanel.widgets", info);
                            HostDiagnostics.report(ctx);
                        } catch (Throwable t) {
                            HostDiagnostics.event("mainPanel.widgets.err", String.valueOf(t));
                        }
                    }
                };
                // Method name is obfuscated per release; match by signature (int, List).
                int hookedWidgetMethods = 0;
                for (Method m : mainPanel.getDeclaredMethods()) {
                    Class<?>[] ps = m.getParameterTypes();
                    if (ps.length == 2 && ps[0] == int.class && List.class.isAssignableFrom(ps[1])) {
                        try {
                            XposedBridge.hookMethod(m, widgetsHook);
                            hookedWidgetMethods++;
                        } catch (Throwable ignored) {}
                    }
                }
                hookOptionalMethod(mainPanel, "onAttachedToWindow", new Class<?>[0], new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            if (!(param.thisObject instanceof ViewGroup)) return;
                            ViewGroup mp = (ViewGroup) param.thisObject;
                            Context ctx = mp.getContext();
                            HostDiagnostics.event("mainPanel.attach", "class=" + mp.getClass().getName()
                                    + " size=" + mp.getWidth() + "x" + mp.getHeight()
                                    + " display=" + describeDisplay(ctx));
                            HostDiagnostics.report(ctx);
                            discoverGestureRunnables(mp, mainPanel);
                            scheduleMainPanelFallback(mp, mainPanel, 0);
                        } catch (Throwable ignored) {}
                    }
                });
                HostDiagnostics.put("hook.mainPanel", "ok:" + mainPanel.getName()
                        + " widgets=" + hookedWidgetMethods);
                status.append("mainPanel=ok;").append(hookedWidgetMethods).append("; ");
            }
        } catch (Throwable t) {
            HostDiagnostics.put("hook.mainPanel", "failed: " + t);
            HostDiagnostics.event("mainPanel.hook.failed", String.valueOf(t));
            status.append("mainPanel=failed; ");
        }

        try {
            Class<?> widgetFactory = XposedHelpers.findClassIfExists("q2.k", lp.classLoader);
            if (widgetFactory != null) {
                java.lang.reflect.Method create = null;
                try {
                    create = widgetFactory.getDeclaredMethod("r", Context.class);
                } catch (NoSuchMethodException ignored) {}
                if (create != null) {
                    XposedBridge.hookMethod(create, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                View result = param.getResult() instanceof View
                                        ? (View) param.getResult() : null;
                                Context ctx = param.args[0] instanceof Context
                                        ? (Context) param.args[0] : null;
                                HostDiagnostics.event("widget.create", "result="
                                        + (result != null ? result.getClass().getName() : "null"));
                                HostDiagnostics.report(ctx);
                            } catch (Throwable ignored) {}
                        }
                    });
                    HostDiagnostics.put("hook.widgetFactory", "ok:q2.k.r");
                    status.append("widgetFactory=ok; ");
                } else {
                    HostDiagnostics.put("hook.widgetFactory", "no-r:q2.k");
                }
            } else {
                HostDiagnostics.put("hook.widgetFactory", "missing:q2.k");
            }
        } catch (Throwable t) {
            HostDiagnostics.put("hook.widgetFactory", "failed: " + t);
        }

        try {
            Class<?> launcher = findLauncherClass(lp.classLoader);
            if (launcher == null) {
                HostDiagnostics.put("hook.launcher", "missing");
            } else {
                hookOptionalMethod(launcher, "onCreate", new Class<?>[]{Bundle.class}, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            Context ctx = param.thisObject instanceof Context
                                    ? (Context) param.thisObject : null;
                            String panel = "?";
                            String mainPanel = "?";
                            try {
                                Object z = XposedHelpers.getObjectField(param.thisObject, "f5752z");
                                panel = z != null ? z.getClass().getSimpleName() : "null";
                            } catch (Throwable ignored) {}
                            try {
                                Object w = XposedHelpers.getObjectField(param.thisObject, "f5749w");
                                mainPanel = w != null ? w.getClass().getSimpleName() : "null";
                            } catch (Throwable ignored) {}
                            if ("?".equals(mainPanel) || "null".equals(mainPanel)) {
                                mainPanel = findPanelFieldName(param.thisObject);
                            }
                            String info = "class=" + param.thisObject.getClass().getName()
                                    + " display=" + describeDisplay(ctx)
                                    + " launcherPanel=" + panel + " mainPanel=" + mainPanel;
                            HostDiagnostics.put("launcher.lastCreate", info);
                            HostDiagnostics.event("launcher.onCreate", info);
                            HostDiagnostics.report(ctx);
                        } catch (Throwable t) {
                            HostDiagnostics.event("launcher.onCreate.err", String.valueOf(t));
                        }
                    }
                });
                XC_MethodHook lifecycle = new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            Context ctx = param.thisObject instanceof Context
                                    ? (Context) param.thisObject : null;
                            HostDiagnostics.event("launcher.lifecycle",
                                    param.method.getName() + " display=" + describeDisplay(ctx));
                            HostDiagnostics.report(ctx);
                        } catch (Throwable ignored) {}
                    }
                };
                hookOptionalMethod(launcher, "onResume", new Class<?>[0], lifecycle);
                hookOptionalMethod(launcher, "onPause", new Class<?>[0], lifecycle);
                hookOptionalMethod(launcher, "onDestroy", new Class<?>[0], new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        try {
                            Context ctx = param.thisObject instanceof Context
                                    ? (Context) param.thisObject : null;
                            HostDiagnostics.event("launcher.lifecycle",
                                    "onDestroy display=" + describeDisplay(ctx));
                            HostDiagnostics.report(ctx);
                            Object w = null;
                            try {
                                w = XposedHelpers.getObjectField(param.thisObject, "f5749w");
                            } catch (Throwable ignored) {}
                            if (w instanceof View) releaseMainPanelFallback((View) w);
                            releaseAllFallbacksForActivity(param.thisObject);
                        } catch (Throwable ignored) {}
                    }
                });
                HostDiagnostics.put("hook.launcher", "ok:" + launcher.getName());
                status.append("launcher=ok; ");
            }
        } catch (Throwable t) {
            HostDiagnostics.put("hook.launcher", "failed: " + t);
            status.append("launcher=failed; ");
        }
        HostDiagnostics.put("hook.hostLifecycle", status.toString().trim());
        HostDiagnostics.event("host.lifecycle.hooked", status.toString().trim());
    }

    private static void releaseAllFallbacksForActivity(Object activity) {
        if (activity == null) return;
        RearGlTextureView direct = NATIVE_VIEWS.remove(activity);
        if (direct != null) {
            direct.release();
            try {
                if (direct.getParent() instanceof ViewGroup) {
                    ((ViewGroup) direct.getParent()).removeView(direct);
                }
            } catch (Throwable ignored) {}
        }
        for (Class<?> c = activity.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                for (Field f : c.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                    if (!View.class.isAssignableFrom(f.getType())) continue;
                    f.setAccessible(true);
                    Object v = f.get(activity);
                    if (v instanceof View && NATIVE_VIEWS.containsKey(v)) {
                        releaseMainPanelFallback((View) v);
                    }
                }
            } catch (Throwable ignored) {}
        }
    }

    private static boolean isRearHostActivity(Activity a) {
        if (a == null) return false;
        String cn = a.getClass().getName();
        if (cn.contains("Guide") || cn.contains("Setting") || cn.contains("Preview")) return false;
        try {
            Display d = a.getDisplay();
            if (d != null && d.getDisplayId() != Display.DEFAULT_DISPLAY) return true;
        } catch (Throwable ignored) {}
        return cn.contains("SubScreen") || cn.contains("Subscreen") || cn.contains("Launcher");
    }

    private static void attachGenericFallback(final Activity activity, final ViewGroup container,
            final String source, final int attempt) {
        if (activity == null || container == null) return;
        if (attempt > 3) return;
        if (isModuleDisabled(activity)) return;
        if (NATIVE_VIEWS.containsKey(activity) || hasRearGlChild(container)) return;
        try {
            Context ctx = container.getContext();
            if (ctx == null) return;
            Context appCtx = ctx.getApplicationContext() != null
                    ? ctx.getApplicationContext() : ctx;
            RearGlTextureView glView = createRearGlView(ctx, appCtx);
            NATIVE_VIEWS.put(activity, glView);
            container.addView(glView);
            glView.bringToFront();
            String info = "source=" + source + " activity=" + activity.getClass().getName()
                    + " container=" + container.getClass().getName()
                    + " size=" + container.getWidth() + "x" + container.getHeight()
                    + " display=" + describeDisplay(ctx);
            XposedBridge.log("RearNative: generic window fallback attached " + info);
            HostDiagnostics.put("window.lastFallback", info);
            HostDiagnostics.event("window.fallback", info);
            HostDiagnostics.report(appCtx);
            reportHostStatus(appCtx, "mode=" + DisplayStateHub.getEffectiveMode().name()
                    + " host=windowFallback");
        } catch (Throwable t) {
            HostDiagnostics.event("window.fallback.failed", String.valueOf(t));
            HostDiagnostics.report(activity);
        }
    }

    private static void scheduleWindowFallback(final Activity activity, final int attempt) {
        if (activity == null) return;
        long delay = attempt == 0 ? 1800L : 600L;
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            try {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (isModuleDisabled(activity)) return;
                if (NATIVE_VIEWS.containsKey(activity)) return;
                View decor = activity.getWindow() != null ? activity.getWindow().getDecorView() : null;
                if (decor == null) {
                    if (attempt < 15) scheduleWindowFallback(activity, attempt + 1);
                    return;
                }
                if (decor instanceof ViewGroup && hasRearGlChild((ViewGroup) decor)) return;
                Class<?> mpCls = findMainPanelClass(activity.getClassLoader());
                View mp = findMainPanelDescendant(decor, mpCls, new int[]{0});
                if (mp != null) {
                    // MainPanel fallback owns this screen; wait for it, then attach
                    // to the widget container ourselves if it never showed up.
                    if (attempt < 10) {
                        scheduleWindowFallback(activity, attempt + 1);
                    } else if (!NATIVE_VIEWS.containsKey(mp)
                            && !(mp instanceof ViewGroup && hasRearGlChild((ViewGroup) mp))
                            && mp instanceof ViewGroup) {
                        attachGenericFallback(activity, resolveWidgetContainer((ViewGroup) mp),
                                "mainPanelLate", 0);
                    }
                    return;
                }
                View content = activity.findViewById(android.R.id.content);
                ViewGroup container = content instanceof ViewGroup
                        ? (ViewGroup) content
                        : (decor instanceof ViewGroup ? (ViewGroup) decor : null);
                if (container == null) return;
                attachGenericFallback(activity, container, "windowRoot", 0);
            } catch (Throwable t) {
                HostDiagnostics.event("window.fallback.failed", String.valueOf(t));
                HostDiagnostics.report(activity);
            }
        }, delay);
    }

    private static void hookActivityGenericFallback(XC_LoadPackage.LoadPackageParam lp) {
        try {
            Class<?> activityCls = XposedHelpers.findClass("android.app.Activity", lp.classLoader);
            XposedHelpers.findAndHookMethod(activityCls, "onCreate", Bundle.class, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (!(param.thisObject instanceof Activity)) return;
                        Activity a = (Activity) param.thisObject;
                        if (!isRearHostActivity(a)) return;
                        HostDiagnostics.event("activity.onCreate", "class=" + a.getClass().getName()
                                + " display=" + describeDisplay(a));
                        HostDiagnostics.report(a);
                        scheduleWindowFallback(a, 0);
                    } catch (Throwable ignored) {}
                }
            });
            XposedHelpers.findAndHookMethod(activityCls, "onDestroy", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        if (!(param.thisObject instanceof Activity)) return;
                        Activity a = (Activity) param.thisObject;
                        if (!isRearHostActivity(a)) return;
                        releaseAllFallbacksForActivity(a);
                    } catch (Throwable ignored) {}
                }
            });
            HostDiagnostics.put("hook.activityGeneric", "ok");
        } catch (Throwable t) {
            HostDiagnostics.put("hook.activityGeneric", "failed: " + t);
        }
    }

    private static void logSkippedMamlChain(String processName, View mamlView) {
        try {
            if (LOGGED_SKIPPED_CHAINS.size() >= 32) return;
            StringBuilder chain = new StringBuilder();
            android.view.ViewParent p = mamlView.getParent();
            while (p instanceof View) {
                View pv = (View) p;
                if (chain.length() > 0) chain.append(" -> ");
                chain.append(pv.getClass().getName());
                p = pv.getParent();
            }
            android.view.Display d = mamlView.getDisplay();
            int displayId = d != null ? d.getDisplayId() : -1;
            String key = processName + "|" + displayId + "|" + chain;
            if (!LOGGED_SKIPPED_CHAINS.add(key)) return;
            XposedBridge.log("RearNative: skipped MamlView on process=" + processName
                    + " display=" + displayId
                    + " size=" + mamlView.getWidth() + "x" + mamlView.getHeight()
                    + " parents=[" + chain + "]");
            HostDiagnostics.event("maml.skip", "display=" + displayId
                    + " size=" + mamlView.getWidth() + "x" + mamlView.getHeight()
                    + " parents=[" + chain + "]");
            HostDiagnostics.put("maml.lastSkipped", "display=" + displayId
                    + " parents=[" + chain + "]");
            HostDiagnostics.report(mamlView.getContext());
        } catch (Throwable ignored) {}
    }

    private static void hookMamlView(XC_LoadPackage.LoadPackageParam lp) {
        try {
            Class<?> mamlCls = XposedHelpers.findClass("com.miui.maml.component.MamlView", lp.classLoader);
            try {
                XposedBridge.hookAllConstructors(mamlCls, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            Object obj = param.thisObject;
                            if (!(obj instanceof View)) return;
                            Class<?> c = obj.getClass();
                            if (!LOGGED_MAML_CLASSES.add(c)) return;
                            Context ctx = ((View) obj).getContext();
                            HostDiagnostics.event("maml.create", "class=" + c.getName()
                                    + " display=" + describeDisplay(ctx));
                            HostDiagnostics.report(ctx);
                        } catch (Throwable ignored) {}
                    }
                });
            } catch (Throwable ignored) {}
            XposedHelpers.findAndHookMethod(mamlCls, "onAttachedToWindow", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (!(param.thisObject instanceof ViewGroup)) return;
                        final ViewGroup mamlView = (ViewGroup) param.thisObject;
                        try {
                            int attachDisplayId = -1;
                            try {
                                Display d0 = mamlView.getDisplay();
                                if (d0 != null) attachDisplayId = d0.getDisplayId();
                            } catch (Throwable ignored) {}
                            HostDiagnostics.event("maml.attach", "class=" + mamlView.getClass().getName()
                                    + " display=" + attachDisplayId
                                    + " size=" + mamlView.getWidth() + "x" + mamlView.getHeight()
                                    + " parents=[" + parentChain(mamlView) + "]");
                            HostDiagnostics.report(mamlView.getContext());
                        } catch (Throwable ignored) {}
                        if (!isMainWatchfaceMamlView(mamlView)) {
                            logSkippedMamlChain(lp.processName, mamlView);
                            return;
                        }
                        TRACKED_MAML_VIEWS.add(mamlView);
                        mamlView.post(() -> takeoverMamlView(mamlView));
                    } catch (Throwable t) {
                        XposedBridge.log("RearNative: MamlView onAttachedToWindow hook error: " + t);
                    }
                }
            });

            XposedHelpers.findAndHookMethod(mamlCls, "onDetachedFromWindow", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        Object linkedMainPanel = FALLBACK_LINKED_MAML.remove(param.thisObject);
                        if (linkedMainPanel != null) {
                            final View mv = (View) param.thisObject;
                            new Handler(Looper.getMainLooper()).post(() -> {
                                if (mv.getVisibility() == View.INVISIBLE) mv.setVisibility(View.VISIBLE);
                            });
                            HostDiagnostics.event("maml.detached.linked", "mainPanel="
                                    + linkedMainPanel.getClass().getName());
                            HostDiagnostics.report(mv.getContext());
                        }
                        RearGlTextureView v = NATIVE_VIEWS.remove(param.thisObject);
                        if (v != null) {
                            v.release();
                            View mamlView = (View) param.thisObject;
                            // The host may be dispatching detach over the container's children.
                            new Handler(Looper.getMainLooper()).post(() -> {
                                if (v.getParent() instanceof ViewGroup) {
                                    ((ViewGroup) v.getParent()).removeView(v);
                                }
                                if (!NATIVE_VIEWS.containsKey(mamlView)
                                        && Integer.valueOf(View.VISIBLE).equals(v.getTag())
                                        && mamlView.getVisibility() == View.INVISIBLE) {
                                    mamlView.setVisibility(View.VISIBLE);
                                }
                            });
                            XposedBridge.log("RearNative: released MamlView RearGlTextureView");
                            HostDiagnostics.event("maml.detached", "view=" + v);
                            HostDiagnostics.report(v.getContext());
                        }
                    } catch (Throwable t) {
                        XposedBridge.log("RearNative: MamlView onDetachedFromWindow error: " + t);
                    }
                }
            });
            XposedBridge.log("RearNative: hooked MamlView universal takeover");
            HostDiagnostics.put("hook.mamlView", "ok");
            HostDiagnostics.event("hook", "MamlView=ok");
        } catch (Throwable t) {
            XposedBridge.log("RearNative: MamlView hook skipped: " + t);
            HostDiagnostics.put("hook.mamlView", "failed: " + t);
            HostDiagnostics.event("hook", "MamlView=failed: " + t);
        }
    }

    private static void handleDreamingStarted(Object service) {
        try {
            DisplayStateHub.setDozeDreaming(true);
            if (!DisplayStateHub.getConfig().disableModule) {
                cancelDozeAutoOffAlarm(service);
            }
            XposedBridge.log("RearNative: DozeService onDreamingStarted -> mode=" + DisplayStateHub.getEffectiveMode());
            HostDiagnostics.event("doze", "onDreamingStarted mode=" + DisplayStateHub.getEffectiveMode());
            Context dc = service instanceof Context ? (Context) service : null;
            HostDiagnostics.report(dc);
            reportHostStatus(dc, "mode=" + DisplayStateHub.getEffectiveMode().name() + " source=doze");
        } catch (Throwable t) {
            XposedBridge.log("RearNative: onDreamingStarted hook error: " + t);
        }
    }

    private static void handleDreamingStopped(Object service) {
        try {
            DisplayStateHub.setDozeDreaming(false);
            XposedBridge.log("RearNative: DozeService onDreamingStopped -> mode=" + DisplayStateHub.getEffectiveMode());
            HostDiagnostics.event("doze", "onDreamingStopped mode=" + DisplayStateHub.getEffectiveMode());
            Context dc = service instanceof Context ? (Context) service : null;
            HostDiagnostics.report(dc);
            reportHostStatus(dc, "mode=" + DisplayStateHub.getEffectiveMode().name() + " source=doze");
        } catch (Throwable t) {
            XposedBridge.log("RearNative: onDreamingStopped hook error: " + t);
        }
    }

    private static void handleDozeDisplayState(Object service, int state) {
        try {
            DisplayStateHub.setDisplayState(state);
            XposedBridge.log("RearNative: DozeService displayState=" + state
                    + " mode=" + DisplayStateHub.getEffectiveMode());
            HostDiagnostics.put("doze.lastDisplayState", "state=" + state
                    + " mode=" + DisplayStateHub.getEffectiveMode());
            HostDiagnostics.event("doze", "displayState=" + state
                    + " mode=" + DisplayStateHub.getEffectiveMode());
            Context dc = service instanceof Context ? (Context) service : null;
            HostDiagnostics.report(dc);
            reportHostStatus(dc,
                    "mode=" + DisplayStateHub.getEffectiveMode().name()
                            + " displayState=" + state + " source=doze");
        } catch (Throwable t) {
            XposedBridge.log("RearNative: setDozeScreenState hook error: " + t);
        }
    }

    private static boolean hookOptionalMethodBool(Class<?> cls, String name, Class<?>[] params,
            XC_MethodHook hook) {
        try {
            Object[] args = new Object[params.length + 1];
            System.arraycopy(params, 0, args, 0, params.length);
            args[params.length] = hook;
            XposedHelpers.findAndHookMethod(cls, name, args);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean hookBaseDreamMethod(String baseClassName, ClassLoader loader,
            String name, Class<?>[] params, XC_MethodHook hook) {
        try {
            Class<?> base = XposedHelpers.findClassIfExists(baseClassName, loader);
            if (base == null) return false;
            if (params == null || params.length == 0) {
                return hookOptionalMethodBool(base, name, new Class<?>[0], hook);
            }
            Method found = null;
            for (Method m : base.getDeclaredMethods()) {
                if (!m.getName().equals(name)) continue;
                if (java.util.Arrays.equals(m.getParameterTypes(), params)) {
                    found = m;
                    break;
                }
            }
            if (found == null) return false;
            XposedBridge.hookMethod(found, hook);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void hookDozeService(XC_LoadPackage.LoadPackageParam lp) {
        try {
            java.util.List<Class<?>> services = new ArrayList<>();
            Class<?> exact = XposedHelpers.findClassIfExists(
                    "com.xiaomi.subscreencenter.doze.DozeService", lp.classLoader);
            if (exact != null) services.add(exact);
            if (services.isEmpty()) {
                for (Class<?> candidate : HostClassFinder.loadMatching(lp.classLoader, "DozeService")) {
                    if (!services.contains(candidate)) services.add(candidate);
                }
            }
            boolean started = false;
            boolean stopped = false;
            boolean state = false;
            boolean guard = false;
            for (Class<?> service : services) {
                if (!started) {
                    started = hookOptionalMethodBool(service, "onDreamingStarted", new Class<?>[0],
                            new XC_MethodHook() {
                                @Override
                                protected void afterHookedMethod(MethodHookParam param) {
                                    handleDreamingStarted(param.thisObject);
                                }
                            });
                }
                if (!stopped) {
                    stopped = hookOptionalMethodBool(service, "onDreamingStopped", new Class<?>[0],
                            new XC_MethodHook() {
                                @Override
                                protected void afterHookedMethod(MethodHookParam param) {
                                    handleDreamingStopped(param.thisObject);
                                }
                            });
                }
                if (!state) {
                    state = hookOptionalMethodBool(service, "setDozeScreenState", new Class<?>[]{int.class},
                            new XC_MethodHook() {
                                @Override
                                protected void afterHookedMethod(MethodHookParam param) {
                                    if (!param.hasThrowable() && param.args[0] instanceof Integer) {
                                        handleDozeDisplayState(param.thisObject, (Integer) param.args[0]);
                                    }
                                }
                            });
                }
                if (!guard) {
                    guard = hookOptionalMethodBool(service, "b", new Class<?>[]{boolean.class},
                            new XC_MethodHook() {
                                @Override
                                protected void afterHookedMethod(MethodHookParam param) {
                                    try {
                                        if (!param.hasThrowable() && Boolean.FALSE.equals(param.args[0])
                                                && !DisplayStateHub.getConfig().disableModule) {
                                            cancelDozeAutoOffAlarm(param.thisObject);
                                        }
                                    } catch (Throwable ignored) {}
                                }
                            });
                }
            }
            // Version-agnostic fallback: hook android.service.dreams.DreamService
            // itself if a future host renamed/obfuscated its DozeService class.
            String base = "android.service.dreams.DreamService";
            if (!started) {
                started = hookBaseDreamMethod(base, lp.classLoader, "onDreamingStarted",
                        new Class<?>[0], new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                handleDreamingStarted(param.thisObject);
                            }
                        });
            }
            if (!stopped) {
                stopped = hookBaseDreamMethod(base, lp.classLoader, "onDreamingStopped",
                        new Class<?>[0], new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                handleDreamingStopped(param.thisObject);
                            }
                        });
            }
            if (!state) {
                state = hookBaseDreamMethod(base, lp.classLoader, "setDozeScreenState",
                        new Class<?>[]{int.class}, new XC_MethodHook() {
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                if (!param.hasThrowable() && param.args[0] instanceof Integer) {
                                    handleDozeDisplayState(param.thisObject, (Integer) param.args[0]);
                                }
                            }
                        });
            }
            if (started || stopped || state) {
                String info = "ok" + (started ? " started" : "") + (stopped ? " stopped" : "")
                        + (state ? " state" : "") + (guard ? " guard" : "");
                XposedBridge.log("RearNative: DozeService hook installed " + info
                        + " classes=" + services);
                HostDiagnostics.put("hook.dozeService", info);
                HostDiagnostics.event("hook", "DozeService=" + info);
            } else {
                HostDiagnostics.put("hook.dozeService", "failed: no DozeService/DreamService method");
                HostDiagnostics.event("hook", "DozeService=failed");
            }
        } catch (Throwable t) {
            XposedBridge.log("RearNative: DozeService hook unavailable: " + t);
            HostDiagnostics.put("hook.dozeService", "failed: " + t);
            HostDiagnostics.event("hook", "DozeService=failed: " + t);
        }
    }

    private static boolean hasDeclaredMethod(Class<?> cls, String name, Class<?>... params) {
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(name)
                        && java.util.Arrays.equals(m.getParameterTypes(), params)) return true;
            }
        }
        return false;
    }

    private static void cancelDozeAutoOffAlarm(Object dozeService) {
        if (dozeService == null) return;
        try {
            Object alarm = HostClassFinder.getFieldValue(dozeService, "q");
            if (alarm == null) alarm = HostClassFinder.getFieldValue(dozeService, "f5768q");
            if (alarm == null) {
                // Field names are obfuscated per release. Find the auto-off alarm
                // wrapper by shape: cancel()/schedule(long,int), skipping the
                // low-light timer field named "j" in both known releases.
                outer:
                for (Class<?> c = dozeService.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                    for (Field f : c.getDeclaredFields()) {
                        if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                        if (f.getType().isPrimitive()) continue;
                        if ("j".equals(f.getName()) || "f5762j".equals(f.getName())) continue;
                        try {
                            f.setAccessible(true);
                            Object v = f.get(dozeService);
                            if (v == null) continue;
                            if (hasDeclaredMethod(v.getClass(), "a")
                                    && hasDeclaredMethod(v.getClass(), "b", long.class, int.class)) {
                                alarm = v;
                                break outer;
                            }
                        } catch (Throwable ignored) {}
                    }
                }
            }
            if (alarm != null) {
                try {
                    XposedHelpers.callMethod(alarm, "a");
                } catch (Throwable ignored) {
                    try {
                        XposedHelpers.callMethod(alarm, "cancel");
                    } catch (Throwable ignored2) {}
                }
            }
            boolean cleared = false;
            for (String name : new String[]{"s", "f5770s"}) {
                try {
                    XposedHelpers.setBooleanField(dozeService, name, false);
                    cleared = true;
                    break;
                } catch (Throwable ignored) {}
            }
            if (alarm != null || cleared) {
                XposedBridge.log("RearNative: cancelled DozeService auto-off alarm (keep rear on while main awake)");
            }
        } catch (Throwable ignored) {
            // Host version may differ; safely ignore.
        }
    }

    private static boolean hookOptionalMethod(Class<?> cls, String name, Class<?>[] params, XC_MethodHook hook) {
        return hookOptionalMethodBool(cls, name, params, hook);
    }
}
