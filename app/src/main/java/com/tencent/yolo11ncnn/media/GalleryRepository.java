package com.tencent.yolo11ncnn.media;

import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;

import java.util.ArrayList;
import java.util.List;

public final class GalleryRepository {
    private GalleryRepository(){}

    /**
     * Фото ТОЛЬКО из Pictures/GISTrees (последние — первыми).
     * Важно: фильтруем так, чтобы НЕ задеть Pictures/GISTreesRaw.
     * Для этого требуем слэш после "GISTrees" или точное совпадение пути.
     */
    public static List<Uri> loadGisTreesImages(Context ctx) {
        List<Uri> out = new ArrayList<>();

        String[] proj = {
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.RELATIVE_PATH,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.DATE_ADDED
        };

        // Некоторые устройства пишут RELATIVE_PATH со слэшем на конце, некоторые — без.
        // Берём оба варианта + вариант с подкаталогами (обязательно c завершающим "/"),
        // чтобы "Pictures/GISTreesRaw" НЕ совпал.
        String sel =
                "(" +
                        MediaStore.Images.Media.RELATIVE_PATH + " = ? OR " +     // "Pictures/GISTrees/"
                        MediaStore.Images.Media.RELATIVE_PATH + " = ? OR " +     // "Pictures/GISTrees"
                        MediaStore.Images.Media.RELATIVE_PATH + " LIKE ?" +      // "Pictures/GISTrees/%"
                        ")";
        String[] selArgs = new String[]{
                "Pictures/GISTrees/",
                "Pictures/GISTrees",
                "Pictures/GISTrees/%"
        };

        String order = MediaStore.Images.Media.DATE_ADDED + " DESC";

        try (Cursor c = ctx.getContentResolver().query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, proj, sel, selArgs, order)) {
            if (c != null) {
                int idCol = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID);
                while (c.moveToNext()) {
                    long id = c.getLong(idCol);
                    Uri uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id);
                    out.add(uri);
                }
            }
        }
        return out;
    }

    /**
     * Ищет «сырую» копию в Pictures/GISTreesRaw по имени файла.
     */
    public static Uri findRawByDisplayName(Context ctx, String displayName) {
        String[] proj = {
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.RELATIVE_PATH
        };
        String sel = MediaStore.Images.Media.RELATIVE_PATH + " LIKE ? AND " +
                MediaStore.Images.Media.DISPLAY_NAME + " = ?";
        String[] args = new String[]{ "Pictures/GISTreesRaw%", displayName };

        try (Cursor c = ctx.getContentResolver().query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, proj, sel, args, null)) {
            if (c != null && c.moveToFirst()) {
                long id = c.getLong(c.getColumnIndexOrThrow(MediaStore.Images.Media._ID));
                return ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id);
            }
        }
        return null;
    }

    /** Возвращает DISPLAY_NAME для данного Uri или null. */
    public static String getDisplayName(Context ctx, Uri uri) {
        String[] proj = { MediaStore.Images.Media.DISPLAY_NAME };
        try (Cursor c = ctx.getContentResolver().query(uri, proj, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                return c.getString(c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME));
            }
        }
        return null;
    }
}
