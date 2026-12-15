"""Run with Python and a JDK. Compare mesh decisions and simulated GLES state."""
from pathlib import Path
import subprocess
import tempfile

source = Path(__file__).resolve().parents[1] / 'app/src/main/java/com/live2d/sdk/cubism/framework/rendering/android/RearMeshState.java'
files = {
    'CubismRenderer.java': """
package com.live2d.sdk.cubism.framework.rendering;
public class CubismRenderer {
    public static class CubismTextureColor { public float r, g, b, a; }
}
""",
    'GLES20.java': """
package android.opengl;
public class GLES20 {
    public static int enables, uploads, enabled;
    public static float[][] values = new float[3][4];
    public static void glEnableVertexAttribArray(int i) {
        enables++;
        enabled |= 1 << i;
    }
    public static void glUniform4f(int i, float r, float g, float b, float a) {
        uploads++;
        values[i] = new float[]{r, g, b, a};
    }
}
""",
    'Check.java': """
package com.live2d.sdk.cubism.framework.rendering.android;
import android.opengl.GLES20;
import com.live2d.sdk.cubism.framework.rendering.CubismRenderer.CubismTextureColor;
import java.util.Random;

class Check {
    static boolean baseline(float[] xy) {
        float minX = Float.POSITIVE_INFINITY, minY = minX;
        float maxX = Float.NEGATIVE_INFINITY, maxY = maxX;
        for (int i = 0; i < xy.length; i += 2) {
            float x = xy[i], y = xy[i+1];
            if (x < minX) minX = x;
            if (x > maxX) maxX = x;
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;
        }
        return maxY < -2 || minY > 3 || maxX < -1 || minX > 2;
    }

    public static void main(String[] args) {
        Random rng = new Random(20261215);
        for (int n = 0; n < 100000; n++) {
            float[] xy = new float[2 * (1 + rng.nextInt(100))];
            int offset = rng.nextInt(17) - 8;
            for (int i = 0; i < xy.length; i++) xy[i] = offset + rng.nextInt(9) - 4;
            if (n % 11 == 0) xy[0] = Float.NaN;
            assert baseline(xy) == RearMeshState.outside(xy, -1, 2, -2, 3);
        }
        RearMeshState state = new RearMeshState();
        CubismTextureColor[] c = {new CubismTextureColor(), new CubismTextureColor(), new CubismTextureColor()};
        for (int n = 0; n < 10000; n++) {
            if (n % 100 == 0) {
                state.reset();
                GLES20.enabled = 0;
            }
            if (n % 10 == 0) {
                state.programChanged();
                GLES20.values = new float[3][];
            }
            if (rng.nextBoolean()) {
                CubismTextureColor v = c[rng.nextInt(3)];
                switch (rng.nextInt(4)) {
                    case 0: v.r = rng.nextFloat(); break;
                    case 1: v.g = rng.nextFloat(); break;
                    case 2: v.b = rng.nextFloat(); break;
                    default: v.a = rng.nextFloat();
                }
            }
            state.enable(0);
            state.enable(1);
            state.colors(0,c[0],1,c[1],2,c[2]);
            assert GLES20.enabled == 3;
            for (int i = 0; i < 3; i++) {
                float[] v = GLES20.values[i];
                assert v[0] == c[i].r && v[1] == c[i].g && v[2] == c[i].b && v[3] == c[i].a;
            }
        }
        assert GLES20.enables == 200 && GLES20.uploads < 30000;
        System.out.println("PASS: 100000 bounds, 10000 mock draws, enables=" + GLES20.enables
                + "/20000, uploads=" + GLES20.uploads + "/30000");
    }
}
"""
}
with tempfile.TemporaryDirectory() as temp:
    for name, code in files.items():
        (Path(temp) / name).write_text(code, encoding='utf8')
    subprocess.run(['javac', '-d', temp, str(source), *files], cwd=temp, check=True)
    subprocess.run(['java', '-ea', '-cp', temp,
                    'com.live2d.sdk.cubism.framework.rendering.android.Check'], check=True)
