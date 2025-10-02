package com.tencent.yolo11ncnn.util;

import android.content.Context;
import android.provider.Settings;

public final class DeviceInfo {
    private DeviceInfo(){}

    /** Стабильный ID устройства (не IMEI) для аудита/меток */
    public static String deviceId(Context ctx) {
        try {
            return Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.ANDROID_ID);
        } catch (Throwable t) {
            return "unknown";
        }
    }
}
