package com.tencent.yolo11ncnn.core;

import com.tencent.yolo11ncnn.YOLO11Ncnn;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Потокобезопасный синглтон-хранилище результатов сегментации.
 * Заполняется из JNI через YOLO11Ncnn.onSegResults(...).
 * Читается DetectionOverlay напрямую, без участия MainActivity.
 */
public final class SegStore {

    private static final SegStore I = new SegStore();
    public static SegStore get() { return I; }

    private volatile List<YOLO11Ncnn.YoloSeg> segs = Collections.emptyList();

    private SegStore() {}

    public synchronized void set(YOLO11Ncnn.YoloSeg[] arr) {
        if (arr == null || arr.length == 0) {
            segs = Collections.emptyList();
            return;
        }
        // копия, чтобы не держать массив, принадлежащий JNI
        ArrayList<YOLO11Ncnn.YoloSeg> copy = new ArrayList<>(arr.length);
        Collections.addAll(copy, arr);
        segs = copy;
    }

    public List<YOLO11Ncnn.YoloSeg> snapshot() {
        return segs; // volatile; читать можно без копии
    }

    public synchronized void clear() {
        segs = Collections.emptyList();
    }
}
