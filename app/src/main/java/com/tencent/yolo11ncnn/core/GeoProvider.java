package com.tencent.yolo11ncnn.core;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.location.Location;
import android.location.LocationManager;

import androidx.core.content.ContextCompat;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;

import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import com.google.android.gms.tasks.CancellationTokenSource;
import com.google.android.gms.tasks.Tasks;

import java.util.concurrent.TimeUnit;

public final class GeoProvider {
    private GeoProvider() {}

    public static boolean hasLocationPermission(Context ctx) {
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PERMISSION_GRANTED;
    }

    /** Блокирующее получение «лучшей» локации за timeoutMs. Вызывать НЕ с UI-потока. */
    @SuppressLint("MissingPermission")
    public static Location getBestEffortLocation(Context appCtx, long timeoutMs) {
        try {
            if (!hasLocationPermission(appCtx)) return null;

            // 1) Сначала lastLocation
            var fused = LocationServices.getFusedLocationProviderClient(appCtx);
            Location last = null;
            try {
                last = Tasks.await(fused.getLastLocation(), timeoutMs / 2, TimeUnit.MILLISECONDS);
            } catch (Throwable ignore) {}

            // 2) Параллельно пробуем текущую
            Location fresh = null;
            try {
                var cts = new CancellationTokenSource();
                fresh = Tasks.await(
                        fused.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.getToken()),
                        timeoutMs, TimeUnit.MILLISECONDS);
            } catch (Throwable ignore) {}

            Location best = newerOf(last, fresh);
            if (best != null) return best;

            // 3) Fallback на LocationManager lastKnown
            LocationManager lm = (LocationManager) appCtx.getSystemService(Context.LOCATION_SERVICE);
            if (lm != null) {
                Location gps = null, net = null, pass = null;
                try { gps = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER); } catch (Throwable ignore) {}
                try { net = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER); } catch (Throwable ignore) {}
                try { pass = lm.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER); } catch (Throwable ignore) {}
                return newerOf(newerOf(gps, net), pass);
            }
        } catch (Throwable ignore) {}
        return null;
    }

    private static Location newerOf(Location a, Location b) {
        if (a == null) return b;
        if (b == null) return a;
        return (a.getTime() >= b.getTime()) ? a : b;
    }
}
