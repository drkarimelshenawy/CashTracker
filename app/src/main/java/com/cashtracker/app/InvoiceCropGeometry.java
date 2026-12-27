package com.cashtracker.app;

/** Normalized clockwise TL, TR, BR, BL points. Adapted from Sona3's rectangular
 * and four-corner document editor. No image IO or financial data. */
public final class InvoiceCropGeometry {
    private InvoiceCropGeometry() {}
    public static float[] full() { return new float[]{0,0,1,0,1,1,0,1}; }
    private static float clamp(float value) { return Math.max(0, Math.min(1,value)); }
    public static boolean valid(float[] p) {
        if (p == null || p.length != 8) return false;
        for (float v : p) if (!Float.isFinite(v) || v<0 || v>1) return false;
        for(int i=0;i<4;i++){
            int a=i*2,b=((i+1)%4)*2,c=((i+2)%4)*2;
            float cross=(p[b]-p[a])*(p[c+1]-p[b+1])-(p[b+1]-p[a+1])*(p[c]-p[b]);
            if(cross<0.0004f || Math.hypot(p[b]-p[a],p[b+1]-p[a+1])<0.02) return false;
        }
        return true;
    }
    public static float[] move(float[] points,int corner,float x,float y,boolean free) {
        if(!valid(points)||corner<0||corner>3||!Float.isFinite(x)||!Float.isFinite(y)) return points;
        float[] p=points.clone();
        p[corner*2]=clamp(x);p[corner*2+1]=clamp(y);
        if(!free){
            int xMate=3-corner, yMate=corner^1;
            p[xMate*2]=p[corner*2];p[yMate*2+1]=p[corner*2+1];
        }
        return valid(p)?p:points;
    }
    public static float[] rectangle(float[] p) {
        if(!valid(p))return full();
        float l=1,t=1,r=0,b=0;
        for(int i=0;i<8;i+=2){l=Math.min(l,p[i]);r=Math.max(r,p[i]);t=Math.min(t,p[i+1]);b=Math.max(b,p[i+1]);}
        return new float[]{l,t,r,t,r,b,l,b};
    }
    public static float[] rotateClockwise(float[] p) {
        if(!valid(p))return full();
        float[] out=new float[8];
        for(int i=0;i<4;i++){int j=((i+1)%4)*2;out[j]=1-p[i*2+1];out[j+1]=p[i*2];}
        return out;
    }
    public static int[] outputSize(float[] p,int w,int h,int maxSide) {
        if(!valid(p)||w<1||h<1||maxSide<1)throw new IllegalArgumentException("Invalid crop");
        double width=Math.max(distance(p,0,1,w,h),distance(p,3,2,w,h));
        double height=Math.max(distance(p,0,3,w,h),distance(p,1,2,w,h));
        double scale=Math.min(Math.min(1.,maxSide/Math.max(width,height)),Math.sqrt(5_000_000./(width*height)));
        return new int[]{Math.max(1,(int)Math.round(width*scale)),Math.max(1,(int)Math.round(height*scale))};
    }
    private static double distance(float[] p,int a,int b,int w,int h){return Math.hypot((p[a*2]-p[b*2])*w,(p[a*2+1]-p[b*2+1])*h);}
}
