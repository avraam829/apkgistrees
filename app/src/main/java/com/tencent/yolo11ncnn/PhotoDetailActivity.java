package com.tencent.yolo11ncnn;

import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.exifinterface.media.ExifInterface;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.FileInputStream;
import java.util.Locale;

public class PhotoDetailActivity extends AppCompatActivity {
    @Override protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_photo_detail);

        Uri uri = getIntent().getData();
        ImageView photo = findViewById(R.id.photo);
        TextView meta  = findViewById(R.id.meta);

        if (uri != null) {
            photo.setImageURI(uri);
            meta.setText(buildPrettyMeta(uri));
        } else {
            meta.setText("URI is null");
        }
    }

    private String buildPrettyMeta(Uri uri) {
        try (ParcelFileDescriptor pfd = getContentResolver().openFileDescriptor(uri, "r")) {
            if (pfd == null) return "no EXIF";
            ExifInterface exif = new ExifInterface(new FileInputStream(pfd.getFileDescriptor()));
            String user = exif.getAttribute(ExifInterface.TAG_USER_COMMENT);

            StringBuilder sb = new StringBuilder(512);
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

            sb.append("Device: ").append(make).append(' ').append(model).append('\n');
            sb.append("Date:   ").append(dt).append('\n');
            sb.append("GPS:    ").append(gps).append("\n\n"); // <= ВАЖНО: строка, не символ!

            if (user != null) {
                try {
                    JSONObject root = new JSONObject(user);
                    JSONObject meta = root.optJSONObject("meta");
                    if (meta != null) {
                        sb.append("Task:   ").append(meta.optString("task","—")).append('\n');
                        sb.append("Model:  ").append(meta.optString("model","—")).append('\n');
                        sb.append("Device: ").append(meta.optString("device","—")).append('\n');
                        sb.append("Size:   ").append(meta.optInt("srcW")).append('×').append(meta.optInt("srcH")).append('\n');
                        sb.append("Mirror: ").append(meta.optBoolean("mirrorX")).append('\n');
                        sb.append("Time:   ").append(meta.optString("ts","—")).append("\n\n");
                    }
                    JSONArray dets = root.optJSONArray("detections");
                    if (dets != null) {
                        sb.append("Detections (").append(dets.length()).append("):\n");
                        for (int i = 0; i < dets.length(); i++) {
                            JSONObject d = dets.getJSONObject(i);
                            sb.append("• ").append(d.optString("name", "id:"+d.optInt("label")))
                                    .append("  p=").append(String.format(Locale.US, "%.2f", d.optDouble("score",0)))
                                    .append("  [x=").append(d.optDouble("x")).append(", y=").append(d.optDouble("y"))
                                    .append(", w=").append(d.optDouble("w")).append(", h=").append(d.optDouble("h")).append("]\n");
                        }
                    }
                } catch (Throwable parse) {
                    sb.append("USER_COMMENT (raw):\n").append(user);
                }
            } else {
                sb.append("(no UserComment / JSON)");
            }
            return sb.toString();
        } catch (Exception e) {
            return "EXIF error: " + e.getMessage();
        }
    }

    private static String nz(String s){ return (s==null||s.isEmpty()) ? "—" : s; }
}
