package com.tencent.yolo11ncnn;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.tencent.yolo11ncnn.media.GalleryRepository;
import com.tencent.yolo11ncnn.media.PhotoGridAdapter;
import com.tencent.yolo11ncnn.upload.UploadRepository;

import java.util.ArrayList;
import java.util.List;

public class GalleryActivity extends AppCompatActivity {
    private static final int REQ_READ = 2001;

    private RecyclerView recycler;
    private PhotoGridAdapter adapter;
    private final List<Uri> items = new ArrayList<>();

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_gallery);

        // Toolbar с меню «облако»
        Toolbar tb = findViewById(R.id.topBar);
        tb.inflateMenu(R.menu.menu_gallery);
        tb.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.action_upload_all) {
                if (items.isEmpty()) {
                    Toast.makeText(this, "Нет фотографий для отправки", Toast.LENGTH_SHORT).show();
                } else {
                    UploadRepository.enqueueBulkUpload(this, new ArrayList<>(items));
                    Toast.makeText(this, "Поставлено в очередь: " + items.size(), Toast.LENGTH_SHORT).show();
                }
                return true;
            }
            return false;
        });

        recycler = findViewById(R.id.recycler);
        recycler.setLayoutManager(new GridLayoutManager(this, 3));
        adapter = new PhotoGridAdapter(items, uri -> {
            Intent i = new Intent(this, PhotoDetailActivity.class);
            i.setData(uri);
            startActivity(i);
        });
        recycler.setAdapter(adapter);

        ensurePermAndLoad();
    }

    private void ensurePermAndLoad() {
        String perm = Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_IMAGES
                : Manifest.permission.READ_EXTERNAL_STORAGE;

        if (ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED) {
            loadMedia();
        } else {
            requestPermissions(new String[]{perm}, REQ_READ);
        }
    }

    @Override public void onRequestPermissionsResult(int code, @NonNull String[] p, @NonNull int[] r) {
        super.onRequestPermissionsResult(code, p, r);
        if (code == REQ_READ && r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) {
            loadMedia();
        } else {
            finish();
        }
    }

    private void loadMedia() {
        items.clear();
        items.addAll(GalleryRepository.loadGisTreesImages(this));
        adapter.notifyDataSetChanged();
    }
}
