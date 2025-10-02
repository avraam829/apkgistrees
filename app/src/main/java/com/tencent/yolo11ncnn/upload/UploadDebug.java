package com.tencent.yolo11ncnn.upload;

import android.content.Context;
import android.util.Log;

import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import java.util.List;
import java.util.concurrent.ExecutionException;

public final class UploadDebug {
    private UploadDebug(){}

    public static void dumpStatus(Context ctx) {
        try {
            List<WorkInfo> infos = WorkManager.getInstance(ctx.getApplicationContext())
                    .getWorkInfosByTag("upload").get();
            for (WorkInfo wi : infos) {
                Log.d("UploadDebug", wi.getId() + " " + wi.getState() + " " + wi.getTags());
            }
        } catch (ExecutionException | InterruptedException e) {
            Log.e("UploadDebug", "dumpStatus", e);
        }
    }
}
