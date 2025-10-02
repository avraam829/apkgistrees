package com.tencent.yolo11ncnn.ui;

import android.content.Context;
import android.graphics.*;
import android.util.AttributeSet;
import android.view.View;

import com.tencent.yolo11ncnn.YOLO11Ncnn;
import com.tencent.yolo11ncnn.core.SegStore;
import com.tencent.yolo11ncnn.core.PoseStore;

import java.util.ArrayList;
import java.util.List;

public class DetectionOverlay extends View {

    public static class Det { public int label; public float score; public float x,y,w,h; }
    public static class Seg { public int label; public float score; public float x,y,w,h; public int mw,mh; public byte[] mask; }
    public static class Pose { public int label; public float score; public float x,y,w,h; public float[] kpts; }

    public interface LabelResolver { String resolve(int index); }
    private LabelResolver labelResolver = null;
    public void setLabelResolver(LabelResolver r){ this.labelResolver = r; }

    private final Paint boxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bonePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint jointPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final List<Det> dets = new ArrayList<>();
    private final List<Seg> segs = new ArrayList<>();
    private final List<Pose> poses = new ArrayList<>();

    private int srcW=0, srcH=0;
    private boolean mirrorX=false;

    private boolean autoSegFromStore = true;
    private boolean autoPoseFromStore = true;

    public DetectionOverlay(Context c){ this(c,null); }
    public DetectionOverlay(Context c, AttributeSet a){
        super(c,a);
        boxPaint.setStyle(Paint.Style.STROKE); boxPaint.setStrokeWidth(3f); boxPaint.setColor(Color.GREEN);
        textPaint.setColor(Color.WHITE); textPaint.setTextSize(32f); textPaint.setShadowLayer(3f,1f,1f,Color.BLACK);
        maskPaint.setStyle(Paint.Style.FILL); maskPaint.setColor(Color.argb(90,0,180,255));
        bonePaint.setStyle(Paint.Style.STROKE); bonePaint.setStrokeWidth(3f); bonePaint.setColor(Color.argb(220,0,255,128));
        jointPaint.setStyle(Paint.Style.FILL); jointPaint.setStrokeWidth(0f); jointPaint.setColor(Color.WHITE);
        setWillNotDraw(false);
    }

    public synchronized void setSourceInfo(int w,int h,boolean mirrorX){ this.srcW=w; this.srcH=h; this.mirrorX=mirrorX; }
    public synchronized void setDetections(List<Det> list){ dets.clear(); if(list!=null)dets.addAll(list); postInvalidateOnAnimation(); }
    public synchronized void setSegs(List<Seg> list){ segs.clear(); if(list!=null)segs.addAll(list); postInvalidateOnAnimation(); }
    public synchronized void setPoses(List<Pose> list){ poses.clear(); if(list!=null)poses.addAll(list); postInvalidateOnAnimation(); }

    @Override protected synchronized void onDraw(Canvas canvas){
        super.onDraw(canvas);
        if (srcW<=0||srcH<=0) return;

        float vw=getWidth(), vh=getHeight();
        float scale = Math.min(vw/srcW, vh/srcH);
        float drawW = srcW*scale, drawH = srcH*scale;
        float offX=(vw-drawW)/2f, offY=(vh-drawH)/2f;

        // SEG (auto)
        List<Seg> toDrawSegs = segs;
        if (autoSegFromStore){
            List<YOLO11Ncnn.YoloSeg> ext = SegStore.get().snapshot();
            if (ext!=null && !ext.isEmpty()){
                ArrayList<Seg> conv = new ArrayList<>(ext.size());
                for (YOLO11Ncnn.YoloSeg s: ext){
                    Seg z=new Seg();
                    z.label=s.label; z.score=s.score; z.x=s.x; z.y=s.y; z.w=s.w; z.h=s.h;
                    z.mw=s.mw; z.mh=s.mh; z.mask=s.mask;
                    conv.add(z);
                }
                toDrawSegs = conv;
            }
        }
        if (toDrawSegs!=null){
            for (Seg s: toDrawSegs){
                float bx=s.x, by=s.y, bw=s.w, bh=s.h;
                if (mirrorX) bx = srcW - (bx + bw);

                if (s.mask!=null && s.mw>0 && s.mh>0){
                    float cellW=(bw*scale)/s.mw, cellH=(bh*scale)/s.mh;
                    float left0=offX+bx*scale, top0=offY+by*scale;
                    int idx=0;
                    for(int j=0;j<s.mh;j++){
                        float top=top0+j*cellH, bottom=top+cellH;
                        for(int i=0;i<s.mw;i++,idx++){
                            if (s.mask[idx]!=0){
                                float left=left0+i*cellW, right=left+cellW;
                                canvas.drawRect(left,top,right,bottom,maskPaint);
                            }
                        }
                    }
                }
                float L=offX+bx*scale, T=offY+by*scale, R=L+bw*scale, B=T+bh*scale;
                canvas.drawRect(L,T,R,B,boxPaint);
                String labelTxt = (labelResolver!=null? labelResolver.resolve(s.label) : null);
                if (labelTxt==null) labelTxt=String.valueOf(s.label);
                canvas.drawText(labelTxt+" "+Math.round(s.score*100f)+"%", L, Math.max(T-6,20), textPaint);
            }
        }

        // POSE (auto)
        List<Pose> toDrawPoses = poses;
        if (autoPoseFromStore){
            List<YOLO11Ncnn.YoloPose> ext = PoseStore.get().snapshot();
            if (ext!=null && !ext.isEmpty()){
                ArrayList<Pose> conv = new ArrayList<>(ext.size());
                for (YOLO11Ncnn.YoloPose p: ext){
                    Pose q=new Pose();
                    q.label=p.label; q.score=p.score; q.x=p.x; q.y=p.y; q.w=p.w; q.h=p.h; q.kpts=p.kpts;
                    conv.add(q);
                }
                toDrawPoses = conv;
            }
        }
        if (toDrawPoses!=null){
            final int[][] pairs = new int[][]{
                    {0,1},{1,3},{0,2},{2,4},{5,6},{5,7},{7,9},{6,8},{8,10},{5,11},{6,12},{11,12},{11,13},{12,14},{13,15},{14,16}
            };
            for (Pose p: toDrawPoses){
                float bx=p.x, by=p.y, bw=p.w, bh=p.h;
                if (mirrorX) bx = srcW - (bx + bw);

                float L=offX+bx*scale, T=offY+by*scale, R=L+bw*scale, B=T+bh*scale;
                canvas.drawRect(L,T,R,B,boxPaint);

                int n = (p.kpts!=null)? (p.kpts.length/3) : 0;
                if (n>=2){
                    // кости
                    for (int[] e: pairs){
                        int a=e[0], b=e[1]; if (a<0||b<0||a>=n||b>=n) continue;
                        float ax=p.kpts[a*3], ay=p.kpts[a*3+1], as=p.kpts[a*3+2];
                        float bxp=p.kpts[b*3], byp=p.kpts[b*3+1], bs=p.kpts[b*3+2];
                        if (as<0.15f || bs<0.15f) continue;
                        if (mirrorX){ ax = srcW-ax; bxp = srcW-bxp; }
                        canvas.drawLine(offX+ax*scale, offY+ay*scale, offX+bxp*scale, offY+byp*scale, bonePaint);
                    }
                    // точки
                    for (int i=0;i<n;i++){
                        float kx=p.kpts[i*3], ky=p.kpts[i*3+1], ks=p.kpts[i*3+2];
                        if (ks<0.15f) continue;
                        if (mirrorX) kx = srcW - kx;
                        canvas.drawCircle(offX+kx*scale, offY+ky*scale, 4f, jointPaint);
                    }
                }
                canvas.drawText("person "+Math.round(p.score*100f)+"%", L, Math.max(T-6,20), textPaint);
            }
        }

        // DET
        for (Det d: dets){
            float x=d.x, y=d.y, w=d.w, h=d.h;
            if (mirrorX) x = srcW - (x + w);
            float L=offX+x*scale, T=offY+y*scale, R=L+w*scale, B=T+h*scale;
            canvas.drawRect(L,T,R,B,boxPaint);
            String labelTxt=(labelResolver!=null?labelResolver.resolve(d.label):null);
            if (labelTxt==null) labelTxt=String.valueOf(d.label);
            canvas.drawText(labelTxt+" "+Math.round(d.score*100f)+"%", L, Math.max(T-6,20), textPaint);
        }
    }
}
