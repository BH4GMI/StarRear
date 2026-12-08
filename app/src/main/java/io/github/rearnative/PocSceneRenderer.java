package io.github.rearnative;

import android.opengl.GLES20;
import android.view.MotionEvent;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Lightweight OpenGL ES 2.0 POC scene:
 * - Renders only the visible area to the right of the 296px rear camera cutout.
 * - Active (30fps): cyan ring + smooth rotating arc.
 * - AOD (10fps): dim amber ring + slow rotating arc.
 * - Touch: pink ripple at tap point.
 */
public final class PocSceneRenderer implements SceneRenderer {
    private static final int CAMERA_CUTOUT_PX = 296;

    private static final String VERTEX_SHADER =
            "attribute vec2 aPos;\n" +
            "varying vec2 vUv;\n" +
            "void main() {\n" +
            "  vUv = aPos * 0.5 + 0.5;\n" +
            "  gl_Position = vec4(aPos, 0.0, 1.0);\n" +
            "}\n";

    private static final String FRAGMENT_SHADER =
            "precision mediump float;\n" +
            "varying vec2 vUv;\n" +
            "uniform vec2 uRes;\n" +
            "uniform float uTime;\n" +
            "uniform float uIsAod;\n" +
            "uniform vec2 uTouch;\n" +
            "uniform float uTouchAge;\n" +
            "void main() {\n" +
            "  vec2 px = vUv * uRes;\n" +
            "  vec2 center = uRes * 0.5;\n" +
            "  float minDim = min(uRes.x, uRes.y);\n" +
            "  vec2 p = (px - center) / (minDim * 0.5);\n" +
            "  float r = length(p);\n" +
            "  float ang = atan(p.y, p.x);\n" +
            "  float pulse = 0.02 * sin(uTime * 2.2);\n" +
            "  float ring = smoothstep(0.032, 0.0, abs(r - (0.58 + pulse)));\n" +
            "  float speed = mix(2.2, 1.0, uIsAod);\n" +
            "  float a = mod(ang - uTime * speed + 6.2831853, 6.2831853);\n" +
            "  float arc = smoothstep(0.06, 0.0, abs(r - 0.72)) * smoothstep(1.2, 0.0, a);\n" +
            "  float dotDist = length(p - vec2(cos(uTime * speed), sin(uTime * speed)) * 0.72);\n" +
            "  float dotGlow = smoothstep(0.09, 0.015, dotDist);\n" +
            "  vec3 baseCol = mix(vec3(0.04, 0.07, 0.11), vec3(0.02, 0.02, 0.02), uIsAod);\n" +
            "  vec3 accent = mix(vec3(0.22, 0.85, 0.96), vec3(0.75, 0.48, 0.16), uIsAod);\n" +
            "  vec3 col = baseCol + accent * (ring * 0.55 + arc * 0.9 + dotGlow * 1.1);\n" +
            "  if (uTouchAge >= 0.0 && uTouchAge < 1.2) {\n" +
            "    float td = length((px - uTouch) / (minDim * 0.5));\n" +
            "    float rippleR = uTouchAge * 0.95;\n" +
            "    float ripple = smoothstep(0.04, 0.0, abs(td - rippleR)) * (1.0 - uTouchAge / 1.2);\n" +
            "    col += vec3(1.0, 0.45, 0.72) * ripple;\n" +
            "  }\n" +
            "  float dim = mix(1.0, 0.65, uIsAod);\n" +
            "  gl_FragColor = vec4(col * dim, 1.0);\n" +
            "}\n";

    private int program = 0;
    private int aPosLoc = -1;
    private int uResLoc = -1;
    private int uTimeLoc = -1;
    private int uIsAodLoc = -1;
    private int uTouchLoc = -1;
    private int uTouchAgeLoc = -1;
    private FloatBuffer quadBuffer;

    private int viewWidth = 904;
    private int viewHeight = 572;
    private volatile float lastTouchX = -1000f;
    private volatile float lastTouchY = -1000f;
    private volatile double lastTouchTime = -10.0;
    private volatile double currentTime = 0.0;

    @Override
    public void onSurfaceCreated() {
        float[] quad = {
                -1f, -1f,
                 1f, -1f,
                -1f,  1f,
                 1f,  1f
        };
        quadBuffer = ByteBuffer.allocateDirect(quad.length * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        quadBuffer.put(quad).position(0);

        int vs = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER);
        int fs = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER);
        program = GLES20.glCreateProgram();
        GLES20.glAttachShader(program, vs);
        GLES20.glAttachShader(program, fs);
        GLES20.glLinkProgram(program);
        GLES20.glDeleteShader(vs);
        GLES20.glDeleteShader(fs);

        aPosLoc = GLES20.glGetAttribLocation(program, "aPos");
        uResLoc = GLES20.glGetUniformLocation(program, "uRes");
        uTimeLoc = GLES20.glGetUniformLocation(program, "uTime");
        uIsAodLoc = GLES20.glGetUniformLocation(program, "uIsAod");
        uTouchLoc = GLES20.glGetUniformLocation(program, "uTouch");
        uTouchAgeLoc = GLES20.glGetUniformLocation(program, "uTouchAge");
    }

    @Override
    public void onSurfaceChanged(int width, int height) {
        viewWidth = Math.max(1, width);
        viewHeight = Math.max(1, height);
    }

    @Override
    public void onDrawFrame(double timeSeconds, DisplayStateHub.RenderMode mode) {
        currentTime = timeSeconds;
        int cutout = viewWidth > CAMERA_CUTOUT_PX + 100 ? CAMERA_CUTOUT_PX : 0;
        int contentW = viewWidth - cutout;

        GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
        GLES20.glViewport(0, 0, viewWidth, viewHeight);
        GLES20.glClearColor(0f, 0f, 0f, 1f);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);

        if (program == 0) return;

        GLES20.glEnable(GLES20.GL_SCISSOR_TEST);
        GLES20.glScissor(cutout, 0, contentW, viewHeight);
        GLES20.glViewport(cutout, 0, contentW, viewHeight);

        GLES20.glUseProgram(program);
        GLES20.glUniform2f(uResLoc, (float) contentW, (float) viewHeight);
        GLES20.glUniform1f(uTimeLoc, (float) timeSeconds);
        GLES20.glUniform1f(uIsAodLoc, mode == DisplayStateHub.RenderMode.AOD ? 1.0f : 0.0f);

        float localTouchX = lastTouchX - cutout;
        float localTouchY = viewHeight - lastTouchY;
        GLES20.glUniform2f(uTouchLoc, localTouchX, localTouchY);
        GLES20.glUniform1f(uTouchAgeLoc, (float) (timeSeconds - lastTouchTime));

        GLES20.glEnableVertexAttribArray(aPosLoc);
        GLES20.glVertexAttribPointer(aPosLoc, 2, GLES20.GL_FLOAT, false, 0, quadBuffer);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisableVertexAttribArray(aPosLoc);
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
    }

    @Override
    public void onTouch(float normalizedX, float normalizedY, int actionMasked, int width, int height, long eventTime) {
        if (actionMasked == MotionEvent.ACTION_DOWN || actionMasked == MotionEvent.ACTION_MOVE) {
            lastTouchX = normalizedX * width;
            lastTouchY = normalizedY * height;
            if (actionMasked == MotionEvent.ACTION_DOWN) {
                lastTouchTime = currentTime;
            }
        }
    }

    @Override
    public void onRelease() {
        if (program != 0) {
            GLES20.glDeleteProgram(program);
            program = 0;
        }
    }

    private static int compileShader(int type, String src) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, src);
        GLES20.glCompileShader(shader);
        return shader;
    }
}
