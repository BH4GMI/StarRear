package io.github.starrear;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.BlurMaskFilter;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.os.ParcelFileDescriptor;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.Log;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Full-bleed cover art and a layered, camera-safe lyric layout.
 */
final class MusicBackdropRenderer {
    private static final String TAG = "RearNativeMusicBg";

    private static final String VS =
            "attribute vec2 aPos;\n"
                    + "attribute vec2 aTex;\n"
                    + "varying vec2 vTex;\n"
                    + "void main() {\n"
                    + "  gl_Position = vec4(aPos, 0.0, 1.0);\n"
                    + "  vTex = aTex;\n"
                    + "}\n";

    // Apple Music style fluid mesh gradient shader (domain-warped organic color blobs)
    private static final String FS_FLUID =
            "precision mediump float;\n"
                    + "varying vec2 vTex;\n"
                    + "uniform vec3 uColor1;\n"
                    + "uniform vec3 uColor2;\n"
                    + "uniform vec3 uColor3;\n"
                    + "uniform vec3 uBaseBg;\n"
                    + "uniform float uTime;\n"
                    + "uniform float uBrightness;\n"
                    + "void main() {\n"
                    + "  vec2 uv = vTex;\n"
                    + "  float t = uTime * 0.22;\n"
                    + "  // Organic liquid swirl centers\n"
                    + "  vec2 p1 = vec2(0.32 + 0.22 * sin(t * 0.9), 0.35 + 0.20 * cos(t * 0.7));\n"
                    + "  vec2 p2 = vec2(0.75 + 0.18 * cos(t * 0.8), 0.68 + 0.22 * sin(t * 1.1));\n"
                    + "  vec2 p3 = vec2(0.55 + 0.25 * sin(t * 0.6 + 2.1), 0.25 + 0.24 * cos(t * 0.85 + 1.2));\n"
                    + "  // Gentle domain warp\n"
                    + "  vec2 w = uv + 0.08 * vec2(sin(uv.y * 4.2 + t), cos(uv.x * 3.8 - t * 0.8));\n"
                    + "  float d1 = exp(-2.4 * dot(w - p1, w - p1));\n"
                    + "  float d2 = exp(-2.2 * dot(w - p2, w - p2));\n"
                    + "  float d3 = exp(-2.6 * dot(w - p3, w - p3));\n"
                    + "  float sum = d1 + d2 + d3 + 0.08;\n"
                    + "  vec3 fluid = (uColor1 * d1 + uColor2 * d2 + uColor3 * d3 + uBaseBg * 0.08) / sum;\n"
                    + "  vec2 c = uv - 0.5;\n"
                    + "  float vig = 1.0 - dot(c, c) * 0.20;\n"
                    + "  float shade = mix(0.76, 0.40, smoothstep(0.20, 0.98, vTex.x));\n"
                    + "  gl_FragColor = vec4(fluid * (uBrightness * vig * shade), 1.0);\n"
                    + "}\n";

    private static final String FS_LYRIC =
            "precision mediump float;\n"
                    + "varying vec2 vTex;\n"
                    + "uniform sampler2D uTex;\n"
                    + "uniform float uBrightness;\n"
                    + "uniform vec2 uCrop;\n"
                    + "uniform bool uCover;\n"
                    + "void main() {\n"
                    + "  vec4 c = texture2D(uTex, (vTex - 0.5) * uCrop + 0.5);\n"
                    + "  if (uCover) {\n"
                    + "    float shade = mix(0.93, 0.42, smoothstep(0.18, 1.0, vTex.x));\n"
                    + "    float edges = 1.0 - 0.20 * smoothstep(0.16, 0.55, abs(vTex.y - 0.46));\n"
                    + "    c.rgb = c.rgb * shade * edges + vec3(0.013, 0.020, 0.024);\n"
                    + "  }\n"
                    + "  gl_FragColor = vec4(c.rgb * uBrightness, c.a);\n"
                    + "}\n";

    private static final float[] QUAD = {
            -1f, -1f, 0f, 1f,
             1f, -1f, 1f, 1f,
            -1f,  1f, 0f, 0f,
             1f,  1f, 1f, 0f
    };

    private final Context context;
    private final FloatBuffer quadBuf;

    private int progFluid = 0;
    private int locFPos = -1, locFTex = -1, locC1 = -1, locC2 = -1, locC3 = -1, locBase = -1, locTime = -1, locFBright = -1;
    private final float[] pal1 = new float[]{0.25f, 0.35f, 0.65f};
    private final float[] pal2 = new float[]{0.55f, 0.22f, 0.48f};
    private final float[] pal3 = new float[]{0.14f, 0.45f, 0.52f};
    private long loadedCoverVersion = -1L;
    private int coverTexId;
    private float coverAspect = 1f;

    private int progLyric = 0;
    private int locLyricPos = -1, locLyricTex = -1, locLyricSampler = -1, locLyricBright = -1;
    private int locCrop = -1;
    private int locCover = -1;
    private int lyricTexId = 0;
    private Bitmap lyricBitmap = null;
    private DisplayStateHub.MusicWallpaper cachedLyrics;
    private int cachedLyricW = 0;
    private int cachedLyricH = 0;

    MusicBackdropRenderer(Context context) {
        this.context = context;
        quadBuf = ByteBuffer.allocateDirect(QUAD.length * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        quadBuf.put(QUAD).position(0);
    }

    void drawBackdrop(int baseBgColor, DisplayStateHub.MusicWallpaper wallpaper,
                      int viewW, int viewH, float bgBrightness, float timeSec) {
        if (viewW <= 0 || viewH <= 0) return;

        if (wallpaper.coverVersion != loadedCoverVersion) {
            loadedCoverVersion = wallpaper.coverVersion;
            deleteCoverTexture();
            if (loadedCoverVersion > 0L) uploadCoverTexture();
        }
        float aspect = (float) viewW / viewH;
        if (coverTexId != 0) {
            drawTextureQuad(coverTexId, bgBrightness,
                    Math.min(1f, aspect / coverAspect), Math.min(1f, coverAspect / aspect), false, true);
        } else {
            drawFluidQuad(baseBgColor, bgBrightness, timeSec);
        }

    }

    void drawLyrics(DisplayStateHub.MusicWallpaper wallpaper, int viewW, int viewH, float brightness) {
        if (viewW <= 0 || viewH <= 0 || (wallpaper.upper.isEmpty() && wallpaper.lower.isEmpty())) return;
        int vw = Math.max(1, viewW);
        int vh = Math.max(1, viewH);
        int bw, bh;
        if (vw >= vh) {
            bw = 904;
            bh = Math.max(64, Math.round(904f * vh / vw));
        } else {
            bh = 904;
            bw = Math.max(64, Math.round(904f * vw / vh));
        }
        boolean sizeChanged = cachedLyricW == 0 || cachedLyricH == 0
                || Math.abs(bw - cachedLyricW) > 4 || Math.abs(bh - cachedLyricH) > 4;
        if (wallpaper != cachedLyrics || lyricTexId == 0 || sizeChanged) {
            uploadLyricTexture(wallpaper, bw, bh);
            cachedLyrics = wallpaper;
        }
        if (lyricTexId != 0) drawTextureQuad(lyricTexId, brightness, 1f, 1f, true);
    }

    private void uploadCoverTexture() {
        try (ParcelFileDescriptor pfd = context.getContentResolver()
                .openFileDescriptor(RearConfigProvider.MUSIC_COVER_URI, "r")) {
            if (pfd == null) return;
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFileDescriptor(pfd.getFileDescriptor(), null, bounds);
            int sample = 1;
            while ((bounds.outWidth / sample) > 256 || (bounds.outHeight / sample) > 256) {
                sample <<= 1;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            Bitmap bmp = BitmapFactory.decodeFileDescriptor(pfd.getFileDescriptor(), null, opts);
            if (bmp == null) return;
            try {
                coverAspect = (float) bmp.getWidth() / bmp.getHeight();
                float scale = 128f / Math.max(bmp.getWidth(), bmp.getHeight());
                int w = Math.max(1, Math.round(bmp.getWidth() * scale));
                int h = Math.max(1, Math.round(bmp.getHeight() * scale));
                Bitmap small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                try {
                    new Canvas(small).drawBitmap(bmp, null, new android.graphics.Rect(0, 0, w, h),
                            new Paint(Paint.FILTER_BITMAP_FLAG));
                    int[] pixels = new int[w * h];
                    int[] temp = new int[pixels.length];
                    small.getPixels(pixels, 0, w, 0, 0, w, h);
                    for (int i = 0; i < 2; i++) {
                        blurPass(pixels, temp, w, h, true);
                        blurPass(temp, pixels, w, h, false);
                    }
                    small.setPixels(pixels, 0, w, 0, 0, w, h);
                    coverTexId = uploadTexture(0, small);
                } finally {
                    small.recycle();
                }
            } finally {
                bmp.recycle();
            }
        } catch (Throwable t) {
            Log.w(TAG, "Cover texture unavailable", t);
        }
    }

    private static void blurPass(int[] src, int[] dst, int w, int h, boolean horizontal) {
        final int radius = 2;
        final int count = 2 * radius + 1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int r = 0, g = 0, b = 0;
                for (int d = -radius; d <= radius; d++) {
                    int sx = horizontal ? Math.max(0, Math.min(w - 1, x + d)) : x;
                    int sy = horizontal ? y : Math.max(0, Math.min(h - 1, y + d));
                    int color = src[sy * w + sx];
                    r += Color.red(color);
                    g += Color.green(color);
                    b += Color.blue(color);
                }
                dst[y * w + x] = Color.rgb(r / count, g / count, b / count);
            }
        }
    }

    private void drawFluidQuad(int baseBgColor, float brightness, float timeSec) {
        if (progFluid == 0) {
            progFluid = link(VS, FS_FLUID);
            if (progFluid == 0) return;
            locFPos = GLES20.glGetAttribLocation(progFluid, "aPos");
            locFTex = GLES20.glGetAttribLocation(progFluid, "aTex");
            locC1 = GLES20.glGetUniformLocation(progFluid, "uColor1");
            locC2 = GLES20.glGetUniformLocation(progFluid, "uColor2");
            locC3 = GLES20.glGetUniformLocation(progFluid, "uColor3");
            locBase = GLES20.glGetUniformLocation(progFluid, "uBaseBg");
            locTime = GLES20.glGetUniformLocation(progFluid, "uTime");
            locFBright = GLES20.glGetUniformLocation(progFluid, "uBrightness");
        }
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glUseProgram(progFluid);

        quadBuf.position(0);
        GLES20.glEnableVertexAttribArray(locFPos);
        GLES20.glVertexAttribPointer(locFPos, 2, GLES20.GL_FLOAT, false, 16, quadBuf);
        quadBuf.position(2);
        GLES20.glEnableVertexAttribArray(locFTex);
        GLES20.glVertexAttribPointer(locFTex, 2, GLES20.GL_FLOAT, false, 16, quadBuf);

        GLES20.glUniform3f(locC1, pal1[0], pal1[1], pal1[2]);
        GLES20.glUniform3f(locC2, pal2[0], pal2[1], pal2[2]);
        GLES20.glUniform3f(locC3, pal3[0], pal3[1], pal3[2]);
        GLES20.glUniform3f(locBase,
                Color.red(baseBgColor) / 255f,
                Color.green(baseBgColor) / 255f,
                Color.blue(baseBgColor) / 255f);
        GLES20.glUniform1f(locTime, timeSec);
        GLES20.glUniform1f(locFBright, brightness);

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

        GLES20.glDisableVertexAttribArray(locFPos);
        GLES20.glDisableVertexAttribArray(locFTex);
        GLES20.glUseProgram(0);
    }

    private void uploadLyricTexture(DisplayStateHub.MusicWallpaper lyrics, int bw, int bh) {
        // Clean staggered two-line layout keeping the character center clear and avoiding left cameras.
        if (lyricBitmap == null || lyricBitmap.isRecycled()
                || lyricBitmap.getWidth() != bw || lyricBitmap.getHeight() != bh) {
            if (lyricBitmap != null && !lyricBitmap.isRecycled()) {
                try { lyricBitmap.recycle(); } catch (Throwable ignored) {}
            }
            lyricBitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        } else {
            lyricBitmap.eraseColor(Color.TRANSPARENT);
        }
        cachedLyricW = bw;
        cachedLyricH = bh;
        Canvas c = new Canvas(lyricBitmap);

        // Upper line: top-left safe zone (right of cameras, left-aligned)
        float upperX = bw * 0.345f;
        int upperW = Math.round(bw * 0.565f);
        drawLyricBlock(c, lyrics.upper, upperX, bh * 0.20f, upperW, bh, !lyrics.lowerActive, Layout.Alignment.ALIGN_NORMAL);

        // Lower line: compact staggered line below upper (right-aligned, balanced spacing)
        float lowerX = bw * 0.375f;
        int lowerW = Math.round(bw * 0.585f);
        drawLyricBlock(c, lyrics.lower, lowerX, bh * 0.43f, lowerW, bh, lyrics.lowerActive, Layout.Alignment.ALIGN_OPPOSITE);

        lyricTexId = uploadTexture(lyricTexId, lyricBitmap);
    }

    private static void drawLyricBlock(Canvas canvas, String text, float x, float y, int width,
                                       float height, boolean active, Layout.Alignment alignment) {
        if (text.isEmpty()) return;
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        paint.setColor(active ? 0xDCF5FBF8 : 0x5AD0DDD9);
        paint.setTextSize(height * (active ? 0.068f : 0.062f));
        paint.setMaskFilter(new BlurMaskFilter(height * (active ? 0.0010f : 0.0055f),
                BlurMaskFilter.Blur.NORMAL));
        if (active) {
            paint.setShadowLayer(height * 0.010f, 0f, height * 0.004f, 0x90000000);
        }
        StaticLayout layout = StaticLayout.Builder.obtain(text, 0, text.length(), paint, width)
                .setAlignment(alignment)
                .setTextDirection(android.text.TextDirectionHeuristics.FIRSTSTRONG_LTR)
                .setIncludePad(false)
                .setLineSpacing(0f, 1.04f)
                .setMaxLines(2)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build();
        int save = canvas.save();
        canvas.translate(x, y);
        layout.draw(canvas);
        canvas.restoreToCount(save);
    }

    private static int uploadTexture(int texture, Bitmap bmp) {
        if (texture == 0) {
            int[] ids = new int[1];
            GLES20.glGenTextures(1, ids, 0);
            texture = ids[0];
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        return texture;
    }

    void drawTextureQuad(int texture, float brightness, float cropX, float cropY, boolean blend) {
        drawTextureQuad(texture, brightness, cropX, cropY, blend, false);
    }

    private void drawTextureQuad(int texture, float brightness, float cropX, float cropY, boolean blend, boolean cover) {
        if (progLyric == 0) {
            progLyric = link(VS, FS_LYRIC);
            if (progLyric == 0) return;
            locLyricPos = GLES20.glGetAttribLocation(progLyric, "aPos");
            locLyricTex = GLES20.glGetAttribLocation(progLyric, "aTex");
            locLyricSampler = GLES20.glGetUniformLocation(progLyric, "uTex");
            locLyricBright = GLES20.glGetUniformLocation(progLyric, "uBrightness");
            locCrop = GLES20.glGetUniformLocation(progLyric, "uCrop");
            locCover = GLES20.glGetUniformLocation(progLyric, "uCover");
        }
        if (blend) {
            GLES20.glEnable(GLES20.GL_BLEND);
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        } else {
            GLES20.glDisable(GLES20.GL_BLEND);
        }
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
        GLES20.glUseProgram(progLyric);

        quadBuf.position(0);
        GLES20.glEnableVertexAttribArray(locLyricPos);
        GLES20.glVertexAttribPointer(locLyricPos, 2, GLES20.GL_FLOAT, false, 16, quadBuf);
        quadBuf.position(2);
        GLES20.glEnableVertexAttribArray(locLyricTex);
        GLES20.glVertexAttribPointer(locLyricTex, 2, GLES20.GL_FLOAT, false, 16, quadBuf);

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
        GLES20.glUniform1i(locLyricSampler, 0);
        GLES20.glUniform1f(locLyricBright, brightness);
        GLES20.glUniform2f(locCrop, cropX, cropY);
        GLES20.glUniform1i(locCover, cover ? 1 : 0);

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        GLES20.glDisableVertexAttribArray(locLyricPos);
        GLES20.glDisableVertexAttribArray(locLyricTex);
        GLES20.glUseProgram(0);
    }

    void releaseLyrics() {
        if (lyricTexId != 0) {
            try { GLES20.glDeleteTextures(1, new int[]{lyricTexId}, 0); } catch (Throwable ignored) {}
            lyricTexId = 0;
        }
        if (lyricBitmap != null) {
            try { lyricBitmap.recycle(); } catch (Throwable ignored) {}
            lyricBitmap = null;
        }
        cachedLyrics = null;
        cachedLyricW = 0;
        cachedLyricH = 0;
    }

    void release() {
        deleteCoverTexture();
        releaseLyrics();
        if (progFluid != 0) {
            try { GLES20.glDeleteProgram(progFluid); } catch (Throwable ignored) {}
            progFluid = 0;
        }
        if (progLyric != 0) {
            try { GLES20.glDeleteProgram(progLyric); } catch (Throwable ignored) {}
            progLyric = 0;
        }
        loadedCoverVersion = -1L;
    }

    private void deleteCoverTexture() {
        if (coverTexId == 0) return;
        GLES20.glDeleteTextures(1, new int[]{coverTexId}, 0);
        coverTexId = 0;
    }

    private static int link(String vsSrc, String fsSrc) {
        int vs = GLES20.glCreateShader(GLES20.GL_VERTEX_SHADER);
        GLES20.glShaderSource(vs, vsSrc);
        GLES20.glCompileShader(vs);
        int fs = GLES20.glCreateShader(GLES20.GL_FRAGMENT_SHADER);
        GLES20.glShaderSource(fs, fsSrc);
        GLES20.glCompileShader(fs);
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, vs);
        GLES20.glAttachShader(p, fs);
        GLES20.glLinkProgram(p);
        GLES20.glDeleteShader(vs);
        GLES20.glDeleteShader(fs);
        return p;
    }
}
