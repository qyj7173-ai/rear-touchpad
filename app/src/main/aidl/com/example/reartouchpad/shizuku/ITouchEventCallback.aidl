package com.example.reartouchpad.shizuku;

oneway interface ITouchEventCallback {
    void onTouchSample(int action, float xPx, float yPx, long timestampMs, int pointerCount);
    void onStatus(String message);
}
