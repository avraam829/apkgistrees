package com.tencent.yolo11ncnn.net;

import android.util.Log;

import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.logging.HttpLoggingInterceptor;
import retrofit2.Retrofit;
import retrofit2.converter.moshi.MoshiConverterFactory;

public final class NetworkClient {
    private static volatile ApiService API;
    private static final String BASE_URL = "https://gistrees.ru/"; // со слэшем

    private NetworkClient(){}

    public static ApiService api() {
        if (API == null) {
            synchronized (NetworkClient.class) {
                if (API == null) {
                    HttpLoggingInterceptor log = new HttpLoggingInterceptor(
                            msg -> Log.d("HTTP", msg)
                    );
                    log.setLevel(HttpLoggingInterceptor.Level.BASIC);

                    OkHttpClient ok = new OkHttpClient.Builder()
                            .addInterceptor(log)
                            .connectTimeout(30, TimeUnit.SECONDS)
                            .readTimeout(180, TimeUnit.SECONDS)
                            .writeTimeout(180, TimeUnit.SECONDS)
                            .build();

                    Retrofit rt = new Retrofit.Builder()
                            .baseUrl(BASE_URL)
                            .client(ok)
                            .addConverterFactory(MoshiConverterFactory.create())
                            .build();

                    API = rt.create(ApiService.class);
                }
            }
        }
        return API;
    }
}
