package com.tencent.yolo11ncnn.core;

import com.tencent.yolo11ncnn.YOLO11Ncnn;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class PoseStore {
    private static final PoseStore I = new PoseStore();
    public static PoseStore get() { return I; }

    private volatile List<YOLO11Ncnn.YoloPose> poses = Collections.emptyList();

    private PoseStore() {}

    public synchronized void set(YOLO11Ncnn.YoloPose[] arr) {
        if (arr == null || arr.length == 0) {
            poses = Collections.emptyList();
            return;
        }
        ArrayList<YOLO11Ncnn.YoloPose> copy = new ArrayList<>(arr.length);
        Collections.addAll(copy, arr);
        poses = copy;
    }

    public List<YOLO11Ncnn.YoloPose> snapshot() { return poses; }

    public synchronized void clear() { poses = Collections.emptyList(); }
}
