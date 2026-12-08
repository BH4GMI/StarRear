package io.github.rearnative;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;

import com.live2d.sdk.cubism.core.ICubismLogger;
import com.live2d.sdk.cubism.framework.CubismDefaultParameterId;
import com.live2d.sdk.cubism.framework.CubismFramework;
import com.live2d.sdk.cubism.framework.CubismFrameworkConfig;
import com.live2d.sdk.cubism.framework.id.CubismIdManager;
import com.live2d.sdk.cubism.framework.model.CubismMoc;
import com.live2d.sdk.cubism.framework.model.CubismModel;
import com.live2d.sdk.cubism.framework.motion.CubismMotion;
import com.live2d.sdk.cubism.framework.motion.CubismMotionManager;
import com.live2d.sdk.cubism.framework.physics.CubismPhysics;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Background physics-to-motion offline baker running inside host process on a low-priority thread.
 * Uses isolated temporary CubismMoc/CubismModel instances per character so the GL thread is never blocked.
 */
public final class PhysicsBaker {
    private static final String TAG = "RearNativeBaker";

    public static final String CMD_BAKE_ONE = "bake_one";
    public static final String CMD_BAKE_ALL = "bake_all";
    public static final String CMD_DELETE_ONE = "delete_one";
    public static final String CMD_DELETE_ALL = "delete_all";
    public static final String CMD_CANCEL = "cancel";

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "RearNativeBaker");
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        }
    });

    private static volatile boolean cancelRequested = false;
    private static volatile boolean running = false;

    private PhysicsBaker() {}

    public static void handleCommand(
            final Context context,
            final String command,
            final String characterId,
            final int sampleFps) {
        if (context == null || command == null) return;
        final Context appCtx = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;

        if (CMD_CANCEL.equals(command)) {
            cancelRequested = true;
            Log.i(TAG, "Cancel requested");
            return;
        }

        final int safeFps = normalizeFps(sampleFps);
        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                if (CMD_BAKE_ONE.equals(command)) {
                    runBakeList(appCtx, Collections.singletonList(characterId), safeFps);
                } else if (CMD_BAKE_ALL.equals(command)) {
                    List<CharacterPack.Summary> list = CharacterPack.listAvailable(appCtx);
                    List<String> ids = new ArrayList<>();
                    for (CharacterPack.Summary s : list) {
                        if (s.hasPhysics) ids.add(s.id);
                    }
                    runBakeList(appCtx, ids, safeFps);
                } else if (CMD_DELETE_ONE.equals(command)) {
                    deleteOneInternal(appCtx, characterId);
                } else if (CMD_DELETE_ALL.equals(command)) {
                    deleteAllInternal(appCtx);
                }
            }
        });
    }

    private static int normalizeFps(int fps) {
        if (fps <= 10) return 10;
        if (fps <= 20) return 15;
        return 30;
    }

    private static void runBakeList(Context ctx, List<String> charIds, int sampleFps) {
        cancelRequested = false;
        running = true;
        long startAllMs = System.currentTimeMillis();
        String lastErr = "";
        int bakedChars = 0;

        try {
            ensureFrameworkStarted(ctx);

            // Pre-count total motion files across target characters for smooth overall progress.
            List<CharacterPack> packs = new ArrayList<>();
            int grandTotalMotions = 0;
            for (String id : charIds) {
                if (id == null || id.trim().isEmpty()) continue;
                try {
                    CharacterPack p = CharacterPack.loadById(ctx, id);
                    if (p.physicsFile != null && p.physicsFile.isFile()) {
                        packs.add(p);
                        grandTotalMotions += collectUniqueMotionFiles(p).size();
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "Skip character " + id, t);
                }
            }

            if (packs.isEmpty() || grandTotalMotions == 0) {
                reportBakeState(ctx, "error", "", "", "", 0, 0, 0, 0L, "未找到可烘焙的物理模型");
                return;
            }

            int globalDone = 0;
            String activeId = DisplayStateHub.getConfig().activeCharacter;
            boolean activeTouched = false;

            for (CharacterPack pack : packs) {
                if (cancelRequested) break;
                int resultDone = bakeSingleCharacter(ctx, pack, sampleFps, globalDone, grandTotalMotions, startAllMs);
                globalDone = resultDone;
                if (!cancelRequested) {
                    bakedChars++;
                    if (pack.id.equals(activeId)) {
                        activeTouched = true;
                    }
                }
            }

            reportCharacters(ctx);
            if (activeTouched) {
                DisplayStateHub.requestCharacterReload();
            }

            long elapsedMs = System.currentTimeMillis() - startAllMs;
            if (cancelRequested) {
                reportBakeState(ctx, "cancelled", "", "", "", globalDone, grandTotalMotions,
                        pct(globalDone, grandTotalMotions), elapsedMs, "已取消烘焙");
            } else {
                String msg = String.format(Locale.US, "已完成 %d 套服装烘焙（%d 个动作，%.1fs）",
                        bakedChars, globalDone, elapsedMs / 1000.0);
                reportBakeState(ctx, "done", "", "", "", grandTotalMotions, grandTotalMotions,
                        100, elapsedMs, msg);
            }
        } catch (Throwable t) {
            lastErr = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
            Log.e(TAG, "Baking failed", t);
            reportBakeState(ctx, "error", "", "", "", 0, 0, 0,
                    System.currentTimeMillis() - startAllMs, "烘焙失败: " + lastErr);
        } finally {
            running = false;
            cancelRequested = false;
        }
    }

    private static int bakeSingleCharacter(
            Context ctx,
            CharacterPack pack,
            int sampleFps,
            int globalDoneOffset,
            int grandTotalMotions,
            long startAllMs) throws Exception {
        byte[] mocBytes = readBytes(pack.mocFile);
        byte[] physBytes = readBytes(pack.physicsFile);

        Set<String> physicsOutputIds = extractPhysicsOutputParamIds(physBytes);
        List<File> motionFiles = collectUniqueMotionFiles(pack);

        CubismMoc moc = null;
        CubismModel model = null;
        CubismPhysics physics = null;
        int doneForPack = 0;
        long totalBytes = 0L;

        File targetBakedDir = CharacterPack.getBakedDirForFps(pack.baseDir, sampleFps);
        File bakedMotionsDir = new File(targetBakedDir, "motions");
        if (!bakedMotionsDir.exists() && !bakedMotionsDir.mkdirs()) {
            throw new IOException("Cannot create baked motions dir: " + bakedMotionsDir);
        }

        try {
            moc = CubismMoc.create(mocBytes, false);
            if (moc == null) {
                throw new IllegalStateException("CubismMoc.create failed for " + pack.id);
            }
            model = moc.createModel();
            if (model == null) {
                throw new IllegalStateException("moc.createModel failed for " + pack.id);
            }
            model.saveParameters();

            physics = CubismPhysics.create(physBytes);
            CubismIdManager ids = CubismFramework.getIdManager();

            // Resolve output parameter indices on this model.
            List<String> validParamIds = new ArrayList<>();
            List<Integer> validParamIndices = new ArrayList<>();
            for (String pid : physicsOutputIds) {
                int pIdx = model.getParameterIndex(ids.getId(pid));
                if (pIdx >= 0) {
                    validParamIds.add(pid);
                    validParamIndices.add(pIdx);
                }
            }

            CubismMotionManager motionManager = new CubismMotionManager();
            float dt = 1.0f / sampleFps;

            for (File srcFile : motionFiles) {
                if (cancelRequested) break;

                String motionName = srcFile.getName().replace(".motion3.json", "");
                long elapsedMs = System.currentTimeMillis() - startAllMs;
                int curGlobal = globalDoneOffset + doneForPack;
                reportBakeState(ctx, "running", pack.id, pack.displayName, motionName,
                        curGlobal, grandTotalMotions, pct(curGlobal, grandTotalMotions), elapsedMs, "");

                JSONObject origJson = new JSONObject(new String(readBytes(srcFile), StandardCharsets.UTF_8));
                JSONArray origCurves = origJson.optJSONArray("Curves");
                JSONArray nonPhysicsCurves = new JSONArray();
                if (origCurves != null) {
                    for (int i = 0; i < origCurves.length(); i++) {
                        JSONObject c = origCurves.getJSONObject(i);
                        String target = c.optString("Target", "");
                        String cid = c.optString("Id", "");
                        if ("Parameter".equals(target) && physicsOutputIds.contains(cid)) {
                            continue;
                        }
                        nonPhysicsCurves.put(c);
                    }
                }

                // Strip pre-baked physics curves before creating CubismMotion so physics is evaluated cleanly.
                JSONObject cleanJson = new JSONObject(origJson.toString());
                cleanJson.put("Curves", nonPhysicsCurves);
                recomputeMotionMeta(cleanJson);
                byte[] cleanBytes = cleanJson.toString().getBytes(StandardCharsets.UTF_8);

                CubismMotion motion = CubismMotion.create(cleanBytes, false);
                if (motion == null) {
                    continue;
                }
                motion.setFadeInTime(0.0f);
                motion.setFadeOutTime(0.0f);

                JSONObject meta = origJson.optJSONObject("Meta");
                float duration = meta != null ? (float) meta.optDouble("Duration", 1.0) : 1.0f;
                if (duration <= 0.01f) duration = 1.0f;

                int steps = Math.max(2, (int) Math.ceil(duration / dt) + 1);
                float[][] recorded = new float[validParamIds.size()][steps];
                float[] times = new float[steps];

                // Reset model and stabilize physics at t=0.
                model.loadParameters();
                physics.reset();
                motionManager.stopAllMotions();
                motionManager.startMotionPriority(motion, 3);
                motionManager.updateMotion(model, 0.0f);
                physics.stabilization(model);

                for (int s = 0; s < steps; s++) {
                    float t = Math.min(duration, s * dt);
                    times[s] = t;
                    if (s > 0) {
                        model.loadParameters();
                        motionManager.updateMotion(model, dt);
                        physics.evaluate(model, dt);
                    }
                    for (int p = 0; p < validParamIndices.size(); p++) {
                        recorded[p][s] = model.getParameterValue(validParamIndices.get(p));
                    }
                }

                // Append freshly baked simplified linear physics curves (skips static channels & decimates redundant keys).
                boolean[] keepMask = new boolean[steps];
                for (int p = 0; p < validParamIds.size(); p++) {
                    float[] vals = recorded[p];
                    float minV = vals[0];
                    float maxV = vals[0];
                    for (int s = 1; s < steps; s++) {
                        if (vals[s] < minV) minV = vals[s];
                        if (vals[s] > maxV) maxV = vals[s];
                    }
                    // Skip static physics channels that barely move during this motion
                    if ((maxV - minV) < 0.004f && Math.abs(vals[0]) < 0.004f) {
                        continue;
                    }
                    JSONObject curveObj = new JSONObject();
                    curveObj.put("Target", "Parameter");
                    curveObj.put("Id", validParamIds.get(p));
                    JSONArray segs = new JSONArray();
                    if ((maxV - minV) < 0.004f) {
                        segs.put(round4(times[0]));
                        segs.put(round4(vals[0]));
                        segs.put(0);
                        segs.put(round4(times[steps - 1]));
                        segs.put(round4(vals[0]));
                    } else {
                        java.util.Arrays.fill(keepMask, false);
                        keepMask[0] = true;
                        keepMask[steps - 1] = true;
                        simplifyRdp(times, vals, 0, steps - 1, 0.005f, keepMask);
                        boolean firstPt = true;
                        for (int s = 0; s < steps; s++) {
                            if (!keepMask[s]) continue;
                            if (!firstPt) {
                                segs.put(0); // Linear segment
                            }
                            segs.put(round4(times[s]));
                            segs.put(round4(vals[s]));
                            firstPt = false;
                        }
                    }
                    curveObj.put("Segments", segs);
                    nonPhysicsCurves.put(curveObj);
                }

                JSONObject outJson = new JSONObject(origJson.toString());
                outJson.put("Curves", nonPhysicsCurves);
                recomputeMotionMeta(outJson);

                File dstFile = new File(bakedMotionsDir, srcFile.getName());
                byte[] outBytes = outJson.toString().getBytes(StandardCharsets.UTF_8);
                writeBytes(dstFile, outBytes);
                totalBytes += outBytes.length;
                doneForPack++;
            }

            if (!cancelRequested) {
                File rhythmFile = new File(targetBakedDir, PartialBakeLut.RHYTHM_LUT_FILE);
                File lookFile = new File(targetBakedDir, PartialBakeLut.LOOK_LUT_FILE);
                boolean hasRhythmLut = bakeRhythmLut(model, physics, validParamIds, validParamIndices, rhythmFile);
                boolean hasLookLut = bakeLookLut(model, physics, validParamIds, validParamIndices, lookFile);
                if (hasRhythmLut) totalBytes += rhythmFile.length();
                if (hasLookLut) totalBytes += lookFile.length();
                totalBytes += bakeDownsampledTextures(pack, 768);

                JSONObject bakeMeta = new JSONObject();
                bakeMeta.put("bakedAt", System.currentTimeMillis());
                bakeMeta.put("sampleFps", sampleFps);
                bakeMeta.put("motionCount", doneForPack);
                bakeMeta.put("totalBytes", totalBytes);
                bakeMeta.put("hasRhythmLut", hasRhythmLut);
                bakeMeta.put("hasLookLut", hasLookLut);
                writeBytes(new File(targetBakedDir, CharacterPack.BAKE_META_FILE),
                        bakeMeta.toString().getBytes(StandardCharsets.UTF_8));
                Log.i(TAG, "Baked " + pack.id + " (" + doneForPack + " motions @ " + sampleFps + "fps, "
                        + "rhythmLut=" + hasRhythmLut + ", lookLut=" + hasLookLut + ", "
                        + totalBytes + " bytes)");
            } else {
                // Clean up partial directory if cancelled mid-pack.
                deleteRecursively(targetBakedDir);
            }
        } finally {
            if (moc != null && model != null) {
                try { moc.deleteModel(model); } catch (Throwable ignored) {}
            }
            if (model != null) {
                try { model.close(); } catch (Throwable ignored) {}
            }
            if (moc != null) {
                try { moc.delete(); } catch (Throwable ignored) {}
            }
        }
        return globalDoneOffset + doneForPack;
    }

    /**
     * Pre-downsamples oversized 2048x2048 Live2D textures to 1024px high-quality WebP into
     * <charDir>/baked_textures/ (shared across all baked FPS sets) for instant load & lower RAM.
     */
    private static long bakeDownsampledTextures(CharacterPack pack, int maxDim) {
        if (pack == null || pack.textureFiles == null || pack.textureFiles.isEmpty()) return 0L;
        File outDir = new File(pack.baseDir, "baked_textures");
        if (!outDir.exists() && !outDir.mkdirs()) return 0L;
        long bytes = 0L;
        for (File src : pack.textureFiles) {
            if (src == null || !src.isFile()) continue;
            if (src.getName().endsWith(".webp") && outDir.equals(src.getParentFile())) {
                bytes += src.length();
                continue;
            }
            File dst = new File(outDir, src.getName() + ".webp");
            if (dst.isFile() && dst.length() > 0L) {
                BitmapFactory.Options cur = new BitmapFactory.Options();
                cur.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(dst.getAbsolutePath(), cur);
                if (cur.outWidth > 0 && cur.outWidth <= maxDim && cur.outHeight <= maxDim) {
                    bytes += dst.length();
                    continue;
                }
            }
            try {
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(src.getAbsolutePath(), opts);
                int w = opts.outWidth;
                int h = opts.outHeight;
                if (w <= maxDim && h <= maxDim) continue;
                int sample = 1;
                while ((w / (sample * 2)) >= maxDim && (h / (sample * 2)) >= maxDim) {
                    sample <<= 1;
                }
                BitmapFactory.Options dec = new BitmapFactory.Options();
                dec.inSampleSize = sample;
                dec.inPreferredConfig = Bitmap.Config.ARGB_8888;
                Bitmap bmp = BitmapFactory.decodeFile(src.getAbsolutePath(), dec);
                if (bmp == null) continue;
                try {
                    int bw = bmp.getWidth();
                    int bh = bmp.getHeight();
                    Bitmap scaled = bmp;
                    if (bw > maxDim || bh > maxDim) {
                        float ratio = Math.min((float) maxDim / bw, (float) maxDim / bh);
                        int tw = Math.max(1, Math.round(bw * ratio));
                        int th = Math.max(1, Math.round(bh * ratio));
                        scaled = Bitmap.createScaledBitmap(bmp, tw, th, true);
                    }
                    try (FileOutputStream fos = new FileOutputStream(dst)) {
                        scaled.compress(Bitmap.CompressFormat.WEBP_LOSSY, 92, fos);
                    } finally {
                        if (scaled != bmp) scaled.recycle();
                    }
                    bytes += dst.length();
                } finally {
                    bmp.recycle();
                }
            } catch (Throwable t) {
                Log.w(TAG, "Texture downsample skipped for " + src.getName() + ": " + t.getMessage());
            }
        }
        return bytes;
    }

    private static boolean bakeRhythmLut(
            CubismModel model,
            CubismPhysics physics,
            List<String> paramIds,
            List<Integer> paramIndices,
            File outFile) {
        if (paramIds.isEmpty()) return false;
        try {
            CubismIdManager ids = CubismFramework.getIdManager();
            int idxAngleZ = model.getParameterIndex(ids.getId(CubismDefaultParameterId.ParameterId.ANGLE_Z.getId()));
            int idxBodyZ = model.getParameterIndex(ids.getId(CubismDefaultParameterId.ParameterId.BODY_ANGLE_Z.getId()));
            int idxAngleY = model.getParameterIndex(ids.getId(CubismDefaultParameterId.ParameterId.ANGLE_Y.getId()));
            int idxBodyY = model.getParameterIndex(ids.getId(CubismDefaultParameterId.ParameterId.BODY_ANGLE_Y.getId()));

            // Measure neutral baseline after stabilization
            model.loadParameters();
            physics.reset();
            physics.stabilization(model);
            int pCount = paramIds.size();
            float[] baseline = new float[pCount];
            for (int p = 0; p < pCount; p++) {
                baseline[p] = model.getParameterValue(paramIndices.get(p));
            }

            int steps = PartialBakeLut.RHYTHM_STEPS;
            float cycleSec = 1.6f; // Representative music sway cycle
            float stepDt = cycleSec / steps;
            float[][] deltas = new float[pCount][steps];

            // Warm up 1 cycle so pendulum inertia reaches steady-state loop, then record cycle 2
            for (int cycle = 0; cycle < 2; cycle++) {
                for (int s = 0; s < steps; s++) {
                    float phase = (float) (s * (Math.PI * 2.0) / steps);
                    float sinP = (float) Math.sin(phase);
                    float beat = (float) Math.pow(Math.max(0.0, Math.sin(phase * 2.0)), 4.0);
                    model.loadParameters();
                    if (idxAngleZ >= 0) model.addParameterValue(idxAngleZ, sinP * 12.0f);
                    if (idxBodyZ >= 0) model.addParameterValue(idxBodyZ, sinP * 6.0f);
                    if (idxAngleY >= 0) model.addParameterValue(idxAngleY, -beat * 5.0f);
                    if (idxBodyY >= 0) model.addParameterValue(idxBodyY, -beat * 2.2f);
                    physics.evaluate(model, stepDt);
                    if (cycle == 1) {
                        for (int p = 0; p < pCount; p++) {
                            deltas[p][s] = model.getParameterValue(paramIndices.get(p)) - baseline[p];
                        }
                    }
                }
            }

            PartialBakeLut.RhythmLut lut = new PartialBakeLut.RhythmLut(
                    paramIds.toArray(new String[0]), steps, deltas);
            lut.save(outFile);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "Failed to bake rhythm LUT", t);
            return false;
        }
    }

    private static boolean bakeLookLut(
            CubismModel model,
            CubismPhysics physics,
            List<String> paramIds,
            List<Integer> paramIndices,
            File outFile) {
        if (paramIds.isEmpty()) return false;
        try {
            CubismIdManager ids = CubismFramework.getIdManager();
            int idxAngleX = model.getParameterIndex(ids.getId(CubismDefaultParameterId.ParameterId.ANGLE_X.getId()));
            int idxAngleY = model.getParameterIndex(ids.getId(CubismDefaultParameterId.ParameterId.ANGLE_Y.getId()));
            int idxAngleZ = model.getParameterIndex(ids.getId(CubismDefaultParameterId.ParameterId.ANGLE_Z.getId()));
            int idxBodyX = model.getParameterIndex(ids.getId(CubismDefaultParameterId.ParameterId.BODY_ANGLE_X.getId()));

            model.loadParameters();
            physics.reset();
            physics.stabilization(model);
            int pCount = paramIds.size();
            float[] baseline = new float[pCount];
            for (int p = 0; p < pCount; p++) {
                baseline[p] = model.getParameterValue(paramIndices.get(p));
            }

            // 4 cardinal drag targets: left(-1,0), right(+1,0), up(0,+1), down(0,-1)
            float[][] targets = {{-1f, 0f}, {1f, 0f}, {0f, 1f}, {0f, -1f}};
            float[][] deltas = new float[pCount][4];
            for (int k = 0; k < 4; k++) {
                float tx = targets[k][0];
                float ty = targets[k][1];
                model.loadParameters();
                physics.reset();
                for (int step = 0; step < 24; step++) {
                    model.loadParameters();
                    if (idxAngleX >= 0) model.addParameterValue(idxAngleX, tx * 30.0f);
                    if (idxAngleY >= 0) model.addParameterValue(idxAngleY, ty * 30.0f);
                    if (idxAngleZ >= 0) model.addParameterValue(idxAngleZ, tx * ty * -30.0f);
                    if (idxBodyX >= 0) model.addParameterValue(idxBodyX, tx * 10.0f);
                    physics.evaluate(model, 1.0f / 30.0f);
                }
                for (int p = 0; p < pCount; p++) {
                    deltas[p][k] = model.getParameterValue(paramIndices.get(p)) - baseline[p];
                }
            }

            PartialBakeLut.LookLut lut = new PartialBakeLut.LookLut(
                    paramIds.toArray(new String[0]), deltas);
            lut.save(outFile);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "Failed to bake look LUT", t);
            return false;
        }
    }

    private static void deleteCharacterBakeDirs(File charDir) {
        if (charDir == null || !charDir.isDirectory()) return;
        String[] subdirs = new String[]{
                CharacterPack.BAKED_SUBDIR,
                CharacterPack.BAKED_SUBDIR + "_10",
                CharacterPack.BAKED_SUBDIR + "_15",
                CharacterPack.BAKED_SUBDIR + "_30",
                "baked_textures"
        };
        for (String sub : subdirs) {
            File d = new File(charDir, sub);
            if (d.exists()) {
                deleteRecursively(d);
            }
        }
    }

    private static void deleteOneInternal(Context ctx, String charId) {
        if (charId == null || charId.trim().isEmpty()) return;
        File charDir = new File(CharacterPack.getCharactersDir(ctx), charId.trim());
        deleteCharacterBakeDirs(charDir);
        reportCharacters(ctx);
        reportBakeState(ctx, "idle", "", "", "", 0, 0, 0, 0L, "已删除烘焙缓存");
        if (charId.trim().equals(DisplayStateHub.getConfig().activeCharacter)) {
            DisplayStateHub.requestCharacterReload();
        }
        Log.i(TAG, "Deleted baked cache for " + charId);
    }

    private static void deleteAllInternal(Context ctx) {
        File charsDir = CharacterPack.getCharactersDir(ctx);
        File[] children = charsDir.listFiles();
        if (children != null) {
            for (File d : children) {
                deleteCharacterBakeDirs(d);
            }
        }
        reportCharacters(ctx);
        reportBakeState(ctx, "idle", "", "", "", 0, 0, 0, 0L, "已清空全部手动烘焙缓存");
        DisplayStateHub.requestCharacterReload();
        Log.i(TAG, "Deleted all baked caches");
    }

    private static List<File> collectUniqueMotionFiles(CharacterPack pack) {
        Map<String, File> unique = new LinkedHashMap<>();
        for (List<File> list : pack.baseMotions.values()) {
            for (File f : list) {
                if (f.isFile()) {
                    unique.put(f.getName(), f);
                }
            }
        }
        return new ArrayList<>(unique.values());
    }

    static Set<String> extractPhysicsOutputParamIds(byte[] physBytes) throws Exception {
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

    private static void recomputeMotionMeta(JSONObject root) throws Exception {
        JSONArray curves = root.optJSONArray("Curves");
        int curveCount = curves == null ? 0 : curves.length();
        int totalSegments = 0;
        int totalPoints = 0;
        for (int c = 0; c < curveCount; c++) {
            JSONArray segs = curves.getJSONObject(c).optJSONArray("Segments");
            if (segs == null) continue;
            int n = segs.length();
            int pos = 0;
            while (pos < n) {
                if (pos == 0) {
                    totalPoints += 1;
                    pos += 2;
                }
                if (pos >= n) break;
                int segType = segs.getInt(pos);
                if (segType == 1) {
                    totalPoints += 3;
                    pos += 7;
                } else {
                    totalPoints += 1;
                    pos += 3;
                }
                totalSegments += 1;
            }
        }
        JSONObject meta = root.optJSONObject("Meta");
        if (meta == null) {
            meta = new JSONObject();
            root.put("Meta", meta);
        }
        meta.put("CurveCount", curveCount);
        meta.put("TotalSegmentCount", totalSegments);
        meta.put("TotalPointCount", totalPoints);
    }

    private static double round4(float val) {
        if (Float.isNaN(val) || Float.isInfinite(val)) return 0.0;
        return Math.round(val * 10000.0) / 10000.0;
    }

    private static int pct(int done, int total) {
        if (total <= 0) return 0;
        return Math.max(0, Math.min(100, (int) Math.round(done * 100.0 / total)));
    }

    private static void ensureFrameworkStarted(final Context ctx) {
        if (!CubismFramework.isStarted()) {
            CubismFramework.Option option = new CubismFramework.Option();
            option.loggingLevel = CubismFrameworkConfig.LogLevel.WARNING;
            option.setLogFunction(new ICubismLogger() {
                @Override
                public void print(String message) {
                    Log.d(TAG, message);
                }
            });
            option.loadFileFunction = new com.live2d.sdk.cubism.framework.ICubismLoadFileFunction() {
                @Override
                public byte[] load(String filePath) {
                    try {
                        Context pkgCtx = ctx.createPackageContext(
                                "io.github.rearnative", Context.CONTEXT_IGNORE_SECURITY);
                        try (java.io.InputStream in = pkgCtx.getAssets().open(filePath);
                             java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
                            byte[] buf = new byte[8192];
                            int n;
                            while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
                            return out.toByteArray();
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "Failed to load Cubism asset: " + filePath, t);
                        return null;
                    }
                }
            };
            CubismFramework.startUp(option);
        }
        if (!CubismFramework.isInitialized()) {
            CubismFramework.initialize();
        }
    }

    private static void reportBakeState(
            Context ctx,
            String state,
            String charId,
            String charName,
            String motionName,
            int done,
            int total,
            int percent,
            long elapsedMs,
            String message) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("state", state);
            obj.put("characterId", charId);
            obj.put("characterName", charName);
            obj.put("motionName", motionName);
            obj.put("done", done);
            obj.put("total", total);
            obj.put("percent", percent);
            obj.put("elapsedMs", elapsedMs);
            obj.put("message", message);
            ctx.getContentResolver().call(
                    RearConfigProvider.URI,
                    RearConfigProvider.METHOD_REPORT_BAKE_STATE,
                    obj.toString(),
                    null);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to report bake state", t);
        }
    }

    private static void reportCharacters(Context ctx) {
        try {
            List<CharacterPack.Summary> list = CharacterPack.listAvailable(ctx);
            ctx.getContentResolver().call(
                    RearConfigProvider.URI,
                    RearConfigProvider.METHOD_REPORT_CHARACTERS,
                    CharacterPack.serializeSummaries(list),
                    null);
        } catch (Throwable ignored) {}
    }

    private static void simplifyRdp(float[] times, float[] vals, int start, int end, float epsilon, boolean[] keep) {
        if (end <= start + 1) return;
        float t0 = times[start];
        float v0 = vals[start];
        float dt = times[end] - t0;
        float dv = vals[end] - v0;
        float maxErr = -1f;
        int bestIdx = -1;
        for (int i = start + 1; i < end; i++) {
            float frac = dt > 1e-6f ? (times[i] - t0) / dt : 0f;
            float interp = v0 + dv * frac;
            float err = Math.abs(vals[i] - interp);
            if (err > maxErr) {
                maxErr = err;
                bestIdx = i;
            }
        }
        if (maxErr > epsilon && bestIdx > start && bestIdx < end) {
            keep[bestIdx] = true;
            simplifyRdp(times, vals, start, bestIdx, epsilon, keep);
            simplifyRdp(times, vals, bestIdx, end, epsilon, keep);
        }
    }

    private static void deleteRecursively(File f) {
        if (f == null || !f.exists()) return;
        File[] children = f.listFiles();
        if (children != null) {
            for (File c : children) {
                deleteRecursively(c);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    private static byte[] readBytes(File file) throws IOException {
        try (FileInputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) >= 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    private static void writeBytes(File file, byte[] bytes) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(bytes);
        }
    }
}
