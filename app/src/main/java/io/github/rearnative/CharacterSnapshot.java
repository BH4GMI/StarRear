package io.github.rearnative;

import android.opengl.GLES20;
import android.util.Log;

/** A transparent Live2D layer owned by the current EGL context. */
final class CharacterSnapshot {
    private final int[] glValue = new int[1];
    private final int[] viewport = new int[4];
    private int framebuffer;
    private int texture;
    private int width;
    private int height;
    private int previousFramebuffer;
    private boolean ready;

    boolean matches(int w, int h) {
        return ready && w == width && h == height;
    }

    void invalidate() {
        ready = false;
    }

    boolean begin(int w, int h) {
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, glValue, 0);
        previousFramebuffer = glValue[0];
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, viewport, 0);
        if (framebuffer == 0 || width != w || height != h) {
            release();
            width = w;
            height = h;
            GLES20.glGenTextures(1, glValue, 0);
            texture = glValue[0];
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0,
                    GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
            GLES20.glGenFramebuffers(1, glValue, 0);
            framebuffer = glValue[0];
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer);
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                    GLES20.GL_TEXTURE_2D, texture, 0);
            if (framebuffer == 0 || texture == 0
                    || GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) != GLES20.GL_FRAMEBUFFER_COMPLETE) {
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, previousFramebuffer);
                release();
                return false;
            }
        } else {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer);
        }
        GLES20.glViewport(0, 0, w, h);
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
        GLES20.glColorMask(true, true, true, true);
        GLES20.glClearColor(0f, 0f, 0f, 0f);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        return true;
    }

    void end(boolean complete) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, previousFramebuffer);
        GLES20.glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        ready = complete;
        if (ready) Log.d("RearNative", "Root character snapshot captured: " + width + "x" + height);
    }

    int texture() {
        return texture;
    }

    void release() {
        invalidate();
        if (framebuffer != 0) {
            glValue[0] = framebuffer;
            GLES20.glDeleteFramebuffers(1, glValue, 0);
            framebuffer = 0;
        }
        if (texture != 0) {
            glValue[0] = texture;
            GLES20.glDeleteTextures(1, glValue, 0);
            texture = 0;
        }
    }
}
