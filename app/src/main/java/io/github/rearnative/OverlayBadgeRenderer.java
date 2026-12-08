package io.github.rearnative;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.opengl.GLES20;
import android.opengl.GLUtils;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Calendar;
import java.util.Locale;

/**
 * Lightweight OpenGL ES 2.0 HUD overlay renderer for Name and Time badges.
 * Re-rasterizes to a texture only when text, minute, color, scale, position, or viewport changes.
 */
final class OverlayBadgeRenderer {
    private static final String VS =
            "attribute vec2 aPos;\n"
                    + "attribute vec2 aTex;\n"
                    + "varying vec2 vTex;\n"
                    + "void main() {\n"
                    + "  gl_Position = vec4(aPos, 0.0, 1.0);\n"
                    + "  vTex = aTex;\n"
                    + "}\n";

    private static final String FS =
            "precision mediump float;\n"
                    + "varying vec2 vTex;\n"
                    + "uniform sampler2D uTex;\n"
                    + "uniform float uBrightness;\n"
                    + "void main() {\n"
                    + "  vec4 c = texture2D(uTex, vTex);\n"
                    + "  gl_FragColor = vec4(c.rgb * uBrightness, c.a);\n"
                    + "}\n";

    private static final float[] QUAD = {
            -1f, -1f, 0f, 1f,
             1f, -1f, 1f, 1f,
            -1f,  1f, 0f, 0f,
             1f,  1f, 1f, 0f
    };

    private final FloatBuffer quadBuf;
    private int prog = 0;
    private int locPos = -1;
    private int locTex = -1;
    private int locUTex = -1;
    private int locUBright = -1;
    private int texId = 0;
    private boolean lastShowName = false;
    private String lastNameText = "";
    private int lastNameColor = 0;
    private int lastNameScale100 = 0;
    private int lastNameX100 = 0;
    private int lastNameY100 = 0;
    private boolean lastShowTime = false;
    private String lastTimeText = "";
    private int lastTimeColor = 0;
    private int lastTimeScale100 = 0;
    private int lastTimeX100 = 0;
    private int lastTimeY100 = 0;
    private String lastBakeSub = "";
    private long cachedMinuteBucket = -1L;
    private String cachedTimeText = "";

    OverlayBadgeRenderer() {
        quadBuf = ByteBuffer.allocateDirect(QUAD.length * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        quadBuf.put(QUAD).position(0);
    }

    void draw(RearConfig cfg, String defaultCharName, String bakeSubtitle, int viewW, int viewH,
              float brightness, boolean showNameAndTime) {
        boolean hasBakeSub = bakeSubtitle != null && !bakeSubtitle.isEmpty();
        boolean showName = showNameAndTime && cfg.badgeNameEnabled;
        boolean showTime = showNameAndTime && cfg.badgeTimeEnabled;
        if (!showName && !showTime && !hasBakeSub) {
            return;
        }
        if (viewW <= 0 || viewH <= 0) return;

        String nameText = "";
        if (showName) {
            nameText = cfg.badgeText.isEmpty()
                    ? (defaultCharName == null || defaultCharName.isEmpty() ? "CHIHAYA ANON" : defaultCharName)
                    : cfg.badgeText;
        }

        String timeText = "";
        if (showTime) {
            long minBucket = System.currentTimeMillis() / 60000L;
            if (minBucket != cachedMinuteBucket) {
                cachedMinuteBucket = minBucket;
                Calendar cal = Calendar.getInstance();
                cachedTimeText = String.format(Locale.US, "%02d:%02d",
                        cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE));
            }
            timeText = cachedTimeText;
        }

        String sub = hasBakeSub ? bakeSubtitle : "";
        int nameScale100 = Math.round(cfg.badgeNameScale * 100f);
        int nameX100 = Math.round(cfg.badgeNameX * 100f);
        int nameY100 = Math.round(cfg.badgeNameY * 100f);
        int timeScale100 = Math.round(cfg.badgeTimeScale * 100f);
        int timeX100 = Math.round(cfg.badgeTimeX * 100f);
        int timeY100 = Math.round(cfg.badgeTimeY * 100f);

        boolean dirty = texId == 0
                || showName != lastShowName
                || showTime != lastShowTime
                || cfg.badgeNameColor != lastNameColor
                || nameScale100 != lastNameScale100
                || nameX100 != lastNameX100
                || nameY100 != lastNameY100
                || cfg.badgeTimeColor != lastTimeColor
                || timeScale100 != lastTimeScale100
                || timeX100 != lastTimeX100
                || timeY100 != lastTimeY100
                || !nameText.equals(lastNameText)
                || !timeText.equals(lastTimeText)
                || !sub.equals(lastBakeSub);

        if (dirty) {
            uploadBadgeTexture(cfg, nameText, timeText, sub, 904, 572);
            lastShowName = showName;
            lastNameText = nameText;
            lastNameColor = cfg.badgeNameColor;
            lastNameScale100 = nameScale100;
            lastNameX100 = nameX100;
            lastNameY100 = nameY100;
            lastShowTime = showTime;
            lastTimeText = timeText;
            lastTimeColor = cfg.badgeTimeColor;
            lastTimeScale100 = timeScale100;
            lastTimeX100 = timeX100;
            lastTimeY100 = timeY100;
            lastBakeSub = sub;
        }
        if (texId == 0) return;

        int p = ensureProgram();
        if (p == 0) return;

        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES20.glUseProgram(p);

        quadBuf.position(0);
        GLES20.glEnableVertexAttribArray(locPos);
        GLES20.glVertexAttribPointer(locPos, 2, GLES20.GL_FLOAT, false, 16, quadBuf);
        quadBuf.position(2);
        GLES20.glEnableVertexAttribArray(locTex);
        GLES20.glVertexAttribPointer(locTex, 2, GLES20.GL_FLOAT, false, 16, quadBuf);

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId);
        GLES20.glUniform1i(locUTex, 0);
        GLES20.glUniform1f(locUBright, brightness);

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        GLES20.glDisableVertexAttribArray(locPos);
        GLES20.glDisableVertexAttribArray(locTex);
        GLES20.glUseProgram(0);
    }

    private void uploadBadgeTexture(RearConfig cfg, String nameText, String timeText, String bakeSubtitle, int viewW, int viewH) {
        // Render at capped resolution (max 904px wide) so preview and rear screen look identical & sharp.
        float scale = Math.min(1.0f, 904.0f / Math.max(1, viewW));
        int bw = Math.max(64, Math.round(viewW * scale));
        int bh = Math.max(64, Math.round(viewH * scale));

        Bitmap bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        c.drawColor(Color.TRANSPARENT);

        if (cfg.badgeNameEnabled && !nameText.isEmpty()) {
            drawPillBadge(c, bw, bh, nameText, cfg.badgeNameColor, cfg.badgeNameScale,
                    cfg.badgeNameX, cfg.badgeNameY, false);
        }
        if (cfg.badgeTimeEnabled && !timeText.isEmpty()) {
            drawPillBadge(c, bw, bh, timeText, cfg.badgeTimeColor, cfg.badgeTimeScale,
                    cfg.badgeTimeX, cfg.badgeTimeY, true);
        }
        if (bakeSubtitle != null && !bakeSubtitle.isEmpty()) {
            drawBottomRightSubtitle(c, bw, bh, bakeSubtitle);
        }

        if (texId == 0) {
            int[] ids = new int[1];
            GLES20.glGenTextures(1, ids, 0);
            texId = ids[0];
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        bmp.recycle();
    }

    private static void drawBottomRightSubtitle(Canvas c, int bw, int bh, String text) {
        float textPx = Math.max(18f, bh * 0.036f);
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setTextSize(textPx);
        tp.setTypeface(Typeface.MONOSPACE);
        tp.setColor(0xEEFFFFFF);
        tp.setTextAlign(Paint.Align.RIGHT);

        float padX = textPx * 0.55f;
        float padY = textPx * 0.30f;
        float tw = tp.measureText(text);
        Paint.FontMetrics fm = tp.getFontMetrics();
        float th = fm.descent - fm.ascent;
        float margin = Math.max(12f, bh * 0.035f);
        float right = bw - margin;
        float bottom = bh - margin;
        RectF bgRect = new RectF(right - tw - padX * 2f, bottom - th - padY * 2f, right, bottom);

        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(0x88000000);
        c.drawRoundRect(bgRect, th * 0.45f, th * 0.45f, bg);

        float baseline = bgRect.centerY() - (fm.ascent + fm.descent) * 0.5f;
        c.drawText(text, right - padX, baseline, tp);
    }

    private static void drawPillBadge(
            Canvas c, int bw, int bh,
            String text, int bgColor, float badgeScale, float normX, float normY, boolean isTime) {
        float baseTextPx = bh * (isTime ? 0.088f : 0.056f) * badgeScale;
        Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        textPaint.setTextSize(baseTextPx);
        textPaint.setTypeface(isTime ? Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                : Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        textPaint.setTextAlign(Paint.Align.CENTER);

        // Choose light or dark text based on background luminance for legibility
        float lum = (0.299f * Color.red(bgColor) + 0.587f * Color.green(bgColor) + 0.114f * Color.blue(bgColor)) / 255f;
        textPaint.setColor(lum > 0.62f ? 0xFF14141A : 0xFFF5F6FA);

        float textW = textPaint.measureText(text);
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float textH = fm.descent - fm.ascent;

        float padH = baseTextPx * 0.65f;
        float padV = baseTextPx * 0.34f;
        float pillW = textW + padH * 2f;
        float pillH = textH + padV * 2f;

        float cx = normX * bw;
        float cy = normY * bh;
        // Clamp center so pill stays inside viewport
        float halfW = pillW * 0.5f;
        float halfH = pillH * 0.5f;
        cx = Math.max(halfW + 4f, Math.min(bw - halfW - 4f, cx));
        cy = Math.max(halfH + 4f, Math.min(bh - halfH - 4f, cy));

        RectF rect = new RectF(cx - halfW, cy - halfH, cx + halfW, cy + halfH);
        float radius = pillH * 0.48f;

        Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        bgPaint.setColor((bgColor & 0x00FFFFFF) | 0xCC000000); // ~80% opacity sleek pill
        c.drawRoundRect(rect, radius, radius, bgPaint);

        Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(Math.max(1.5f, bh * 0.003f));
        strokePaint.setColor(lum > 0.62f ? 0x33000000 : 0x33FFFFFF);
        c.drawRoundRect(rect, radius, radius, strokePaint);

        float baseline = cy - (fm.ascent + fm.descent) * 0.5f;
        c.drawText(text, cx, baseline, textPaint);
    }

    void release() {
        if (texId != 0) {
            int[] arr = {texId};
            try { GLES20.glDeleteTextures(1, arr, 0); } catch (Throwable ignored) {}
            texId = 0;
        }
        if (prog != 0) {
            try { GLES20.glDeleteProgram(prog); } catch (Throwable ignored) {}
            prog = 0;
        }
        lastNameText = "";
        lastTimeText = "";
        lastBakeSub = "";
        lastShowName = false;
        lastShowTime = false;
    }

    private int ensureProgram() {
        if (prog != 0) return prog;
        int vs = compile(GLES20.GL_VERTEX_SHADER, VS);
        int fs = compile(GLES20.GL_FRAGMENT_SHADER, FS);
        if (vs == 0 || fs == 0) return 0;
        prog = GLES20.glCreateProgram();
        GLES20.glAttachShader(prog, vs);
        GLES20.glAttachShader(prog, fs);
        GLES20.glLinkProgram(prog);
        GLES20.glDeleteShader(vs);
        GLES20.glDeleteShader(fs);
        locPos = GLES20.glGetAttribLocation(prog, "aPos");
        locTex = GLES20.glGetAttribLocation(prog, "aTex");
        locUTex = GLES20.glGetUniformLocation(prog, "uTex");
        locUBright = GLES20.glGetUniformLocation(prog, "uBrightness");
        return prog;
    }

    private static int compile(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        return s;
    }
}
