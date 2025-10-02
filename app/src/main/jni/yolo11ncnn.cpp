#include <jni.h>
#include <android/asset_manager_jni.h>
#include <android/bitmap.h>
#include <android/log.h>

#include <string>
#include <vector>
#include <algorithm>

#include <platform.h>
#include "yolo11.h"

#include <opencv2/core/core.hpp>
#include <opencv2/imgproc/imgproc.hpp>

#define LOG_TAG "YOLO11_NCNN"
#define ALOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define ALOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)

static YOLO11* g_yolo11 = nullptr;
static ncnn::Mutex g_lock;
static int g_taskid = 0; // 0=det,1=seg,2=pose,3=cls,4=obb

// YUV420 -> NV21
static void to_nv21_from_yuv420(const uint8_t* y,const uint8_t* u,const uint8_t* v,
                                int y_row,int u_row,int v_row,int y_pix,int u_pix,int v_pix,
                                int w,int h,std::vector<uint8_t>& nv21_out)
{
    nv21_out.resize(w*h + (w*h/2));
    uint8_t* Ydst = nv21_out.data();
    for (int r=0;r<h;++r){
        const uint8_t* ys = y + r*y_row;
        uint8_t* yd = Ydst + r*w;
        for (int c=0;c<w;++c) yd[c] = ys[c*y_pix];
    }
    uint8_t* UVdst = nv21_out.data() + w*h;
    int hh=h/2, ww=w/2;
    for (int r=0;r<hh;++r){
        const uint8_t* vs = v + r*v_row;
        const uint8_t* us = u + r*u_row;
        uint8_t* ud = UVdst + r*w;
        for (int c=0;c<ww;++c){
            ud[2*c+0] = vs[c*v_pix];
            ud[2*c+1] = us[c*u_pix];
        }
    }
}

// NV21 rotate
static void rotate_nv21(const uint8_t* src,int w,int h,std::vector<uint8_t>& dst,int rt)
{
    int outw = (rt==6||rt==8)? h : w;
    int outh = (rt==6||rt==8)? w : h;
    dst.resize(outw*outh + outw*outh/2);
    ncnn::kanna_rotate_c1(src,w,h,w, dst.data(),outw,outh,outw,rt);
    const uint8_t* srcUV = src + w*h;
    uint8_t* dstUV = dst.data() + outw*outh;
    ncnn::kanna_rotate_c2(srcUV,w/2,h/2,w, dstUV,outw/2,outh/2,outw,rt);
}

// build Java arrays
static jobjectArray make_det_array(JNIEnv* env, const std::vector<Object>& objs)
{
    jclass detCls = env->FindClass("com/tencent/yolo11ncnn/YOLO11Ncnn$YoloDet");
    if (!detCls) { ALOGE("FindClass YoloDet failed"); return nullptr; }
    jmethodID ctor = env->GetMethodID(detCls,"<init>","()V");
    jfieldID fLabel=env->GetFieldID(detCls,"label","I");
    jfieldID fScore=env->GetFieldID(detCls,"score","F");
    jfieldID fX=env->GetFieldID(detCls,"x","F");
    jfieldID fY=env->GetFieldID(detCls,"y","F");
    jfieldID fW=env->GetFieldID(detCls,"w","F");
    jfieldID fH=env->GetFieldID(detCls,"h","F");
    jobjectArray arr = env->NewObjectArray((jsize)objs.size(), detCls, nullptr);
    for (size_t i=0;i<objs.size();++i){
        const Object& o = objs[i];
        jobject det = env->NewObject(detCls, ctor);
        env->SetIntField(det,fLabel,(jint)o.label);
        env->SetFloatField(det,fScore,(jfloat)o.prob);
        env->SetFloatField(det,fX,(jfloat)o.rect.x);
        env->SetFloatField(det,fY,(jfloat)o.rect.y);
        env->SetFloatField(det,fW,(jfloat)o.rect.width);
        env->SetFloatField(det,fH,(jfloat)o.rect.height);
        env->SetObjectArrayElement(arr,(jsize)i,det);
        env->DeleteLocalRef(det);
    }
    return arr;
}

static jobjectArray make_seg_array(JNIEnv* env, const std::vector<Object>& objs)
{
    jclass segCls = env->FindClass("com/tencent/yolo11ncnn/YOLO11Ncnn$YoloSeg");
    if (!segCls) { ALOGE("FindClass YoloSeg failed"); return nullptr; }
    jmethodID ctor = env->GetMethodID(segCls,"<init>","()V");
    jfieldID fLabel=env->GetFieldID(segCls,"label","I");
    jfieldID fScore=env->GetFieldID(segCls,"score","F");
    jfieldID fX=env->GetFieldID(segCls,"x","F");
    jfieldID fY=env->GetFieldID(segCls,"y","F");
    jfieldID fW=env->GetFieldID(segCls,"w","F");
    jfieldID fH=env->GetFieldID(segCls,"h","F");
    jfieldID fMW=env->GetFieldID(segCls,"mw","I");
    jfieldID fMH=env->GetFieldID(segCls,"mh","I");
    jfieldID fMask=env->GetFieldID(segCls,"mask","[B");

    jobjectArray arr = env->NewObjectArray((jsize)objs.size(), segCls, nullptr);
    for (size_t i=0;i<objs.size();++i){
        const Object& o = objs[i];
        int mw = (o.mask.empty()?0:o.mask.cols);
        int mh = (o.mask.empty()?0:o.mask.rows);
        size_t mlen = (size_t)mw*(size_t)mh;
        jbyteArray jmask=nullptr;
        if (mlen>0){
            jmask = env->NewByteArray((jsize)mlen);
            env->SetByteArrayRegion(jmask,0,(jsize)mlen, reinterpret_cast<const jbyte*>(o.mask.data));
        }
        jobject seg = env->NewObject(segCls, ctor);
        env->SetIntField(seg,fLabel,(jint)o.label);
        env->SetFloatField(seg,fScore,(jfloat)o.prob);
        env->SetFloatField(seg,fX,(jfloat)o.rect.x);
        env->SetFloatField(seg,fY,(jfloat)o.rect.y);
        env->SetFloatField(seg,fW,(jfloat)o.rect.width);
        env->SetFloatField(seg,fH,(jfloat)o.rect.height);
        env->SetIntField(seg,fMW,(jint)mw);
        env->SetIntField(seg,fMH,(jint)mh);
        if (jmask){ env->SetObjectField(seg,fMask,jmask); env->DeleteLocalRef(jmask); }
        env->SetObjectArrayElement(arr,(jsize)i,seg);
        env->DeleteLocalRef(seg);
    }
    return arr;
}

static jobjectArray make_pose_array(JNIEnv* env, const std::vector<Object>& objs)
{
    jclass poseCls = env->FindClass("com/tencent/yolo11ncnn/YOLO11Ncnn$YoloPose");
    if (!poseCls) { ALOGE("FindClass YoloPose failed"); return nullptr; }
    jmethodID ctor = env->GetMethodID(poseCls,"<init>","()V");
    jfieldID fLabel=env->GetFieldID(poseCls,"label","I");
    jfieldID fScore=env->GetFieldID(poseCls,"score","F");
    jfieldID fX=env->GetFieldID(poseCls,"x","F");
    jfieldID fY=env->GetFieldID(poseCls,"y","F");
    jfieldID fW=env->GetFieldID(poseCls,"w","F");
    jfieldID fH=env->GetFieldID(poseCls,"h","F");
    jfieldID fKpts=env->GetFieldID(poseCls,"kpts","[F");

    jobjectArray arr = env->NewObjectArray((jsize)objs.size(), poseCls, nullptr);
    for (size_t i=0;i<objs.size();++i){
        const Object& o = objs[i];
        jobject pose = env->NewObject(poseCls, ctor);
        env->SetIntField(pose,fLabel,(jint)o.label);
        env->SetFloatField(pose,fScore,(jfloat)o.prob);
        env->SetFloatField(pose,fX,(jfloat)o.rect.x);
        env->SetFloatField(pose,fY,(jfloat)o.rect.y);
        env->SetFloatField(pose,fW,(jfloat)o.rect.width);
        env->SetFloatField(pose,fH,(jfloat)o.rect.height);

        int n=(int)o.keypoints.size();
        if (n>0){
            std::vector<float> tmp((size_t)n*3);
            for (int k=0;k<n;k++){
                tmp[k*3+0]=o.keypoints[k].p.x;
                tmp[k*3+1]=o.keypoints[k].p.y;
                tmp[k*3+2]=o.keypoints[k].prob;
            }
            jfloatArray jk = env->NewFloatArray((jsize)tmp.size());
            if (jk){
                env->SetFloatArrayRegion(jk,0,(jsize)tmp.size(), tmp.data());
                env->SetObjectField(pose,fKpts,jk);
                env->DeleteLocalRef(jk);
            }
        }
        env->SetObjectArrayElement(arr,(jsize)i,pose);
        env->DeleteLocalRef(pose);
    }
    return arr;
}

// безопасный вызов статических колбэков, используя класс thiz (исключаем проблемы ClassLoader)
static void call_onSegResults(JNIEnv* env, jobject thiz, jobjectArray segArr){
    if (!segArr) return;
    jclass cls = env->GetObjectClass(thiz);
    if (!cls){ ALOGE("GetObjectClass(thiz) failed"); return; }
    jmethodID mid = env->GetStaticMethodID(cls, "onSegResults",
                                           "([Lcom/tencent/yolo11ncnn/YOLO11Ncnn$YoloSeg;)V");
    if (!mid){ ALOGE("GetStaticMethodID onSegResults failed"); return; }
    env->CallStaticVoidMethod(cls, mid, segArr);
    if (env->ExceptionCheck()){ env->ExceptionDescribe(); env->ExceptionClear(); ALOGE("Exception in onSegResults"); }
}

static void call_onPoseResults(JNIEnv* env, jobject thiz, jobjectArray poseArr){
    if (!poseArr) return;
    jclass cls = env->GetObjectClass(thiz);
    if (!cls){ ALOGE("GetObjectClass(thiz) failed"); return; }
    jmethodID mid = env->GetStaticMethodID(cls, "onPoseResults",
                                           "([Lcom/tencent/yolo11ncnn/YOLO11Ncnn$YoloPose;)V");
    if (!mid){ ALOGE("GetStaticMethodID onPoseResults failed"); return; }
    env->CallStaticVoidMethod(cls, mid, poseArr);
    if (env->ExceptionCheck()){ env->ExceptionDescribe(); env->ExceptionClear(); ALOGE("Exception in onPoseResults"); }
}

// JNI loadModel
extern "C" JNIEXPORT jboolean JNICALL
Java_com_tencent_yolo11ncnn_YOLO11Ncnn_loadModel(JNIEnv* env, jobject /*thiz*/,
                                                 jobject assetManager, jint taskid, jint modelid, jint deviceid)
{
    AAssetManager* mgr = AAssetManager_fromJava(env, assetManager);

    const char* tasknames[5]  = {"", "_seg", "_pose", "_cls", "_obb"};
    const char* modeltypes[3] = {"n", "s", "m"};

    std::string parampath = std::string("yolo11")+modeltypes[(int)modelid]+tasknames[(int)taskid]+".ncnn.param";
    std::string modelpath = std::string("yolo11")+modeltypes[(int)modelid]+tasknames[(int)taskid]+".ncnn.bin";

    bool use_gpu    = ((int)deviceid == 1);
    bool use_turnip = ((int)deviceid == 2);

    ncnn::MutexLockGuard g(g_lock);

    delete g_yolo11; g_yolo11=nullptr;
    ncnn::destroy_gpu_instance();
    if (use_turnip) ncnn::create_gpu_instance("libvulkan_freedreno.so");
    else if (use_gpu) ncnn::create_gpu_instance();

    if (taskid==0) g_yolo11 = new YOLO11_det();
    if (taskid==1) g_yolo11 = new YOLO11_seg();
    if (taskid==2) g_yolo11 = new YOLO11_pose();
    if (taskid==3) g_yolo11 = new YOLO11_cls();
    if (taskid==4) g_yolo11 = new YOLO11_obb();

    if (!g_yolo11) return JNI_FALSE;

    g_yolo11->load(mgr, parampath.c_str(), modelpath.c_str(), use_gpu || use_turnip);

    int target = 320; if (modelid==1) target=480; if (modelid==2) target=640;
    g_yolo11->set_det_target_size(target);

    g_taskid = (int)taskid;
    ALOGD("Model loaded: task=%d, model=%d, gpu=%d", g_taskid, (int)modelid, (int)(use_gpu||use_turnip));
    return JNI_TRUE;
}

// JNI detectYuv420
extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_tencent_yolo11ncnn_YOLO11Ncnn_detectYuv420(JNIEnv* env, jobject thiz,
                                                    jbyteArray jy, jbyteArray ju, jbyteArray jv,
                                                    jint y_row, jint u_row, jint v_row,
                                                    jint y_pix, jint u_pix, jint v_pix,
                                                    jint width, jint height, jint rotationDegrees, jboolean /*mirrorX*/)
{
    if (!g_yolo11) return nullptr;

    jsize ylen=env->GetArrayLength(jy), ulen=env->GetArrayLength(ju), vlen=env->GetArrayLength(jv);
    std::vector<uint8_t> y((size_t)ylen), u((size_t)ulen), v((size_t)vlen);
    env->GetByteArrayRegion(jy,0,ylen, reinterpret_cast<jbyte*>(y.data()));
    env->GetByteArrayRegion(ju,0,ulen, reinterpret_cast<jbyte*>(u.data()));
    env->GetByteArrayRegion(jv,0,vlen, reinterpret_cast<jbyte*>(v.data()));

    std::vector<uint8_t> nv21;
    to_nv21_from_yuv420(y.data(),u.data(),v.data(), y_row,u_row,v_row, y_pix,u_pix,v_pix, width,height, nv21);

    int rt=1; if (rotationDegrees==90) rt=6; else if (rotationDegrees==180) rt=3; else if (rotationDegrees==270) rt=8;
    std::vector<uint8_t> nv21_rot;
    rotate_nv21(nv21.data(), width, height, nv21_rot, rt);

    int outw = (rt==6||rt==8) ? height : width;
    int outh = (rt==6||rt==8) ? width  : height;

    cv::Mat rgb(outh, outw, CV_8UC3);
    ncnn::yuv420sp2rgb(nv21_rot.data(), outw, outh, rgb.data);

    std::vector<Object> objects;
    { ncnn::MutexLockGuard g(g_lock); g_yolo11->detect(rgb, objects); }

    // параллельный колбэк для seg/pose
    if (g_taskid==1){
        jobjectArray segArr = make_seg_array(env, objects);
        if (segArr){ call_onSegResults(env, thiz, segArr); env->DeleteLocalRef(segArr); }
    } else if (g_taskid==2){
        jobjectArray poseArr = make_pose_array(env, objects);
        if (poseArr){ call_onPoseResults(env, thiz, poseArr); env->DeleteLocalRef(poseArr); }
    }

    return make_det_array(env, objects);
}

// JNI detectBitmap
extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_tencent_yolo11ncnn_YOLO11Ncnn_detectBitmap(JNIEnv* env, jobject thiz, jobject bitmap)
{
    if (!g_yolo11 || !bitmap) return nullptr;

    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS) return nullptr;
    void* pixels=nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS) return nullptr;

    cv::Mat rgba(info.height, info.width, CV_8UC4, pixels);
    cv::Mat rgb; cv::cvtColor(rgba, rgb, cv::COLOR_RGBA2RGB);
    AndroidBitmap_unlockPixels(env, bitmap);

    std::vector<Object> objects;
    { ncnn::MutexLockGuard g(g_lock); g_yolo11->detect(rgb, objects); }

    if (g_taskid==1){
        jobjectArray segArr = make_seg_array(env, objects);
        if (segArr){ call_onSegResults(env, thiz, segArr); env->DeleteLocalRef(segArr); }
    } else if (g_taskid==2){
        jobjectArray poseArr = make_pose_array(env, objects);
        if (poseArr){ call_onPoseResults(env, thiz, poseArr); env->DeleteLocalRef(poseArr); }
    }

    return make_det_array(env, objects);
}
