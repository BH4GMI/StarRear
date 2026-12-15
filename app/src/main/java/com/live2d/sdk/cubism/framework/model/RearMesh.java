package com.live2d.sdk.cubism.framework.model;

import android.util.Log;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/** One bridge per model. Buffer layout shared with native/src/mesh.rs. */
final class RearMesh {
    private static native long create(ByteBuffer moc);
    private static native boolean step(long handle, ByteBuffer data);
    private static native void destroy(long handle);
    private long handle;
    private final ByteBuffer bytes;
    private final FloatBuffer data;
    final int[] orders;
    final float[] opacity;
    final float[][] xy, multiply, screen;
    private final int parameters, parts, start;
    boolean active;

    RearMesh(CubismModel model, byte[] source) {
        System.loadLibrary("rear_live2d");
        parameters = model.getParameterCount();
        parts = model.getPartCount();
        int n = model.getDrawableCount();
        orders = new int[n];
        opacity = new float[n];
        xy = new float[n][];
        multiply = new float[n][4];
        screen = new float[n][4];
        start = 3 + parameters + parts + n;
        int words = start;
        for (int i = 0; i < n; i++) {
            xy[i] = new float[2 * model.getDrawableVertexCount(i)];
            words += 8 + xy[i].length;
        }
        bytes = ByteBuffer.allocateDirect(Math.multiplyExact(words, 4)).order(ByteOrder.nativeOrder());
        data = bytes.asFloatBuffer();
        data.put(parameters).put(parts).put(n);
        for (int i = 0; i < n; i++) data.put(start - n + i, xy[i].length / 2);
        ByteBuffer moc = ByteBuffer.allocateDirect(source.length);
        moc.put(source);
        handle = create(moc);
        if (handle == 0) throw new IllegalArgumentException("unsupported moc3");
    }

    synchronized void close() {
        active = false;
        if (handle != 0) destroy(handle);
        handle = 0;
    }

    synchronized boolean update(CubismModel model) {
        if (handle == 0) return false;
        data.position(3);
        for (int i = 0; i < parameters; i++) data.put(model.getParameterValue(i));
        for (int i = 0; i < parts; i++) data.put(model.getPartOpacity(i));
        if (!step(handle, bytes)) return false;
        data.position(start);
        int[] reference = active ? null : model.getRenderOrders();
        for (int i = 0; i < orders.length; i++) {
            opacity[i] = data.get();
            orders[i] = (int)data.get();
            if (orders[i] < 0 || orders[i] >= orders.length || !Float.isFinite(opacity[i])) return false;
            data.get(multiply[i], 0, 3);
            data.get(screen[i], 0, 3);
            data.get(xy[i]);
            if (!active) {
                float[] mul = model.getDrawableMultiplyColor(i), scr = model.getDrawableScreenColor(i);
                multiply[i][3] = mul[3];
                screen[i][3] = scr[3];
                if (orders[i] != reference[i] || Math.abs(model.getDrawableOpacity(i) - opacity[i]) > 1e-4f
                        || !matches(model.getDrawableVertexPositions(i), xy[i])
                        || !matches(mul, multiply[i]) || !matches(scr, screen[i])) {
                    Log.w("RearMesh", "Core mismatch at drawable " + i);
                    return false;
                }
            }
        }
        if (!active) Log.i("RearMesh", "Mocari active, verified drawables=" + orders.length);
        active = true;
        return true;
    }

    private static boolean matches(float[] a, float[] b) {
        if (a.length != b.length) return false;
        for (int i = 0; i < a.length; i++)
            if (!(Math.abs(a[i] - b[i]) <= 1e-4f)) return false;
        return true;
    }
}
