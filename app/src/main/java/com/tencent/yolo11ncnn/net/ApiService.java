package com.tencent.yolo11ncnn.net;

import okhttp3.MultipartBody;
import okhttp3.RequestBody;
import retrofit2.Call;
import retrofit2.http.Multipart;
import retrofit2.http.POST;
import retrofit2.http.Part;

public interface ApiService {
    @Multipart
    @POST("api/v1/photos")
    Call<UploadResponse> uploadPhoto(
            @Part MultipartBody.Part file,
            @Part("content_sha256") RequestBody sha256,
            @Part("device_id") RequestBody deviceId,
            @Part("exif_user_comment") RequestBody userComment,
            @Part("shot_time") RequestBody shotTime,
            @Part("lat") RequestBody lat,   // NEW
            @Part("lon") RequestBody lon    // NEW
    );
}
