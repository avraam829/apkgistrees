package com.tencent.yolo11ncnn.upload;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

import com.tencent.yolo11ncnn.media.GalleryRepository;
import com.tencent.yolo11ncnn.util.DeviceInfo;
import com.tencent.yolo11ncnn.util.FileHasher;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

public final class UploadRepository {
    private UploadRepository(){}

    public static void enqueueBulkUpload(Context ctx, List<Uri> uris) {
        if (uris == null || uris.isEmpty()) return;

        WorkManager wm = WorkManager.getInstance(ctx.getApplicationContext());
        wm.cancelAllWorkByTag("upload");

        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();

        String deviceId = DeviceInfo.deviceId(ctx);

        for (Uri annotatedUri : uris) {
            // Пытаемся найти raw-копию по имени файла
            Uri effectiveUri = preferRaw(ctx, annotatedUri);

            String sha = FileHasher.sha256(ctx, effectiveUri);
            if (sha == null || sha.isEmpty()) continue;

            Data input = new Data.Builder()
                    .putString(UploadWorker.KEY_URI, effectiveUri.toString())
                    .putString(UploadWorker.KEY_SHA256, sha)
                    .putString(UploadWorker.KEY_DEVICE_ID, deviceId)
                    .build();

            OneTimeWorkRequest req = new OneTimeWorkRequest.Builder(UploadWorker.class)
                    .setConstraints(constraints)
                    .setBackoffCriteria(BackoffPolicy.LINEAR, 15, TimeUnit.SECONDS)
                    .setInputData(input)
                    .addTag("upload")
                    .build();

            wm.enqueueUniqueWork("upload-" + sha, ExistingWorkPolicy.REPLACE, req);
            Log.d("UploadRepository", "enqueued upload for " + sha + " (uri=" + effectiveUri + ")");
        }
    }

    /** Если у аннотированного фото есть «сырая» копия — вернём её Uri, иначе исходный Uri. */
    private static Uri preferRaw(Context ctx, Uri annotatedUri) {
        String name = GalleryRepository.getDisplayName(ctx, annotatedUri);
        if (name != null) {
            Uri raw = GalleryRepository.findRawByDisplayName(ctx, name);
            if (raw != null) return raw;
        }
        return annotatedUri;
    }
}
