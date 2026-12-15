package com.live2d.sdk.cubism.framework.motion;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import com.live2d.sdk.cubism.framework.motion.CubismMotionInternal.*;

/** One buffer per motion. Owned by CubismMotion on the rendering thread. */
final class RearMotion {
    private static final boolean AVAILABLE = load();
    private static final int HEADER = 4, SEGMENT = 7; // 32-bit words, see native/src/lib.rs
    private final ByteBuffer data;
    private final int count;

    private static boolean load() {
        try {
            System.loadLibrary("rear_live2d");
            return true;
        } catch (LinkageError unavailable) {
            System.err.println("RearMotion: using SDK evaluator: " + unavailable);
            return false;
        }
    }

    private RearMotion(ByteBuffer data, int count) {
        this.data = data;
        this.count = count;
    }

    static RearMotion compile(CubismMotionData motion, boolean restricted) {
        if (!AVAILABLE || motion.curves.isEmpty()) return null;
        int n = motion.curves.size();
        long bytes = 4L * (HEADER * (long)n + SEGMENT * (long)motion.segments.size());
        if (bytes > Integer.MAX_VALUE) return null;
        ByteBuffer buf = ByteBuffer.allocateDirect((int)bytes).order(ByteOrder.nativeOrder());
        buf.position(n * HEADER * 4);
        for (int i = 0; i < n; i++) {
            CubismMotionCurve curve = motion.curves.get(i);
            if (curve.segmentCount == 0) return null;
            int start = buf.position() / 4;
            for (int j = 0; j < curve.segmentCount; j++) {
                CubismMotionSegment seg = motion.segments.get(curve.baseSegmentIndex + j);
                boolean cubic = seg.segmentType == CubismMotionSegmentType.BEZIER;
                if (cubic && !restricted) return null; // keep SDK Cardano interpolation
                int p = seg.basePointIndex;
                CubismMotionPoint a = motion.points.get(p);
                CubismMotionPoint b = motion.points.get(p + (cubic ? 3 : 1));
                if (!(b.time > a.time)) return null;
                buf.putFloat(a.time).putFloat(b.time).putFloat(a.value).putFloat(b.value)
                    .putFloat(cubic ? motion.points.get(p+1).value : 0f)
                    .putFloat(cubic ? motion.points.get(p+2).value : 0f)
                    .putInt(seg.segmentType.ordinal());
            }
            int h = i * HEADER * 4;
            buf.putInt(h+4, start).putInt(h+8, buf.position()/4).putInt(h+12, start);
        }
        RearMotion result = new RearMotion(buf,n);
        try {
            return result.update(0f,false,0f) ? result : null;
        } catch (UnsatisfiedLinkError incompatible) {
            return null;
        }
    }

    boolean update(float time, boolean correction, float duration) {
        return run(data, count, time, correction, duration);
    }

    float value(int index) {
        return data.getFloat(index * HEADER * 4);
    }

    private static native boolean run(ByteBuffer data, int count, float time,
                                      boolean correction, float duration);
}
