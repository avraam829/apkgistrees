package com.tencent.yolo11ncnn;

import android.content.ContentResolver;
import android.content.Context;
import android.location.Location;
import android.net.Uri;

import androidx.exifinterface.media.ExifInterface;

import com.tencent.yolo11ncnn.core.GeoProvider;

import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;

public final class DetectorPhotoManager {
    private DetectorPhotoManager() {}

    /** Запись JSON в EXIF:UserComment и, если есть разрешение/локация, GPS-тегов. */
    public static void writeExif(Context ctx, Uri photoUri, String userCommentJson) {
        ContentResolver cr = ctx.getContentResolver();
        try (var pfd = cr.openFileDescriptor(photoUri, "rw")) {
            if (pfd == null) return;
            // ExifInterface умеет работать по дескриптору
            FileDescriptor fd = pfd.getFileDescriptor();

            // Важно: создать через input, затем сохранять через saveAttributes()
            ExifInterface exif = new ExifInterface(new FileInputStream(fd));

            if (userCommentJson != null) {
                exif.setAttribute(ExifInterface.TAG_USER_COMMENT, userCommentJson);
            }

            // Попробуем получить локацию (не блокируя UI). Таймаут ~1.5с.
            Location loc = GeoProvider.getBestEffortLocation(ctx.getApplicationContext(), 1500);

            if (loc != null) {
                setGpsAttributes(exif, loc);
            }

            exif.saveAttributes();

            // маленький хак для некоторых устройств: «потрогать» файл, чтобы медиасканер увидел изменения
            try (var out = new FileOutputStream(fd)) { out.getFD().sync(); }

        } catch (IOException ignore) {
            // ок, EXIF просто останется без GPS
        }
    }

    private static void setGpsAttributes(ExifInterface exif, Location loc) {
        double lat = loc.getLatitude();
        double lon = loc.getLongitude();

        exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE,  toDMS(Math.abs(lat)));
        exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE, toDMS(Math.abs(lon)));
        exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF,  lat >= 0 ? "N" : "S");
        exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, lon >= 0 ? "E" : "W");

        if (loc.hasAltitude()) {
            double alt = loc.getAltitude();
            exif.setAttribute(ExifInterface.TAG_GPS_ALTITUDE_REF, alt >= 0 ? "0" : "1");
            exif.setAttribute(ExifInterface.TAG_GPS_ALTITUDE, rational(Math.abs(alt), 1));
        }

        // Время спутников (необязательно)
        exif.setAttribute(ExifInterface.TAG_GPS_TIMESTAMP, String.valueOf(loc.getTime() / 1000));
    }

    /** Формат DMS для EXIF: "deg/1,min/1,sec/1000" */
    private static String toDMS(double coord) {
        int deg = (int) coord;
        double rem = (coord - deg) * 60.0;
        int min = (int) rem;
        double sec = (rem - min) * 60.0;
        // пишем секунды с тысячной точностью, как rationals
        return rational(deg,1) + "," + rational(min,1) + "," + rational(Math.round(sec*1000), 1000);
    }

    private static String rational(double num, double den) {
        long n = (long) num;
        long d = (long) den;
        return n + "/" + d;
    }
}
