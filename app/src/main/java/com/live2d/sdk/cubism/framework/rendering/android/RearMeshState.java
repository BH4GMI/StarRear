package com.live2d.sdk.cubism.framework.rendering.android;

import static android.opengl.GLES20.glEnableVertexAttribArray;
import static android.opengl.GLES20.glUniform4f;

import com.live2d.sdk.cubism.framework.rendering.CubismRenderer.CubismTextureColor;

/** Owned by one renderer. No state is shared across characters or draw passes. */
final class RearMeshState {
    private final Color base = new Color();
    private final Color multiply = new Color();
    private final Color screen = new Color();
    private int enabledAttributes;

    void reset() {
        enabledAttributes = 0;
        programChanged();
    }

    void programChanged() {
        base.valid = multiply.valid = screen.valid = false;
    }

    void enable(int location) {
        if (location < 0 || location >= Integer.SIZE) {
            glEnableVertexAttribArray(location);
            return;
        }
        int bit = 1 << location;
        if ((enabledAttributes & bit) == 0) {
            glEnableVertexAttribArray(location);
            enabledAttributes |= bit;
        }
    }

    void colors(int baseLoc, CubismTextureColor baseValue,
                int multiplyLoc, CubismTextureColor multiplyValue,
                int screenLoc, CubismTextureColor screenValue) {
        base.upload(baseLoc, baseValue);
        multiply.upload(multiplyLoc, multiplyValue);
        screen.upload(screenLoc, screenValue);
    }

    // Cubism mutates and reuses its color objects. Keep component values only.
    private static final class Color {
        boolean valid;
        int location;
        float r, g, b, a;

        void upload(int loc, CubismTextureColor c) {
            if (loc < 0) return;
            if (valid && location == loc && r == c.r && g == c.g && b == c.b && a == c.a) return;
            r = c.r;
            g = c.g;
            b = c.b;
            a = c.a;
            location = loc;
            valid = true;
            glUniform4f(loc, r, g, b, a);
        }
    }

    static boolean outside(float[] xy, float left, float right, float bottom, float top) {
        // The bounding box only grows. Once it overlaps the viewport, keep the mesh.
        boolean reachesLeft = false, reachesRight = false, reachesBottom = false, reachesTop = false;
        for (int i = 0; i < xy.length; i += 2) {
            float x = xy[i], y = xy[i + 1];
            reachesLeft |= x >= left;
            reachesRight |= x <= right;
            reachesBottom |= y >= bottom;
            reachesTop |= y <= top;
            if (reachesLeft && reachesRight && reachesBottom && reachesTop) return false;
        }
        return true;
    }
}
