package io.github.iamwilmar.mhriseport;

final class RiseMapLayout {
    static final float HOME_X = 0.13f, HOME_Y = 0.78f, WIDTH = 0.18f, HEIGHT = 0.26f;
    static float x(float value) {
        return Float.isFinite(value) ? Math.max(WIDTH / 2, Math.min(1 - WIDTH / 2, value)) : HOME_X;
    }
    static float y(float value) {
        return Float.isFinite(value) ? Math.max(HEIGHT / 2, Math.min(1 - HEIGHT / 2, value)) : HOME_Y;
    }
    static float screenX(float value, float left, float right) {
        return left + x(value) * (right - left);
    }
    static float screenY(float value, float top, float bottom) {
        return top + y(value) * (bottom - top);
    }
    static float viewX(float pixel, float left, float right) {
        return right > left ? x((pixel - left) / (right - left)) : HOME_X;
    }
    static float viewY(float pixel, float top, float bottom) {
        return bottom > top ? y((pixel - top) / (bottom - top)) : HOME_Y;
    }
    static float[] viewport(int width, int height, float aspect, int originX, int originY) {
        int contentWidth = width, contentHeight = height;
        if (width > 0 && height > 0 && aspect > 0) {
            float shape = (float) width / height;
            if (shape > aspect + .01f) contentWidth = Math.max(1, Math.round(height * aspect));
            else if (shape < aspect - .01f) contentHeight = Math.max(1, Math.round(width / aspect));
        }
        int left = (width - contentWidth) / 2, top = (height - contentHeight) / 2;
        return new float[]{originX + left, originY + top, originX + left + contentWidth, originY + top + contentHeight};
    }
}
