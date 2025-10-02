package com.tencent.yolo11ncnn;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.Log;
import android.widget.ImageButton;
import android.widget.PopupMenu;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.annotation.NonNull;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.exifinterface.media.ExifInterface;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationServices;
import com.google.common.util.concurrent.ListenableFuture;
import com.tencent.yolo11ncnn.ui.DetectionOverlay;
import com.tencent.yolo11ncnn.util.LabelStore;

import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends ComponentActivity {

    private static final int REQ_PERMS = 1001;

    private PreviewView previewView;
    private DetectionOverlay overlay;

    private ImageCapture imageCapture;
    private ImageAnalysis imageAnalysis;
    private CameraSelector cameraSelector;
    private ExecutorService cameraExecutor;

    private final YOLO11Ncnn yolo = new YOLO11Ncnn();
    private int currentTask = 1;    // 0 det, 1 seg, 2 pose, 3 cls, 4 obb
    private int currentModel = 0;   // 0 n, 1 s, 2 m
    private int currentDevice = 0;  // 0 cpu, 1 gpu, 2 turnip

    private int lensFacing = CameraSelector.LENS_FACING_BACK;
    private boolean mirrorX = false;

    private int lastSrcW = 0, lastSrcH = 0;
    private volatile List<DetectionOverlay.Det> lastDetections = Collections.emptyList();

    private FusedLocationProviderClient fusedLocation;
    private Location lastLocation = null;

    private LabelStore labelStore;
    private Uri lastSavedUri = null;
    private Uri lastSavedRawUri = null;  // NEW: куда кладём чистую копию

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setContentView(R.layout.activity_main);
        previewView = findViewById(R.id.previewView);
        overlay     = findViewById(R.id.overlay);

        // 2) затем создаём LabelStore и привязываем резолвер
        labelStore = new LabelStore(getAssets(), pickLabelsAsset());
        if (overlay != null) {
            overlay.setLabelResolver(labelStore::name);
        } else {
            Log.e("MainActivity", "overlay == null. Проверь R.id.overlay в layout");
        }








        cameraExecutor = Executors.newSingleThreadExecutor();
        fusedLocation = LocationServices.getFusedLocationProviderClient(this);



        ImageButton navGallery = findViewById(R.id.nav_gallery);
        navGallery.setOnClickListener(v -> startActivity(new Intent(this, GalleryActivity.class)));

        ImageButton capture = findViewById(R.id.nav_camera);
        capture.setOnClickListener(v -> takePhoto());

        findViewById(R.id.nav_home).setOnClickListener(v ->
                Toast.makeText(this, "Дом", Toast.LENGTH_SHORT).show());

        ImageButton sw = findViewById(R.id.buttonSwitchCamera);
        sw.setOnClickListener(v -> {
            if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                lensFacing = CameraSelector.LENS_FACING_FRONT;
                mirrorX = true;
            } else {
                lensFacing = CameraSelector.LENS_FACING_BACK;
                mirrorX = false;
            }
            cameraSelector = new CameraSelector.Builder().requireLensFacing(lensFacing).build();
            bindUseCases();
        });

        ImageButton menu = findViewById(R.id.buttonMenu);
        menu.setOnClickListener(v -> {
            PopupMenu popup = new PopupMenu(this, v);
            popup.getMenu().add(0, 1, 0, "Задача (det/seg/pose/cls/obb)");
            popup.getMenu().add(0, 2, 1, "Модель (n/s/m)");
            popup.getMenu().add(0, 3, 2, "Устройство (cpu/gpu/turnip)");
            popup.getMenu().add(0, 4, 3, "EXIF последнего фото");
            popup.setOnMenuItemClickListener(item -> {
                if (item.getItemId() == 1) {
                    new AlertDialog.Builder(this)
                            .setTitle("Задача")
                            .setItems(new String[]{"det", "seg", "pose", "cls", "obb"}, (d, w) -> {
                                currentTask = w;
                                reloadModel();
                            }).show();
                    return true;
                }
                if (item.getItemId() == 2) {
                    new AlertDialog.Builder(this)
                            .setTitle("Модель")
                            .setItems(new String[]{"n", "s", "m"}, (d, w) -> {
                                currentModel = w;
                                reloadModel();
                            }).show();
                    return true;
                }
                if (item.getItemId() == 3) {
                    new AlertDialog.Builder(this)
                            .setTitle("Устройство")
                            .setItems(new String[]{"cpu", "gpu", "turnip"}, (d, w) -> {
                                currentDevice = w;
                                reloadModel();
                            }).show();
                    return true;
                }
                if (item.getItemId() == 4) {
                    if (lastSavedUri == null) {
                        Toast.makeText(this, "Ещё нет сохранённого фото", Toast.LENGTH_SHORT).show();
                    } else {
                        showExifDialog(lastSavedUri);
                    }
                    return true;
                }
                return false;
            });
            popup.show();
        });

        cameraSelector = new CameraSelector.Builder().requireLensFacing(lensFacing).build();

        if (hasAllPerms()) {
            startCamera();
            reloadModel();
            requestLastLocation();
        } else {
            ActivityCompat.requestPermissions(this,
                    new String[]{ Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION },
                    REQ_PERMS);
        }
    }

    private boolean hasAllPerms() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void requestLastLocation() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED) {
            try {
                fusedLocation.getLastLocation().addOnSuccessListener(loc -> {
                    if (loc != null) lastLocation = loc;
                });
            } catch (Exception ignored) {}
        }
    }

    private void startCamera() { bindUseCases(); }

    private void bindUseCases() {
        final ListenableFuture<ProcessCameraProvider> future =
                ProcessCameraProvider.getInstance(this);

        future.addListener(() -> {
            try {
                ProcessCameraProvider provider = future.get();
                provider.unbindAll();

                Preview preview = new Preview.Builder()
                        .setTargetRotation(getWindowManager().getDefaultDisplay().getRotation())
                        .build();
                preview.setSurfaceProvider(previewView.getSurfaceProvider());

                imageCapture = new ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .setTargetRotation(getWindowManager().getDefaultDisplay().getRotation())
                        .build();

                imageAnalysis = new ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setTargetResolution(new android.util.Size(640, 480))
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                        .build();
                imageAnalysis.setAnalyzer(cameraExecutor, this::analyze);

                provider.bindToLifecycle(this, cameraSelector, preview, imageCapture, imageAnalysis);

            } catch (ExecutionException | InterruptedException e) {
                Log.e("MainActivity", "bindUseCases failed: " + e.getMessage(), e);
            } catch (Throwable t) {
                Log.e("MainActivity", "bindUseCases crash: " + t.getMessage(), t);
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void reloadModel() {
        boolean ok = yolo.loadModel(getAssets(), currentTask, currentModel, currentDevice);
        if (!ok) {
            Toast.makeText(this, "loadModel error", Toast.LENGTH_SHORT).show();
            return;
        }
        // сменили модель — сменим и labels
        String assetPath = pickLabelsAsset();
        labelStore.switchTo(getAssets(), assetPath);
        // опционально: показать в лог
        android.util.Log.i("MainActivity", "Labels switched to: " + assetPath);
    }

    private static byte[] toBytes(ByteBuffer buf) {
        byte[] a = new byte[buf.remaining()];
        buf.get(a);
        return a;
    }
    private String pickLabelsAsset() {
        // currentTask: 0 det, 1 seg, 2 pose, 3 cls, 4 obb
        // currentModel: 0 n, 1 s, 2 m
        String[] taskKeys = {"det","seg","pose","cls","obb"};
        String[] modelKeys = {"n","s","m"};

        String t = taskKeys[Math.max(0, Math.min(currentTask, taskKeys.length-1))];
        String m = modelKeys[Math.max(0, Math.min(currentModel, modelKeys.length-1))];

        // пример 1: по задаче и размеру модели
        return "labels/" + t + "_" + m + ".txt";

        // пример 2 (если для det и seg набор одинаков): return "labels/trees.txt";
    }
    private void analyze(@NonNull ImageProxy image) {
        try {
            ImageProxy.PlaneProxy[] planes = image.getPlanes();
            ByteBuffer y = planes[0].getBuffer(); y.rewind();
            ByteBuffer u = planes[1].getBuffer(); u.rewind();
            ByteBuffer v = planes[2].getBuffer(); v.rewind();

            int yRow = planes[0].getRowStride();
            int uRow = planes[1].getRowStride();
            int vRow = planes[2].getRowStride();

            int yPix = planes[0].getPixelStride();
            int uPix = planes[1].getPixelStride();
            int vPix = planes[2].getPixelStride();

            int w = image.getWidth();
            int h = image.getHeight();

            int rotation = image.getImageInfo().getRotationDegrees();

            YOLO11Ncnn.YoloDet[] res = yolo.detectYuv420(
                    toBytes(y), toBytes(u), toBytes(v),
                    yRow, uRow, vRow,
                    yPix, uPix, vPix,
                    w, h, rotation, mirrorX
            );

            int outW = (rotation == 90 || rotation == 270) ? h : w;
            int outH = (rotation == 90 || rotation == 270) ? w : h;
            lastSrcW = outW; lastSrcH = outH;

            List<DetectionOverlay.Det> list = new ArrayList<>();
            if (res != null) {
                for (YOLO11Ncnn.YoloDet d : res) {
                    DetectionOverlay.Det od = new DetectionOverlay.Det();
                    od.label = d.label;
                    od.score = d.score;
                    od.x = d.x; od.y = d.y; od.w = d.w; od.h = d.h;
                    list.add(od);
                }
            }
            overlay.setSourceInfo(outW, outH, mirrorX);
            overlay.setDetections(list);
            lastDetections = list;

        } catch (Throwable t) {
            Log.e("MainActivity", "analyze: " + t.getMessage(), t);
        } finally {
            image.close();
        }
    }

    private void takePhoto() {
        if (imageCapture == null) {
            Toast.makeText(this, "Камера не готова", Toast.LENGTH_SHORT).show();
            return;
        }

        String base = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        String fileName = base + ".jpg";

        ContentValues cv = new ContentValues();
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
        cv.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg");
        cv.put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/GISTrees");

        ImageCapture.OutputFileOptions opts =
                new ImageCapture.OutputFileOptions.Builder(
                        getContentResolver(),
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        cv
                ).build();

        imageCapture.takePicture(opts, ContextCompat.getMainExecutor(this),
                new ImageCapture.OnImageSavedCallback() {
                    @Override public void onImageSaved(@NonNull ImageCapture.OutputFileResults r) {
                        Uri uri = r.getSavedUri();
                        lastSavedUri = uri;
                        lastSavedRawUri = null;
                        if (uri == null) { Toast.makeText(MainActivity.this, "Фото сохранено (uri=null)", Toast.LENGTH_SHORT).show(); return; }

                        // 1) СНАЧАЛА делаем копию «как есть» в Pictures/GISTreesRaw (без боксов)
                        try {
                            lastSavedRawUri = copyToRawFolder(uri, fileName); // сохраняем чистый JPEG
                        } catch (Throwable t) {
                            Log.w("MainActivity", "copyToRawFolder failed: " + t.getMessage(), t);
                        }

                        // 2) Рисуем боксы на основной копии (как раньше)
                        try {
                            PhotoAnnotator.annotateAndOverwrite(
                                    MainActivity.this, uri, mirrorX, lastSrcW, lastSrcH, lastDetections, labelStore
                            );
                        } catch (Throwable t) {
                            Log.w("MainActivity", "annotate failed: " + t.getMessage(), t);
                        }

                        // 3) Пишем EXIF/JSON + GPS В ОБЕ КОПИИ
                        String json = buildUserCommentJson();
                        DetectorPhotoManager.writeExif(MainActivity.this, uri, json);
                        if (lastSavedRawUri != null) {
                            DetectorPhotoManager.writeExif(MainActivity.this, lastSavedRawUri, json);
                        }

                        Toast.makeText(MainActivity.this, "Фото сохранено", Toast.LENGTH_SHORT).show();
                        showExifDialog(uri);
                    }

                    @Override public void onError(@NonNull ImageCaptureException e) {
                        Toast.makeText(MainActivity.this, "Ошибка фото: " + e.getMessage(), Toast.LENGTH_LONG).show();
                        Log.e("MainActivity", "takePicture error", e);
                    }
                });
    }

    /** Копирует исходный JPEG в Pictures/GISTreesRaw под тем же именем. Возвращает Uri новой записи. */
    private Uri copyToRawFolder(@NonNull Uri src, @NonNull String fileName) throws IOException {
        ContentValues rawCv = new ContentValues();
        rawCv.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
        rawCv.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg");
        rawCv.put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/GISTreesRaw");

        Uri dst = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, rawCv);
        if (dst == null) throw new IOException("insert(GISTreesRaw) returned null Uri");

        try (InputStream in = getContentResolver().openInputStream(src);
             OutputStream out = getContentResolver().openOutputStream(dst, "w")) {
            if (in == null || out == null) throw new IOException("open streams failed");
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            out.flush();
        }
        return dst;
    }

    private void showExifDialog(@NonNull Uri uri) {
        String std = readStandardSummary(uri);
        String json = readUserComment(uri);
        if (json == null) json = "(no UserComment / no JSON)";

        String msg = "STD EXIF:\n" + std + "\nUSER_COMMENT (JSON):\n" + json;

        new AlertDialog.Builder(this)
                .setTitle("EXIF последнего фото")
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .show();
    }

    private String buildUserCommentJson() {
        String[] tasks = {"det", "seg", "pose", "cls", "obb"};
        String[] models = {"n", "s", "m"};
        String[] devices = {"cpu", "gpu", "turnip"};

        String task = tasks[Math.max(0, Math.min(currentTask, tasks.length-1))];
        String model = models[Math.max(0, Math.min(currentModel, models.length-1))];
        String device = devices[Math.max(0, Math.min(currentDevice, devices.length-1))];

        String ts = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US).format(new Date());

        StringBuilder sb = new StringBuilder(1024);
        sb.append('{');

        sb.append("\"meta\":{")
                .append("\"pipeline\":\"yolo11\",")
                .append("\"task\":\"").append(task).append("\",")
                .append("\"model\":\"").append(model).append("\",")
                .append("\"device\":\"").append(device).append("\",")
                .append("\"srcW\":").append(lastSrcW).append(',')
                .append("\"srcH\":").append(lastSrcH).append(',')
                .append("\"mirrorX\":").append(mirrorX).append(',')
                .append("\"ts\":\"").append(ts).append("\"")
                .append("},");

        sb.append("\"detections\":[");
        for (int i = 0; i < lastDetections.size(); i++) {
            com.tencent.yolo11ncnn.ui.DetectionOverlay.Det d = lastDetections.get(i);
            if (i > 0) sb.append(',');
            String name = labelStore.name(d.label);
            if (name == null) name = String.valueOf(d.label);
            sb.append('{')
                    .append("\"label\":").append(d.label).append(',')
                    .append("\"name\":\"").append(escapeJson(name)).append("\",")
                    .append("\"score\":").append(String.format(Locale.US, "%.4f", d.score)).append(',')
                    .append("\"x\":").append(String.format(Locale.US, "%.1f", d.x)).append(',')
                    .append("\"y\":").append(String.format(Locale.US, "%.1f", d.y)).append(',')
                    .append("\"w\":").append(String.format(Locale.US, "%.1f", d.w)).append(',')
                    .append("\"h\":").append(String.format(Locale.US, "%.1f", d.h))
                    .append('}');
        }
        sb.append(']');

        sb.append('}');
        return sb.toString();
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':  out.append("\\\""); break;
                case '\\': out.append("\\\\"); break;
                case '\b': out.append("\\b");  break;
                case '\f': out.append("\\f");  break;
                case '\n': out.append("\\n");  break;
                case '\r': out.append("\\r");  break;
                case '\t': out.append("\\t");  break;
                default:
                    if (c <= 0x1F) out.append(String.format(Locale.US, "\\u%04x", (int)c));
                    else out.append(c);
            }
        }
        return out.toString();
    }

    private String readStandardSummary(@NonNull Uri photoUri) {
        try (ParcelFileDescriptor pfd = getContentResolver().openFileDescriptor(photoUri, "r")) {
            if (pfd == null) return "";
            FileDescriptor fd = pfd.getFileDescriptor();
            ExifInterface exif = new ExifInterface(new FileInputStream(fd));

            String make  = nz(exif.getAttribute(ExifInterface.TAG_MAKE));
            String model = nz(exif.getAttribute(ExifInterface.TAG_MODEL));
            String dt    = nz(exif.getAttribute(ExifInterface.TAG_DATETIME));

            String latRef = exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE_REF);
            String lonRef = exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF);
            String lat    = exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE);
            String lon    = exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE);
            String gps = (lat != null && lon != null && latRef != null && lonRef != null)
                    ? String.format(Locale.US, "%s %s, %s %s", latRef, lat, lonRef, lon)
                    : "—";

            return String.format(Locale.US,
                    "Device: %s %s\nDate: %s\nGPS: %s",
                    make, model, dt, gps);
        } catch (IOException e) {
            return "";
        }
    }

    private String readUserComment(@NonNull Uri photoUri) {
        try (ParcelFileDescriptor pfd = getContentResolver().openFileDescriptor(photoUri, "r")) {
            if (pfd == null) return null;
            FileDescriptor fd = pfd.getFileDescriptor();
            ExifInterface exif = new ExifInterface(new FileInputStream(fd));
            return exif.getAttribute(ExifInterface.TAG_USER_COMMENT);
        } catch (IOException e) {
            return null;
        }
    }

    private static String nz(String s) { return (s == null || s.isEmpty()) ? "—" : s; }

    @Override protected void onDestroy() {
        super.onDestroy();
        cameraExecutor.shutdown();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] perms, @NonNull int[] res) {
        super.onRequestPermissionsResult(requestCode, perms, res);
        if (requestCode == REQ_PERMS) {
            if (hasAllPerms()) {
                startCamera();
                reloadModel();
                requestLastLocation();
            } else {
                Toast.makeText(this, "Нет разрешений", Toast.LENGTH_SHORT).show();
                finish();
            }
        }
    }
}
