package com.tencent.yolo11ncnn.upload;

import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import androidx.annotation.NonNull;
import androidx.exifinterface.media.ExifInterface;
import androidx.work.Data;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.tencent.yolo11ncnn.net.ApiService;
import com.tencent.yolo11ncnn.net.NetworkClient;
import com.tencent.yolo11ncnn.net.UploadResponse;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.RequestBody;
import okio.BufferedSink;
import okio.Okio;
import okio.Source;
import retrofit2.Response;

public class UploadWorker extends Worker {

    public static final String KEY_URI = "uri";
    public static final String KEY_SHA256 = "sha256";
    public static final String KEY_DEVICE_ID = "device_id";

    public UploadWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull @Override
    public Result doWork() {
        String uriStr   = getInputData().getString(KEY_URI);
        String sha256   = getInputData().getString(KEY_SHA256);
        String deviceId = getInputData().getString(KEY_DEVICE_ID);
        if (uriStr == null || sha256 == null || deviceId == null) return Result.failure();

        Uri uri = Uri.parse(uriStr);

        try {
            // EXIF: user comment, datetime, координаты
            String userComment = null;
            String shotTime    = null;
            Double latD = null, lonD = null;

            try (ParcelFileDescriptor pfd = getApplicationContext()
                    .getContentResolver().openFileDescriptor(uri, "r")) {
                if (pfd != null) {
                    ExifInterface exif = new ExifInterface(new FileInputStream(pfd.getFileDescriptor()));
                    userComment = exif.getAttribute(ExifInterface.TAG_USER_COMMENT);
                    // EXIF формата "YYYY:MM:DD HH:MM:SS" — сервер умеет парсить
                    shotTime    = exif.getAttribute(ExifInterface.TAG_DATETIME);

                    float[] latlon = new float[2];
                    if (exif.getLatLong(latlon)) {
                        latD = (double) latlon[0];
                        lonD = (double) latlon[1];
                    }
                }
            } catch (IOException ignored) {}

            MediaType TEXT = MediaType.get("text/plain");

            // file как поток
            RequestBody fileBody = new StreamRequestBody(
                    MediaType.get("image/jpeg"), getApplicationContext(), uri);
            MultipartBody.Part filePart = MultipartBody.Part.createFormData(
                    "file", "photo.jpg", fileBody);

            RequestBody shaPart  = RequestBody.create(TEXT, sha256);
            RequestBody devPart  = RequestBody.create(TEXT, deviceId);
            RequestBody exifPart = RequestBody.create(TEXT, userComment != null ? userComment : "");
            RequestBody timePart = RequestBody.create(TEXT, shotTime != null ? shotTime : "");
            RequestBody latPart  = RequestBody.create(TEXT, latD != null ? String.valueOf(latD) : "");
            RequestBody lonPart  = RequestBody.create(TEXT, lonD != null ? String.valueOf(lonD) : "");

            ApiService api = NetworkClient.api();
            Response<UploadResponse> resp = api.uploadPhoto(
                    filePart, shaPart, devPart, exifPart, timePart, latPart, lonPart
            ).execute();

            if (resp.isSuccessful()) return Result.success();

            int code = resp.code();
            if (code == 409 || code == 200) return Result.success();
            return Result.retry();
        } catch (Throwable t) {
            return Result.retry();
        }
    }

    /** Потоковый RequestBody из ContentResolver */
    static class StreamRequestBody extends RequestBody {
        private final MediaType mediaType;
        private final Context ctx;
        private final Uri uri;

        StreamRequestBody(MediaType mediaType, Context ctx, Uri uri) {
            this.mediaType = mediaType;
            this.ctx = ctx.getApplicationContext();
            this.uri = uri;
        }

        @Override public MediaType contentType() { return mediaType; }

        @Override
        public void writeTo(@NonNull BufferedSink sink) throws IOException {
            try (InputStream is = ctx.getContentResolver().openInputStream(uri);
                 Source source = Okio.source(is)) {
                sink.writeAll(source);
            }
        }
    }
}
