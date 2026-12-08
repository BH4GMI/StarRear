package io.github.starrear;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.os.ParcelFileDescriptor;
import android.util.Log;
import android.view.Surface;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * OpenGL ES 2.0 custom background renderer supporting center-cropped images (GL_TEXTURE_2D)
 * and muted looping videos (GL_TEXTURE_EXTERNAL_OES + MediaPlayer).
 * Automatically pauses video decoding during AOD/PAUSED while keeping the last frame dimmed.
 */
final class BackgroundMediaRenderer {
    private static final String TAG = "RearNativeBg";

    private static final String VERTEX_SHADER =
            "attribute vec2 aPos;\n"
                    + "attribute vec2 aTex;\n"
                    + "uniform mat4 uTexMatrix;\n"
                    + "uniform vec2 uUvScale;\n"
                    + "varying vec2 vTex;\n"
                    + "void main() {\n"
                    + "  gl_Position = vec4(aPos, 0.0, 1.0);\n"
                    + "  vec2 centered = (aTex - 0.5) * uUvScale + 0.5;\n"
                    + "  vTex = (uTexMatrix * vec4(centered, 0.0, 1.0)).xy;\n"
                    + "}\n";

    private static final String FRAG_2D =
            "precision mediump float;\n"
                    + "varying vec2 vTex;\n"
                    + "uniform sampler2D uTex;\n"
                    + "uniform float uBrightness;\n"
                    + "void main() {\n"
                    + "  vec4 c = texture2D(uTex, vTex);\n"
                    + "  vec2 d = vTex - 0.5;\n"
                    + "  float vig = 1.0 - dot(d, d) * 0.18;\n"
                    + "  gl_FragColor = vec4(c.rgb * (uBrightness * vig), 1.0);\n"
                    + "}\n";

    private static final String FRAG_OES =
            "#extension GL_OES_EGL_image_external : require\n"
                    + "precision mediump float;\n"
                    + "varying vec2 vTex;\n"
                    + "uniform samplerExternalOES uTex;\n"
                    + "uniform float uBrightness;\n"
                    + "void main() {\n"
                    + "  vec4 c = texture2D(uTex, vTex);\n"
                    + "  vec2 d = vTex - 0.5;\n"
                    + "  float vig = 1.0 - dot(d, d) * 0.18;\n"
                    + "  gl_FragColor = vec4(c.rgb * (uBrightness * vig), 1.0);\n"
                    + "}\n";

    private static final String FRAG_GRADIENT =
            "precision mediump float;\n"
                    + "varying vec2 vTex;\n"
                    + "uniform vec3 uColorStart;\n"
                    + "uniform vec3 uColorEnd;\n"
                    + "uniform vec2 uDir;\n"
                    + "uniform float uBrightness;\n"
                    + "void main() {\n"
                    + "  float t = clamp(dot(vTex - 0.5, uDir) + 0.5, 0.0, 1.0);\n"
                    + "  vec3 c = mix(uColorStart, uColorEnd, t);\n"
                    + "  gl_FragColor = vec4(c * uBrightness, 1.0);\n"
                    + "}\n";

    private static final String FRAG_WAVE =
            "precision mediump float;\n"
                    + "varying vec2 vTex;\n"
                    + "uniform vec3 uWaveColor;\n"
                    + "uniform float uBands[28];\n"
                    + "uniform float uBass;\n"
                    + "uniform float uBlend;\n"
                    + "uniform float uBrightness;\n"
                    + "uniform float uAspect;\n"
                    + "float sampleBand(int idx) {\n"
                    + "  float v = 0.0;\n"
                    + "  for (int i = 0; i < 28; i++) {\n"
                    + "    if (i == idx) { v = uBands[i]; break; }\n"
                    + "  }\n"
                    + "  return v;\n"
                    + "}\n"
                    + "float sdRoundedBox(vec2 p, vec2 b, float r) {\n"
                    + "  vec2 q = abs(p) - b + r;\n"
                    + "  return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;\n"
                    + "}\n"
                    + "void main() {\n"
                    + "  if (uBlend < 0.01) discard;\n"
                    + "  float y = 1.0 - vTex.y;\n"
                    + "  // Aspect-corrected glowing aurora pill bars (inspired by OLED Dynamic Island / Apple Music)\n"
                    + "  float xStart = 0.25;\n"
                    + "  float xSpan = 0.62;\n"
                    + "  float xNorm = (vTex.x - xStart) / xSpan;\n"
                    + "  if (xNorm < -0.05 || xNorm > 1.05) discard;\n"
                    + "  float centerY = 0.135;\n"
                    + "  if (abs(y - centerY) > 0.18) discard;\n"
                    + "  float barCount = 20.0;\n"
                    + "  float pos = clamp(xNorm, 0.0, 0.999) * barCount;\n"
                    + "  int bIdx = min(27, int(floor(pos)) + 4);\n"
                    + "  float barCenterX = xStart + ((floor(pos) + 0.5) / barCount) * xSpan;\n"
                    + "  float lvl = sampleBand(bIdx);\n"
                    + "  // True aspect-corrected local coordinates\n"
                    + "  vec2 localP = vec2((vTex.x - barCenterX) * uAspect, y - centerY);\n"
                    + "  float halfW = (xSpan * uAspect / barCount) * 0.23;\n"
                    + "  float halfH = 0.010 + 0.088 * lvl;\n"
                    + "  float r = min(halfW, halfH);\n"
                    + "  float dist = sdRoundedBox(localP, vec2(halfW, halfH), r);\n"
                    + "  float core = 1.0 - smoothstep(-0.002, 0.003, dist);\n"
                    + "  float bloom = (0.0075 / (abs(dist) + 0.0095)) * (0.28 + 0.72 * lvl);\n"
                    + "  float edgeFade = smoothstep(-0.02, 0.12, xNorm) * smoothstep(1.02, 0.88, xNorm);\n"
                    + "  // Subtle aurora tint shift across spectrum\n"
                    + "  vec3 accent = clamp(uWaveColor.brg * 0.35 + uWaveColor * 0.65 + vec3(0.15), 0.0, 1.0);\n"
                    + "  vec3 barCol = mix(uWaveColor, accent, clamp(xNorm, 0.0, 1.0) * 0.55);\n"
                    + "  vec3 col = mix(barCol, vec3(1.0), 0.38 * core);\n"
                    + "  float alpha = clamp(core * 0.92 + bloom * 0.42, 0.0, 0.95) * edgeFade * uBlend;\n"
                    + "  if (alpha < 0.008) discard;\n"
                    + "  gl_FragColor = vec4(col * uBrightness, alpha);\n"
                    + "}\n";

    private static final float[] QUAD_VERTS = {
            -1f, -1f, 0f, 1f,
             1f, -1f, 1f, 1f,
            -1f,  1f, 0f, 0f,
             1f,  1f, 1f, 0f
    };

    private static final float[] QUAD_VERTS_OES = {
            -1f, -1f, 0f, 0f,
             1f, -1f, 1f, 0f,
            -1f,  1f, 0f, 1f,
             1f,  1f, 1f, 1f
    };

    private static final float[] IDENTITY_MAT = {
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f
    };

    private final Context context;
    private final FloatBuffer buf2d;
    private final FloatBuffer bufOes;
    private final float[] texMatrix = new float[16];
    private final AtomicBoolean videoFrameAvailable = new AtomicBoolean(false);

    private int prog2d = 0;
    private int progOes = 0;
    private int progGrad = 0;
    private int progWave = 0;
    private int texId = 0;
    private boolean isOes = false;
    private int mediaWidth = 0;
    private int mediaHeight = 0;

    private String loadedType = RearConfig.BG_TYPE_COLOR;
    private long loadedVersion = -1L;
    private String loadedStoryFile = "";
    private boolean loadedBlur = false;
    private int loadedBlurRadius = 12;

    private int gradStartColor = 0xFF000000;
    private int gradEndColor = 0xFF30395B;
    private int gradAngle = 135;

    private SurfaceTexture videoSurfaceTexture;
    private Surface videoSurface;
    private MediaPlayer mediaPlayer;
    private volatile boolean videoPrepared = false;
    private boolean playbackActive = true;

    BackgroundMediaRenderer(Context context) {
        this.context = context;
        buf2d = ByteBuffer.allocateDirect(QUAD_VERTS.length * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        buf2d.put(QUAD_VERTS).position(0);
        bufOes = ByteBuffer.allocateDirect(QUAD_VERTS_OES.length * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        bufOes.put(QUAD_VERTS_OES).position(0);
        System.arraycopy(IDENTITY_MAT, 0, texMatrix, 0, 16);
    }

    void sync(RearConfig cfg) {
        gradStartColor = cfg.bgColor;
        gradEndColor = cfg.bgGradientEnd;
        gradAngle = cfg.bgGradientAngle;

        String wantType = cfg.bgType;
        long wantVer = cfg.bgMediaVersion;
        String wantStory = cfg.bgStoryFile;
        boolean wantBlur = cfg.bgBlurEnabled;
        int wantBlurR = cfg.bgBlurRadius;
        boolean isImageLike = RearConfig.BG_TYPE_IMAGE.equals(wantType) || RearConfig.BG_TYPE_STORY.equals(wantType);
        boolean blurChanged = isImageLike && (wantBlur != loadedBlur || (wantBlur && wantBlurR != loadedBlurRadius));
        boolean storyChanged = RearConfig.BG_TYPE_STORY.equals(wantType) && !wantStory.equals(loadedStoryFile);

        if (wantType.equals(loadedType) && wantVer == loadedVersion && !blurChanged && !storyChanged) {
            return;
        }
        releaseMedia();
        loadedType = wantType;
        loadedVersion = wantVer;
        loadedStoryFile = wantStory;
        loadedBlur = wantBlur;
        loadedBlurRadius = wantBlurR;

        if (RearConfig.BG_TYPE_IMAGE.equals(wantType)) {
            loadImage(null, wantBlur, wantBlurR);
        } else if (RearConfig.BG_TYPE_STORY.equals(wantType)) {
            loadImage(wantStory, wantBlur, wantBlurR);
        } else if (RearConfig.BG_TYPE_VIDEO.equals(wantType)) {
            loadVideo();
        }
    }

    private final Object mediaLock = new Object();

    void setPlaybackActive(boolean active) {
        synchronized (mediaLock) {
            playbackActive = active;
            MediaPlayer mp = mediaPlayer;
            if (mp == null || !videoPrepared) return;
            try {
                if (active && !mp.isPlaying()) {
                    mp.start();
                } else if (!active && mp.isPlaying()) {
                    mp.pause();
                }
            } catch (Throwable ignored) {}
        }
    }

    boolean draw(int viewWidth, int viewHeight, float brightness) {
        if (RearConfig.BG_TYPE_GRADIENT.equals(loadedType)) {
            return drawGradient(brightness);
        }
        if (texId == 0) return false;

        if (isOes) {
            if (videoSurfaceTexture != null && videoFrameAvailable.compareAndSet(true, false)) {
                try {
                    videoSurfaceTexture.updateTexImage();
                    videoSurfaceTexture.getTransformMatrix(texMatrix);
                } catch (Throwable ignored) {}
            }
            if (!videoPrepared) return false;
        }

        int prog = isOes ? ensureProgOes() : ensureProg2d();
        if (prog == 0) return false;

        float uScale = 1.0f;
        float vScale = 1.0f;
        if (mediaWidth > 0 && mediaHeight > 0 && viewWidth > 0 && viewHeight > 0) {
            float viewAspect = (float) viewWidth / (float) viewHeight;
            float mediaAspect = (float) mediaWidth / (float) mediaHeight;
            if (mediaAspect > viewAspect) {
                uScale = viewAspect / mediaAspect;
            } else {
                vScale = mediaAspect / viewAspect;
            }
        }

        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glUseProgram(prog);

        int aPos = GLES20.glGetAttribLocation(prog, "aPos");
        int aTex = GLES20.glGetAttribLocation(prog, "aTex");
        int uTexMatrix = GLES20.glGetUniformLocation(prog, "uTexMatrix");
        int uUvScale = GLES20.glGetUniformLocation(prog, "uUvScale");
        int uBrightness = GLES20.glGetUniformLocation(prog, "uBrightness");
        int uTex = GLES20.glGetUniformLocation(prog, "uTex");

        FloatBuffer buf = isOes ? bufOes : buf2d;
        buf.position(0);
        GLES20.glEnableVertexAttribArray(aPos);
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, buf);
        buf.position(2);
        GLES20.glEnableVertexAttribArray(aTex);
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 16, buf);

        GLES20.glUniformMatrix4fv(uTexMatrix, 1, false, isOes ? texMatrix : IDENTITY_MAT, 0);
        GLES20.glUniform2f(uUvScale, uScale, vScale);
        GLES20.glUniform1f(uBrightness, brightness);

        int target = isOes ? GLES11Ext.GL_TEXTURE_EXTERNAL_OES : GLES20.GL_TEXTURE_2D;
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(target, texId);
        GLES20.glUniform1i(uTex, 0);

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

        GLES20.glBindTexture(target, 0);
        GLES20.glDisableVertexAttribArray(aPos);
        GLES20.glDisableVertexAttribArray(aTex);
        GLES20.glUseProgram(0);
        return true;
    }

    void release() {
        releaseMedia();
        if (prog2d != 0) {
            GLES20.glDeleteProgram(prog2d);
            prog2d = 0;
        }
        if (progOes != 0) {
            GLES20.glDeleteProgram(progOes);
            progOes = 0;
        }
        if (progGrad != 0) {
            GLES20.glDeleteProgram(progGrad);
            progGrad = 0;
        }
        if (progWave != 0) {
            GLES20.glDeleteProgram(progWave);
            progWave = 0;
        }
        loadedType = RearConfig.BG_TYPE_COLOR;
        loadedVersion = -1L;
        loadedStoryFile = "";
    }

    void drawWave(int waveColor, float[] bands, float bass, float blend, float brightness, int viewWidth, int viewHeight) {
        if (blend < 0.01f || bands == null || bands.length < 28) return;
        if (progWave == 0) {
            progWave = linkProgram(VERTEX_SHADER, FRAG_WAVE);
        }
        if (progWave == 0) return;

        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glUseProgram(progWave);

        int aPos = GLES20.glGetAttribLocation(progWave, "aPos");
        int aTex = GLES20.glGetAttribLocation(progWave, "aTex");
        int uTexMatrix = GLES20.glGetUniformLocation(progWave, "uTexMatrix");
        int uUvScale = GLES20.glGetUniformLocation(progWave, "uUvScale");
        int uWaveColor = GLES20.glGetUniformLocation(progWave, "uWaveColor");
        int uBands = GLES20.glGetUniformLocation(progWave, "uBands");
        int uBass = GLES20.glGetUniformLocation(progWave, "uBass");
        int uBlend = GLES20.glGetUniformLocation(progWave, "uBlend");
        int uBrightness = GLES20.glGetUniformLocation(progWave, "uBrightness");
        int uAspect = GLES20.glGetUniformLocation(progWave, "uAspect");

        buf2d.position(0);
        GLES20.glEnableVertexAttribArray(aPos);
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, buf2d);
        buf2d.position(2);
        GLES20.glEnableVertexAttribArray(aTex);
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 16, buf2d);

        GLES20.glUniformMatrix4fv(uTexMatrix, 1, false, IDENTITY_MAT, 0);
        GLES20.glUniform2f(uUvScale, 1f, 1f);
        GLES20.glUniform3f(uWaveColor,
                Color.red(waveColor) / 255f,
                Color.green(waveColor) / 255f,
                Color.blue(waveColor) / 255f);
        GLES20.glUniform1fv(uBands, 28, bands, 0);
        GLES20.glUniform1f(uBass, bass);
        GLES20.glUniform1f(uBlend, blend);
        GLES20.glUniform1f(uBrightness, brightness);
        GLES20.glUniform1f(uAspect, (float) Math.max(1, viewWidth) / (float) Math.max(1, viewHeight));

        // The wave shader discards outside x=[0.219, 0.901] and y=[0, 0.315] (GL bottom origin).
        // Keep a guard band so scissoring only removes pixels that are already discarded.
        int left = viewWidth / 5;
        int right = viewWidth - viewWidth / 12;
        int top = viewHeight / 3 + 1;
        GLES20.glScissor(left, 0, right - left, top);
        GLES20.glEnable(GLES20.GL_SCISSOR_TEST);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST);

        GLES20.glDisableVertexAttribArray(aPos);
        GLES20.glDisableVertexAttribArray(aTex);
        GLES20.glUseProgram(0);
    }

    private boolean drawGradient(float brightness) {
        int prog = ensureProgGrad();
        if (prog == 0) return false;

        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glUseProgram(prog);

        int aPos = GLES20.glGetAttribLocation(prog, "aPos");
        int aTex = GLES20.glGetAttribLocation(prog, "aTex");
        int uTexMatrix = GLES20.glGetUniformLocation(prog, "uTexMatrix");
        int uUvScale = GLES20.glGetUniformLocation(prog, "uUvScale");
        int uColorStart = GLES20.glGetUniformLocation(prog, "uColorStart");
        int uColorEnd = GLES20.glGetUniformLocation(prog, "uColorEnd");
        int uDir = GLES20.glGetUniformLocation(prog, "uDir");
        int uBrightness = GLES20.glGetUniformLocation(prog, "uBrightness");

        buf2d.position(0);
        GLES20.glEnableVertexAttribArray(aPos);
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, buf2d);
        buf2d.position(2);
        GLES20.glEnableVertexAttribArray(aTex);
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 16, buf2d);

        GLES20.glUniformMatrix4fv(uTexMatrix, 1, false, IDENTITY_MAT, 0);
        GLES20.glUniform2f(uUvScale, 1f, 1f);
        GLES20.glUniform3f(uColorStart,
                Color.red(gradStartColor) / 255f,
                Color.green(gradStartColor) / 255f,
                Color.blue(gradStartColor) / 255f);
        GLES20.glUniform3f(uColorEnd,
                Color.red(gradEndColor) / 255f,
                Color.green(gradEndColor) / 255f,
                Color.blue(gradEndColor) / 255f);

        // CSS linear-gradient angle: 90=left->right, 180=top->bottom, 135=top-left->bottom-right, 45=bottom-left->top-right
        double rad = Math.toRadians(gradAngle);
        float dx = (float) Math.sin(rad);
        float dy = (float) -Math.cos(rad);
        GLES20.glUniform2f(uDir, dx, dy);
        GLES20.glUniform1f(uBrightness, brightness);

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

        GLES20.glDisableVertexAttribArray(aPos);
        GLES20.glDisableVertexAttribArray(aTex);
        GLES20.glUseProgram(0);
        return true;
    }

    private int ensureProgGrad() {
        if (progGrad == 0) {
            progGrad = linkProgram(VERTEX_SHADER, FRAG_GRADIENT);
        }
        return progGrad;
    }

    private void releaseMedia() {
        MediaPlayer mpToRelease;
        synchronized (mediaLock) {
            videoPrepared = false;
            mpToRelease = mediaPlayer;
            mediaPlayer = null;
            mediaWidth = 0;
            mediaHeight = 0;
        }
        videoFrameAvailable.set(false);
        if (mpToRelease != null) {
            try { mpToRelease.stop(); } catch (Throwable ignored) {}
            try { mpToRelease.release(); } catch (Throwable ignored) {}
        }
        if (videoSurface != null) {
            try { videoSurface.release(); } catch (Throwable ignored) {}
            videoSurface = null;
        }
        if (videoSurfaceTexture != null) {
            try { videoSurfaceTexture.release(); } catch (Throwable ignored) {}
            videoSurfaceTexture = null;
        }
        if (texId != 0) {
            int[] arr = {texId};
            try { GLES20.glDeleteTextures(1, arr, 0); } catch (Throwable ignored) {}
            texId = 0;
        }
        isOes = false;
    }

    private static Bitmap decodeDownsampled(String path, int maxDim) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, bounds);
        int sample = 1;
        while ((bounds.outWidth / sample) > maxDim || (bounds.outHeight / sample) > maxDim) {
            sample <<= 1;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeFile(path, opts);
    }

    private static Bitmap decodeDownsampled(java.io.FileDescriptor fd, int maxDim) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFileDescriptor(fd, null, bounds);
        int sample = 1;
        while ((bounds.outWidth / sample) > maxDim || (bounds.outHeight / sample) > maxDim) {
            sample <<= 1;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeFileDescriptor(fd, null, opts);
    }

    private void loadImage(String storyFileName, boolean blur, int blurRadius) {
        Bitmap bmp = null;
        ParcelFileDescriptor pfd = null;
        try {
            if (storyFileName != null && !storyFileName.isEmpty()) {
                File f = new File(CharacterPack.getBackgroundsDir(context), storyFileName);
                if (!f.isFile()) {
                    f = CharacterPack.ensureAssetFileFromProvider(context, "backgrounds/" + storyFileName);
                }
                if (f.isFile()) {
                    bmp = decodeDownsampled(f.getAbsolutePath(), 1024);
                }
            } else {
                pfd = context.getContentResolver().openFileDescriptor(RearConfigProvider.BG_IMAGE_URI, "r");
                if (pfd != null) {
                    bmp = decodeDownsampled(pfd.getFileDescriptor(), 1024);
                }
            }
            if (bmp == null) {
                Log.w(TAG, "Custom background image unavailable");
                return;
            }
            if (blur) {
                Bitmap blurred = createFastBlurredBitmap(bmp, blurRadius);
                if (blurred != null && blurred != bmp) {
                    bmp.recycle();
                    bmp = blurred;
                }
            }
            int[] ids = new int[1];
            GLES20.glGenTextures(1, ids, 0);
            texId = ids[0];
            isOes = false;
            mediaWidth = bmp.getWidth();
            mediaHeight = bmp.getHeight();
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
            Log.i(TAG, "Loaded custom background image: " + mediaWidth + "x" + mediaHeight);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to load custom background image", t);
            releaseMedia();
        } finally {
            if (bmp != null) bmp.recycle();
            if (pfd != null) {
                try { pfd.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private void loadVideo() {
        ParcelFileDescriptor pfd = null;
        try {
            pfd = context.getContentResolver().openFileDescriptor(RearConfigProvider.BG_VIDEO_URI, "r");
            if (pfd == null) {
                Log.w(TAG, "Custom background video URI unavailable");
                return;
            }

            int[] ids = new int[1];
            GLES20.glGenTextures(1, ids, 0);
            texId = ids[0];
            isOes = true;
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0);

            videoSurfaceTexture = new SurfaceTexture(texId);
            videoSurfaceTexture.setOnFrameAvailableListener(new SurfaceTexture.OnFrameAvailableListener() {
                @Override
                public void onFrameAvailable(SurfaceTexture surfaceTexture) {
                    videoFrameAvailable.set(true);
                }
            });
            videoSurface = new Surface(videoSurfaceTexture);

            final MediaPlayer mpNew = new MediaPlayer();
            synchronized (mediaLock) {
                mediaPlayer = mpNew;
            }
            mpNew.setDataSource(pfd.getFileDescriptor());
            mpNew.setSurface(videoSurface);
            mpNew.setLooping(true);
            mpNew.setVolume(0f, 0f);
            mpNew.setOnVideoSizeChangedListener(new MediaPlayer.OnVideoSizeChangedListener() {
                @Override
                public void onVideoSizeChanged(MediaPlayer mp, int width, int height) {
                    synchronized (mediaLock) {
                        if (mp == mediaPlayer && width > 0 && height > 0) {
                            mediaWidth = width;
                            mediaHeight = height;
                        }
                    }
                }
            });
            mpNew.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mp) {
                    synchronized (mediaLock) {
                        if (mp != mediaPlayer) return;
                        mediaWidth = mp.getVideoWidth();
                        mediaHeight = mp.getVideoHeight();
                        videoPrepared = true;
                        if (playbackActive) {
                            try { mp.start(); } catch (Throwable ignored) {}
                        }
                        Log.i(TAG, "Custom background video ready: " + mediaWidth + "x" + mediaHeight);
                    }
                }
            });
            mpNew.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    Log.w(TAG, "Custom background video error: " + what + "/" + extra);
                    return true;
                }
            });
            mpNew.prepareAsync();
        } catch (Throwable t) {
            Log.w(TAG, "Failed to load custom background video", t);
            releaseMedia();
        } finally {
            if (pfd != null) {
                try { pfd.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private int ensureProg2d() {
        if (prog2d == 0) prog2d = linkProgram(VERTEX_SHADER, FRAG_2D);
        return prog2d;
    }

    private int ensureProgOes() {
        if (progOes == 0) progOes = linkProgram(VERTEX_SHADER, FRAG_OES);
        return progOes;
    }

    private static int linkProgram(String vsSrc, String fsSrc) {
        int vs = compileShader(GLES20.GL_VERTEX_SHADER, vsSrc);
        int fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fsSrc);
        if (vs == 0 || fs == 0) return 0;
        int prog = GLES20.glCreateProgram();
        GLES20.glAttachShader(prog, vs);
        GLES20.glAttachShader(prog, fs);
        GLES20.glLinkProgram(prog);
        GLES20.glDeleteShader(vs);
        GLES20.glDeleteShader(fs);
        int[] linkStatus = new int[1];
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0);
        if (linkStatus[0] == 0) {
            Log.e(TAG, "Program link failed: " + GLES20.glGetProgramInfoLog(prog));
            GLES20.glDeleteProgram(prog);
            return 0;
        }
        return prog;
    }

    private static Bitmap createFastBlurredBitmap(Bitmap src, int blurStrength) {
        int maxEdge = 240;
        int w = src.getWidth();
        int h = src.getHeight();
        float scale = Math.min(1.0f, (float) maxEdge / Math.max(w, h));
        int bw = Math.max(8, Math.round(w * scale));
        int bh = Math.max(8, Math.round(h * scale));
        Bitmap small = Bitmap.createScaledBitmap(src, bw, bh, true);
        if (small.getConfig() != Bitmap.Config.ARGB_8888) {
            Bitmap copy = small.copy(Bitmap.Config.ARGB_8888, true);
            if (small != src) small.recycle();
            small = copy;
        } else if (small == src) {
            small = src.copy(Bitmap.Config.ARGB_8888, true);
        }

        int radius = blurStrength <= 8 ? 3 : (blurStrength <= 16 ? 6 : 11);
        int[] pix = new int[bw * bh];
        int[] tmp = new int[bw * bh];
        small.getPixels(pix, 0, bw, 0, 0, bw, bh);

        for (int pass = 0; pass < 2; pass++) {
            boxBlurH(pix, tmp, bw, bh, radius);
            boxBlurV(tmp, pix, bw, bh, radius);
        }
        small.setPixels(pix, 0, bw, 0, 0, bw, bh);
        return small;
    }

    private static void boxBlurH(int[] src, int[] dst, int w, int h, int r) {
        int div = r * 2 + 1;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            int rSum = 0, gSum = 0, bSum = 0;
            for (int i = -r; i <= r; i++) {
                int x = Math.max(0, Math.min(w - 1, i));
                int c = src[row + x];
                rSum += (c >> 16) & 0xFF;
                gSum += (c >> 8) & 0xFF;
                bSum += c & 0xFF;
            }
            for (int x = 0; x < w; x++) {
                dst[row + x] = 0xFF000000 | ((rSum / div) << 16) | ((gSum / div) << 8) | (bSum / div);
                int addX = Math.min(w - 1, x + r + 1);
                int subX = Math.max(0, x - r);
                int cAdd = src[row + addX];
                int cSub = src[row + subX];
                rSum += ((cAdd >> 16) & 0xFF) - ((cSub >> 16) & 0xFF);
                gSum += ((cAdd >> 8) & 0xFF) - ((cSub >> 8) & 0xFF);
                bSum += (cAdd & 0xFF) - (cSub & 0xFF);
            }
        }
    }

    private static void boxBlurV(int[] src, int[] dst, int w, int h, int r) {
        int div = r * 2 + 1;
        for (int x = 0; x < w; x++) {
            int rSum = 0, gSum = 0, bSum = 0;
            for (int i = -r; i <= r; i++) {
                int y = Math.max(0, Math.min(h - 1, i));
                int c = src[y * w + x];
                rSum += (c >> 16) & 0xFF;
                gSum += (c >> 8) & 0xFF;
                bSum += c & 0xFF;
            }
            for (int y = 0; y < h; y++) {
                dst[y * w + x] = 0xFF000000 | ((rSum / div) << 16) | ((gSum / div) << 8) | (bSum / div);
                int addY = Math.min(h - 1, y + r + 1);
                int subY = Math.max(0, y - r);
                int cAdd = src[addY * w + x];
                int cSub = src[subY * w + x];
                rSum += ((cAdd >> 16) & 0xFF) - ((cSub >> 16) & 0xFF);
                gSum += ((cAdd >> 8) & 0xFF) - ((cSub >> 8) & 0xFF);
                bSum += (cAdd & 0xFF) - (cSub & 0xFF);
            }
        }
    }

    private static int compileShader(int type, String src) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, src);
        GLES20.glCompileShader(shader);
        int[] compiled = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0);
        if (compiled[0] == 0) {
            Log.e(TAG, "Shader compile failed: " + GLES20.glGetShaderInfoLog(shader));
            GLES20.glDeleteShader(shader);
            return 0;
        }
        return shader;
    }
}
