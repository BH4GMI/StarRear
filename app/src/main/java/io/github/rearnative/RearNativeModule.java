package io.github.rearnative;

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
    private static final ExecutorService IPC_EXEC = Executors.newSingleThreadExecutor();
    private static volatile boolean receiverRegistered = false;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (!HOST_PKG.equals(lp.packageName) || !HOST_PKG.equals(lp.processName)) return;
        XposedBridge.log("RearNative: attaching to " + lp.processName);
        hookWebViewScreenElement(lp);
        hookDozeService(lp);
        hookDisableLongPressWallpaper();
    }

    private static void syncConfigFromProvider(Context context) {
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
                        if (intent == null) return;
                        String act = intent.getAction();
                        if (RearConfigProvider.ACTION_CONFIG_CHANGED.equals(act)) {
                            final Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
                            IPC_EXEC.execute(() -> syncConfigFromProvider(app));
                        } else if (RearConfigProvider.ACTION_BAKE_COMMAND.equals(act)) {
                            String cmd = intent.getStringExtra("cmd");
                            String charId = intent.getStringExtra("characterId");
                            int fps = intent.getIntExtra("sampleFps", DisplayStateHub.getConfig().bakeSampleFps);
                            PhysicsBaker.handleCommand(ctx, cmd, charId, fps);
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
                        } else if (Intent.ACTION_POWER_CONNECTED.equals(act)) {
                            if (DisplayStateHub.getConfig().chargingActionEnabled) {
                                DisplayStateHub.triggerEventAction();
                                XposedBridge.log("RearNative: charging easter-egg triggered");
                            }
                        }
                    }
                };
                IntentFilter filter = new IntentFilter();
                filter.addAction(RearConfigProvider.ACTION_CONFIG_CHANGED);
                filter.addAction(RearConfigProvider.ACTION_BAKE_COMMAND);
                filter.addAction(RearConfigProvider.ACTION_PREVIEW_SURFACE);
                filter.addAction(RearConfigProvider.ACTION_PREVIEW_TOUCH);
                filter.addAction(RearConfigProvider.ACTION_MUSIC_STATE);
                filter.addAction(Intent.ACTION_POWER_CONNECTED);
                appCtx.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
                receiverRegistered = true;
                XposedBridge.log("RearNative: config and bake receivers registered");
            } catch (Throwable t) {
                XposedBridge.log("RearNative: failed to register receivers: " + t);
            }
        }
    }

    private static void hookWebViewScreenElement(XC_LoadPackage.LoadPackageParam lp) {
        try {
            Class<?> webCls = XposedHelpers.findClass("com.miui.maml.elements.WebViewScreenElement", lp.classLoader);
            Class<?> holderCls = XposedHelpers.findClass("com.miui.maml.elements.ViewHolderScreenElement", lp.classLoader);

            XposedHelpers.findAndHookMethod(webCls, "ensureWebViewCreated", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    param.setResult(null);
                }
            });

            XposedHelpers.findAndHookMethod(webCls, "getView", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    Object element = param.thisObject;
                    RearGlTextureView existing = NATIVE_VIEWS.get(element);
                    if (existing != null) {
                        param.setResult(existing);
                        return;
                    }
                    Context ctx = (Context) XposedHelpers.getObjectField(element, "mWindowContext");
                    if (ctx == null) {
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
                }
            });

            hookOptionalMethod(webCls, "loadUrl", new Class<?>[]{String.class}, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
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
                    Object jsObj = param.args[0];
                    if (jsObj instanceof String) {
                        String js = (String) jsObj;
                        if (js.contains("petHostEnterAod")) {
                            DisplayStateHub.setHostAod(true);
                        } else if (js.contains("petHostExitAod")) {
                            DisplayStateHub.setHostAod(false);
                        }
                    }
                    param.setResult(null);
                }
            });

            hookOptionalMethod(webCls, "pauseWebView", new Class<?>[]{boolean.class}, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    boolean paused = Boolean.TRUE.equals(param.args[0]);
                    DisplayStateHub.setMamlPaused(paused);
                    param.setResult(null);
                }
            });

            hookOptionalMethod(webCls, "reload", new Class<?>[0], new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    param.setResult(null);
                }
            });

            hookOptionalMethod(webCls, "clearCache", new Class<?>[0], new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    param.setResult(null);
                }
            });

            hookOptionalMethod(webCls, "goBack", new Class<?>[0], new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    param.setResult(null);
                }
            });

            XposedHelpers.findAndHookMethod(holderCls, "finish", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!webCls.isInstance(param.thisObject)) return;
                    RearGlTextureView glView = NATIVE_VIEWS.remove(param.thisObject);
                    if (glView != null) {
                        glView.release();
                        XposedBridge.log("RearNative: released native GL TextureView");
                    }
                }
            });

            XposedBridge.log("RearNative: WebViewScreenElement hooks installed");
        } catch (Throwable t) {
            XposedBridge.log("RearNative: failed to hook WebViewScreenElement: " + t);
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

    private static void hookDozeService(XC_LoadPackage.LoadPackageParam lp) {
        try {
            Class<?> service = XposedHelpers.findClass("com.xiaomi.subscreencenter.doze.DozeService", lp.classLoader);
            XposedHelpers.findAndHookMethod(service, "onDreamingStarted", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    DisplayStateHub.setDozeDreaming(true);
                    cancelDozeAutoOffAlarm(param.thisObject);
                    XposedBridge.log("RearNative: DozeService onDreamingStarted -> mode=" + DisplayStateHub.getEffectiveMode());
                }
            });
            XposedHelpers.findAndHookMethod(service, "onDreamingStopped", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    DisplayStateHub.setDozeDreaming(false);
                    XposedBridge.log("RearNative: DozeService onDreamingStopped -> mode=" + DisplayStateHub.getEffectiveMode());
                }
            });
            XposedHelpers.findAndHookMethod(service, "setDozeScreenState", int.class, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (!param.hasThrowable() && param.args[0] instanceof Integer) {
                        int state = (Integer) param.args[0];
                        DisplayStateHub.setDisplayState(state);
                        XposedBridge.log("RearNative: DozeService displayState=" + state
                                + " mode=" + DisplayStateHub.getEffectiveMode());
                    }
                }
            });
            // Disable HyperOS 90s rear-screen auto-off timer when main screen is unlocked (Keyguard false)
            hookOptionalMethod(service, "b", new Class<?>[]{boolean.class}, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (!param.hasThrowable() && Boolean.FALSE.equals(param.args[0])) {
                        cancelDozeAutoOffAlarm(param.thisObject);
                    }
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
