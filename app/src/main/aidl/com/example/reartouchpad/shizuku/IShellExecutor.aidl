package com.example.reartouchpad.shizuku;

import android.os.ParcelFileDescriptor;
import com.example.reartouchpad.shizuku.ITouchEventCallback;

interface IShellExecutor {
    String exec(String command) = 1;
    void startRearTouchMonitor(
        ITouchEventCallback callback,
        int mainWidth,
        int mainHeight,
        float deadzonePx,
        float sensitivity,
        boolean invertHorizontal,
        in ParcelFileDescriptor wallpaperFd
    ) = 2;
    void updateTouchConfig(float deadzonePx, float sensitivity, boolean invertHorizontal) = 3;
    void updateWallpaper(in ParcelFileDescriptor wallpaperFd) = 4;
    void stopRearTouchMonitor() = 5;
    void destroy() = 16777114;
}
