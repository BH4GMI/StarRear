package io.github.rearnative;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

/**
 * Interactive HSV color picker widgets:
 * - SvPlaneView: 2D Saturation (X) x Value (Y) gradient plane with live crosshair.
 * - HueBarView: Full 360-degree rainbow hue strip with draggable indicator.
 */
final class ColorPickerViews {
    private ColorPickerViews() {}

    static final class SvPlaneView extends View {
        interface Listener {
            void onSvChanged(float s, float v);
        }

        private final float dp;
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint valPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringOuter = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringInner = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clipPath = new Path();
        private final RectF rect = new RectF();

        private float hue = 220f;
        private float sat = 0.65f;
        private float val = 0.35f;
        private float lastShaderHue = -1f;
        private int lastW = 0;
        private int lastH = 0;
        private Listener listener;

        SvPlaneView(Context context) {
            super(context);
            dp = context.getResources().getDisplayMetrics().density;
            ringOuter.setStyle(Paint.Style.STROKE);
            ringOuter.setColor(0xAA000000);
            ringOuter.setStrokeWidth(3.5f * dp);
            ringInner.setStyle(Paint.Style.STROKE);
            ringInner.setColor(0xFFFFFFFF);
            ringInner.setStrokeWidth(2.0f * dp);
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setColor(0x33FFFFFF);
            borderPaint.setStrokeWidth(1.0f * dp);
        }

        void setListener(Listener l) {
            this.listener = l;
        }

        void setHsv(float h, float s, float v) {
            this.hue = Math.max(0f, Math.min(360f, h));
            this.sat = Math.max(0f, Math.min(1f, s));
            this.val = Math.max(0f, Math.min(1f, v));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            if (w != lastW || h != lastH || Math.abs(hue - lastShaderHue) > 0.25f) {
                int pureHue = Color.HSVToColor(new float[]{hue, 1f, 1f});
                fillPaint.setShader(new LinearGradient(0f, 0f, w, 0f, 0xFFFFFFFF, pureHue, Shader.TileMode.CLAMP));
                valPaint.setShader(new LinearGradient(0f, 0f, 0f, h, 0x00000000, 0xFF000000, Shader.TileMode.CLAMP));
                lastW = w;
                lastH = h;
                lastShaderHue = hue;
            }

            float r = 14f * dp;
            rect.set(0f, 0f, w, h);
            clipPath.reset();
            clipPath.addRoundRect(rect, r, r, Path.Direction.CW);

            int save = canvas.save();
            canvas.clipPath(clipPath);
            canvas.drawRect(rect, fillPaint);
            canvas.drawRect(rect, valPaint);

            float pad = 10f * dp;
            float cx = pad + sat * Math.max(1f, w - pad * 2f);
            float cy = pad + (1f - val) * Math.max(1f, h - pad * 2f);
            float markerR = 9f * dp;
            canvas.drawCircle(cx, cy, markerR, ringOuter);
            canvas.drawCircle(cx, cy, markerR, ringInner);
            canvas.restoreToCount(save);

            rect.set(0.5f * dp, 0.5f * dp, w - 0.5f * dp, h - 0.5f * dp);
            canvas.drawRoundRect(rect, r, r, borderPaint);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                float w = Math.max(1f, getWidth());
                float h = Math.max(1f, getHeight());
                float pad = 10f * dp;
                float s = (event.getX() - pad) / Math.max(1f, w - pad * 2f);
                float v = 1f - (event.getY() - pad) / Math.max(1f, h - pad * 2f);
                sat = Math.max(0f, Math.min(1f, s));
                val = Math.max(0f, Math.min(1f, v));
                invalidate();
                if (listener != null) {
                    listener.onSvChanged(sat, val);
                }
                return true;
            }
            return super.onTouchEvent(event);
        }
    }

    static final class HueBarView extends View {
        interface Listener {
            void onHueChanged(float hue);
        }

        private static final int[] RAINBOW = new int[]{
                0xFFFF0000, 0xFFFFFF00, 0xFF00FF00, 0xFF00FFFF,
                0xFF0000FF, 0xFFFF00FF, 0xFFFF0000
        };

        private final float dp;
        private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();

        private float hue = 220f;
        private int lastW = 0;
        private Listener listener;

        HueBarView(Context context) {
            super(context);
            dp = context.getResources().getDisplayMetrics().density;
            thumbStroke.setStyle(Paint.Style.STROKE);
            thumbStroke.setColor(0xFFFFFFFF);
            thumbStroke.setStrokeWidth(2.6f * dp);
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setColor(0x33FFFFFF);
            borderPaint.setStrokeWidth(1.0f * dp);
        }

        void setListener(Listener l) {
            this.listener = l;
        }

        void setHue(float h) {
            this.hue = Math.max(0f, Math.min(360f, h));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            float padH = 10f * dp;
            float barH = 22f * dp;
            float top = (h - barH) * 0.5f;
            float r = barH * 0.5f;

            if (w != lastW) {
                barPaint.setShader(new LinearGradient(padH, 0f, Math.max(padH + 1f, w - padH), 0f,
                        RAINBOW, null, Shader.TileMode.CLAMP));
                lastW = w;
            }

            rect.set(padH, top, w - padH, top + barH);
            canvas.drawRoundRect(rect, r, r, barPaint);
            canvas.drawRoundRect(rect, r, r, borderPaint);

            float cx = padH + (hue / 360f) * Math.max(1f, w - padH * 2f);
            float cy = h * 0.5f;
            float thumbR = barH * 0.56f;
            thumbFill.setColor(Color.HSVToColor(new float[]{hue, 1f, 1f}));
            canvas.drawCircle(cx, cy, thumbR, thumbFill);
            canvas.drawCircle(cx, cy, thumbR, thumbStroke);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                float w = Math.max(1f, getWidth());
                float padH = 10f * dp;
                float frac = (event.getX() - padH) / Math.max(1f, w - padH * 2f);
                hue = Math.max(0f, Math.min(360f, frac * 360f));
                invalidate();
                if (listener != null) {
                    listener.onHueChanged(hue);
                }
                return true;
            }
            return super.onTouchEvent(event);
        }
    }
}
