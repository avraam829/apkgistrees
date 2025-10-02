package com.tencent.yolo11ncnn;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import androidx.annotation.NonNull;
import androidx.exifinterface.media.ExifInterface;

import com.tencent.yolo11ncnn.ui.DetectionOverlay;
import com.tencent.yolo11ncnn.util.LabelStore;

import java.io.FileInputStream;
import java.io.OutputStream;
import java.util.List;

public final class PhotoAnnotator {
    private PhotoAnnotator(){}

    /**
     * Декодит сохранённый JPEG по uri, нормализует ориентацию,
     * дорисовывает det/seg/pose и перезаписывает файл тем же uri.
     * EXIF (GPS+JSON) проставляется отдельно через DetectorPhotoManager.
     */
    public static void annotateAndOverwrite(@NonNull Context ctx,
                                            @NonNull Uri uri,
                                            boolean mirrorX,
                                            int srcW, int srcH,
                                            List<DetectionOverlay.Det> dets,
                                            LabelStore labelStore) throws Exception {
        // читаем EXIF ориентацию
        int orientation;
        try (ParcelFileDescriptor pfd = ctx.getContentResolver().openFileDescriptor(uri, "r")) {
            if (pfd == null) return;
            ExifInterface exif = new ExifInterface(new FileInputStream(pfd.getFileDescriptor()));
            orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        }

        // декод изображения
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bmp;
        try (ParcelFileDescriptor pfd = ctx.getContentResolver().openFileDescriptor(uri, "r")) {
            bmp = BitmapFactory.decodeFileDescriptor(pfd.getFileDescriptor(), null, opts);
        }
        if (bmp == null) return;

        // учесть ориентацию
        Matrix m = new Matrix();
        if (orientation == ExifInterface.ORIENTATION_ROTATE_90)  m.postRotate(90);
        if (orientation == ExifInterface.ORIENTATION_ROTATE_180) m.postRotate(180);
        if (orientation == ExifInterface.ORIENTATION_ROTATE_270) m.postRotate(270);
        Bitmap img = (m.isIdentity() ? bmp : Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true));
        if (img != bmp) bmp.recycle();

        // рисуем поверх
        Bitmap out = img.copy(Bitmap.Config.ARGB_8888, true);
        img.recycle();
        Canvas canvas = new Canvas(out);

        Paint boxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        boxPaint.setStyle(Paint.Style.STROKE);
        boxPaint.setStrokeWidth(3f);
        boxPaint.setColor(0xFF00FF00);

        Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        textPaint.setColor(Color.WHITE);
        textPaint.setTextSize(32f);
        textPaint.setShadowLayer(3f,1f,1f, Color.BLACK);

        Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        maskPaint.setStyle(Paint.Style.FILL);
        maskPaint.setColor(Color.argb(90,0,180,255));

        Paint bonePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        bonePaint.setStyle(Paint.Style.STROKE);
        bonePaint.setStrokeWidth(3f);
        bonePaint.setColor(Color.argb(220,0,255,128));

        Paint jointPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        jointPaint.setStyle(Paint.Style.FILL);
        jointPaint.setColor(Color.WHITE);

        // масштаб из координат превью (srcW/srcH) в текущий bitmap
        float sx = srcW > 0 ? (float) out.getWidth()  / srcW : 1f;
        float sy = srcH > 0 ? (float) out.getHeight() / srcH : 1f;

        // SEG/POSE берём из Store (актуальный снапшот)
        List<YOLO11Ncnn.YoloSeg> segs = com.tencent.yolo11ncnn.core.SegStore.get().snapshot();
        List<YOLO11Ncnn.YoloPose> poses = com.tencent.yolo11ncnn.core.PoseStore.get().snapshot();

        // SEG
        if (segs != null) {
            for (YOLO11Ncnn.YoloSeg s : segs) {
                float bx = s.x, by = s.y, bw = s.w, bh = s.h;
                if (mirrorX) bx = srcW - (bx + bw);

                if (s.mask != null && s.mw > 0 && s.mh > 0) {
                    float cellW = (bw * sx) / s.mw, cellH = (bh * sy) / s.mh;
                    float left0 = bx * sx, top0 = by * sy;
                    int idx = 0;
                    for (int j = 0; j < s.mh; j++) {
                        float top = top0 + j * cellH, bottom = top + cellH;
                        for (int i = 0; i < s.mw; i++, idx++) {
                            if (s.mask[idx] != 0) {
                                float left = left0 + i * cellW, right = left + cellW;
                                canvas.drawRect(left, top, right, bottom, maskPaint);
                            }
                        }
                    }
                }
                float L = bx * sx, T = by * sy, R = L + bw * sx, B = T + bh * sy;
                canvas.drawRect(L, T, R, B, boxPaint);
            }
        }

        // POSE
        final int[][] pairs = new int[][]{
                {0,1},{1,3},{0,2},{2,4},{5,6},{5,7},{7,9},{6,8},{8,10},{5,11},{6,12},{11,12},{11,13},{12,14},{13,15},{14,16}
        };
        if (poses != null) {
            for (YOLO11Ncnn.YoloPose p : poses) {
                float bx = p.x, by = p.y, bw = p.w, bh = p.h;
                if (mirrorX) bx = srcW - (bx + bw);

                float L = bx * sx, T = by * sy, R = L + bw * sx, B = T + bh * sy;
                canvas.drawRect(L, T, R, B, boxPaint);

                int n = (p.kpts != null) ? (p.kpts.length / 3) : 0;
                if (n >= 2) {
                    for (int[] e : pairs) {
                        int a = e[0], b = e[1]; if (a < 0 || b < 0 || a >= n || b >= n) continue;
                        float ax = p.kpts[a*3], ay = p.kpts[a*3+1], as = p.kpts[a*3+2];
                        float bxp = p.kpts[b*3], byp = p.kpts[b*3+1], bs = p.kpts[b*3+2];
                        if (as < 0.15f || bs < 0.15f) continue;
                        if (mirrorX) { ax = srcW - ax; bxp = srcW - bxp; }
                        canvas.drawLine(ax * sx, ay * sy, bxp * sx, byp * sy, bonePaint);
                    }
                    for (int i = 0; i < n; i++) {
                        float kx = p.kpts[i*3], ky = p.kpts[i*3+1], ks = p.kpts[i*3+2];
                        if (ks < 0.15f) continue;
                        if (mirrorX) kx = srcW - kx;
                        canvas.drawCircle(kx * sx, ky * sy, 4f, jointPaint);
                    }
                }
            }
        }

        // DET
        if (dets != null) {
            for (DetectionOverlay.Det d : dets) {
                float x = d.x, y = d.y, w = d.w, h = d.h;
                if (mirrorX) x = srcW - (x + w);
                float L = x * sx, T = y * sy, R = L + w * sx, B = T + h * sy;
                canvas.drawRect(L, T, R, B, boxPaint);

                String text = (labelStore != null && labelStore.name(d.label) != null)
                        ? labelStore.name(d.label) : String.valueOf(d.label);
                canvas.drawText(text + " " + Math.round(d.score * 100) + "%", L, Math.max(T - 6, 20), textPaint);
            }
        }

        // перезаписываем JPEG
        try (OutputStream os = ctx.getContentResolver().openOutputStream(uri, "w")) {
            out.compress(Bitmap.CompressFormat.JPEG, 95, os);
        }
        out.recycle();
    }
}
