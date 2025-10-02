package com.tencent.yolo11ncnn;

import android.content.res.AssetManager;
import android.graphics.Bitmap;

import com.tencent.yolo11ncnn.core.SegStore;
import com.tencent.yolo11ncnn.core.PoseStore;

public class YOLO11Ncnn {

    static {
        System.loadLibrary("yolo11ncnn");
    }

    // ---- Det ----
    public static class YoloDet {
        public int label;
        public float score;
        public float x, y, w, h;
    }

    // ---- Seg ----
    public static class YoloSeg {
        public int label;
        public float score;
        public float x, y, w, h;
        public int mw, mh;
        public byte[] mask; // 0/1 длиной mw*mh
    }

    // ---- Pose ----
    public static class YoloPose {
        public int label;      // обычно 0 ("person")
        public float score;    // object score
        public float x, y, w, h;     // bbox
        /** плоский массив: x1,y1,p1, x2,y2,p2, ... */
        public float[] kpts;
    }

    // ---- JNI ----
    public native boolean loadModel(AssetManager mgr, int taskid, int modelid, int cpugpu);

    public native YoloDet[] detectYuv420(
            byte[] y, byte[] u, byte[] v,
            int yRowStride, int uRowStride, int vRowStride,
            int yPixStride, int uPixStride, int vPixStride,
            int width, int height, int rotationDegrees, boolean mirrorX);

    public native YoloDet[] detectBitmap(Bitmap bitmap);

    // ---- Callbacks from JNI ----
    public static void onSegResults(YoloSeg[] segs) {
        SegStore.get().set(segs);
    }

    public static void onPoseResults(YoloPose[] poses) {
        PoseStore.get().set(poses);
    }
}
