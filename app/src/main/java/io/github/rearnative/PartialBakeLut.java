package io.github.rearnative;

import com.live2d.sdk.cubism.framework.CubismFramework;
import com.live2d.sdk.cubism.framework.id.CubismIdManager;
import com.live2d.sdk.cubism.framework.model.CubismModel;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Modular partial-bake physics lookup tables (LUTs) for zero-CPU runtime composition:
 * - RhythmLut: 1 full sway cycle (0..2pi) delta table for music beat hair/cloth physics.
 * - LookLut: 4-direction (left/right/up/down) delta table for eye-follow/drag physics.
 */
final class PartialBakeLut {
    static final String RHYTHM_LUT_FILE = "rhythm_lut.json";
    static final String LOOK_LUT_FILE = "look_lut.json";
    static final int RHYTHM_STEPS = 48;

    private PartialBakeLut() {}

    static final class RhythmLut {
        final String[] paramIds;
        final int steps;
        final float[][] deltas; // [paramIdx][step]

        RhythmLut(String[] paramIds, int steps, float[][] deltas) {
            this.paramIds = paramIds;
            this.steps = steps;
            this.deltas = deltas;
        }

        void save(File file) throws IOException {
            try {
                JSONObject root = new JSONObject();
                root.put("steps", steps);
                JSONArray ids = new JSONArray();
                JSONArray data = new JSONArray();
                for (int i = 0; i < paramIds.length; i++) {
                    ids.put(paramIds[i]);
                    JSONArray row = new JSONArray();
                    for (int s = 0; s < steps; s++) {
                        row.put(Math.round(deltas[i][s] * 10000.0) / 10000.0);
                    }
                    data.put(row);
                }
                root.put("paramIds", ids);
                root.put("deltas", data);
                writeText(file, root.toString());
            } catch (Exception e) {
                throw new IOException("Failed to write rhythm LUT", e);
            }
        }

        static RhythmLut load(File file) {
            if (file == null || !file.isFile()) return null;
            try {
                JSONObject root = new JSONObject(readText(file));
                int steps = root.optInt("steps", 0);
                JSONArray ids = root.optJSONArray("paramIds");
                JSONArray data = root.optJSONArray("deltas");
                if (steps < 4 || ids == null || data == null || ids.length() != data.length()) {
                    return null;
                }
                int n = ids.length();
                String[] paramIds = new String[n];
                float[][] deltas = new float[n][steps];
                for (int i = 0; i < n; i++) {
                    paramIds[i] = ids.getString(i);
                    JSONArray row = data.getJSONArray(i);
                    for (int s = 0; s < steps && s < row.length(); s++) {
                        deltas[i][s] = (float) row.getDouble(s);
                    }
                }
                return new RhythmLut(paramIds, steps, deltas);
            } catch (Throwable ignored) {
                return null;
            }
        }

        int[] resolveIndices(CubismModel model) {
            CubismIdManager idMgr = CubismFramework.getIdManager();
            int[] idx = new int[paramIds.length];
            for (int i = 0; i < paramIds.length; i++) {
                idx[i] = model.getParameterIndex(idMgr.getId(paramIds[i]));
            }
            return idx;
        }

        void applyAdditive(CubismModel model, int[] indices, float phaseRad, float amplitudeScale) {
            if (amplitudeScale <= 0.005f || indices == null) return;
            float norm = (float) ((phaseRad / (Math.PI * 2.0)) % 1.0);
            if (norm < 0f) norm += 1f;
            float fIdx = norm * steps;
            int i0 = ((int) Math.floor(fIdx)) % steps;
            int i1 = (i0 + 1) % steps;
            float frac = fIdx - (float) Math.floor(fIdx);

            for (int p = 0; p < indices.length; p++) {
                int paramIdx = indices[p];
                if (paramIdx < 0) continue;
                float d = deltas[p][i0] + (deltas[p][i1] - deltas[p][i0]) * frac;
                if (Math.abs(d) > 0.0001f) {
                    model.addParameterValue(paramIdx, d * amplitudeScale);
                }
            }
        }
    }

    static final class LookLut {
        final String[] paramIds;
        // Delta per parameter for 4 cardinal drag targets: [0]=left(-1,0), [1]=right(+1,0), [2]=up(0,+1), [3]=down(0,-1)
        final float[][] deltas; // [paramIdx][4]

        LookLut(String[] paramIds, float[][] deltas) {
            this.paramIds = paramIds;
            this.deltas = deltas;
        }

        void save(File file) throws IOException {
            try {
                JSONObject root = new JSONObject();
                JSONArray ids = new JSONArray();
                JSONArray data = new JSONArray();
                for (int i = 0; i < paramIds.length; i++) {
                    ids.put(paramIds[i]);
                    JSONArray row = new JSONArray();
                    for (int k = 0; k < 4; k++) {
                        row.put(Math.round(deltas[i][k] * 10000.0) / 10000.0);
                    }
                    data.put(row);
                }
                root.put("paramIds", ids);
                root.put("deltas", data);
                writeText(file, root.toString());
            } catch (Exception e) {
                throw new IOException("Failed to write look LUT", e);
            }
        }

        static LookLut load(File file) {
            if (file == null || !file.isFile()) return null;
            try {
                JSONObject root = new JSONObject(readText(file));
                JSONArray ids = root.optJSONArray("paramIds");
                JSONArray data = root.optJSONArray("deltas");
                if (ids == null || data == null || ids.length() != data.length()) {
                    return null;
                }
                int n = ids.length();
                String[] paramIds = new String[n];
                float[][] deltas = new float[n][4];
                for (int i = 0; i < n; i++) {
                    paramIds[i] = ids.getString(i);
                    JSONArray row = data.getJSONArray(i);
                    for (int k = 0; k < 4 && k < row.length(); k++) {
                        deltas[i][k] = (float) row.getDouble(k);
                    }
                }
                return new LookLut(paramIds, deltas);
            } catch (Throwable ignored) {
                return null;
            }
        }

        int[] resolveIndices(CubismModel model) {
            CubismIdManager idMgr = CubismFramework.getIdManager();
            int[] idx = new int[paramIds.length];
            for (int i = 0; i < paramIds.length; i++) {
                idx[i] = model.getParameterIndex(idMgr.getId(paramIds[i]));
            }
            return idx;
        }

        void applyAdditive(CubismModel model, int[] indices, float nx, float ny) {
            if (indices == null || (Math.abs(nx) < 0.01f && Math.abs(ny) < 0.01f)) return;
            float wLeft = Math.max(0f, -nx);
            float wRight = Math.max(0f, nx);
            float wUp = Math.max(0f, ny);
            float wDown = Math.max(0f, -ny);

            for (int p = 0; p < indices.length; p++) {
                int paramIdx = indices[p];
                if (paramIdx < 0) continue;
                float d = deltas[p][0] * wLeft + deltas[p][1] * wRight
                        + deltas[p][2] * wUp + deltas[p][3] * wDown;
                if (Math.abs(d) > 0.0001f) {
                    model.addParameterValue(paramIdx, d);
                }
            }
        }
    }

    private static void writeText(File file, String text) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            //noinspection ResultOfMethodCallIgnored
            parent.mkdirs();
        }
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String readText(File file) throws IOException {
        try (FileInputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) >= 0) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
