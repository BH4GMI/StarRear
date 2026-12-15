package io.github.starrear;

/**
 * Pluggable native scene contract.
 * POC uses PocSceneRenderer; future Live2D / multi-character engines implement this interface.
 */
public interface SceneRenderer {
    default void setMirrorPass(boolean mirror) {}
    default boolean isAodBackgroundFading() { return false; }
    default void setDisplayCutout(int leftPx, int topPx, int rightPx, int bottomPx) {}
    void onSurfaceCreated();
    void onSurfaceChanged(int width, int height);
    void onDrawFrame(double timeSeconds, DisplayStateHub.RenderMode mode);
    void onTouch(float normalizedX, float normalizedY, int actionMasked, int width, int height, long eventTime);
    void onRelease();
}
