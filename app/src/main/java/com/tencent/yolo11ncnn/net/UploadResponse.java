package com.tencent.yolo11ncnn.net;

public class UploadResponse {
    public String id;
    public String sha256;   // опционально
    public boolean existed;
    public Double lat;      // опционально
    public Double lon;      // опционально
    public Boolean has_geom;// опционально
}
