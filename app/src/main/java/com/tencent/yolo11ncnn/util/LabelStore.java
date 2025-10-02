// com.tencent.yolo11ncnn.util.LabelStore
package com.tencent.yolo11ncnn.util;

import android.content.res.AssetManager;
import android.util.Log;

import java.io.*;
import java.util.*;

public class LabelStore {
    private final Map<String, List<String>> cache = new HashMap<>();
    private List<String> labels = Collections.emptyList();
    private String currentKey = null;

    public LabelStore(AssetManager am, String assetPath) {
        switchTo(am, assetPath);
    }

    public synchronized void switchTo(AssetManager am, String assetPath) {
        currentKey = assetPath;
        List<String> fromCache = cache.get(assetPath);
        if (fromCache != null) { labels = fromCache; return; }

        ArrayList<String> tmp = new ArrayList<>();
        try (InputStream is = am.open(assetPath);
             BufferedReader br = new BufferedReader(new InputStreamReader(is))) {
            for (String line; (line = br.readLine()) != null; ) {
                String t = line.trim();
                if (!t.isEmpty()) tmp.add(t);
            }
            labels = Collections.unmodifiableList(tmp);
            cache.put(assetPath, labels);
            Log.i("LabelStore", "Loaded labels: " + assetPath + " (" + labels.size() + ")");
        } catch (Exception e) {
            labels = Collections.emptyList();
            Log.w("LabelStore", "No assets/" + assetPath + " found, using numeric ids");
        }
    }

    public String name(int idx) {
        return (idx >= 0 && idx < labels.size()) ? labels.get(idx) : null;
    }

    public int size() { return labels.size(); }

    public String currentAsset() { return currentKey; }
}
