package perfecthitbox;

import java.util.Arrays;

/** Estimate exterior area of an oversized model once. Each orthographic view
 * keeps the closest surface from either end. Neither the view buffers nor
 * the projections are stored in the collision profile. */
final class SurfaceExposure {
    private static final int SIDE=80,PIXELS=SIDE*SIDE;
    private final int[] front=new int[PIXELS],back=new int[PIXELS],hits;
    private final float[] near=new float[PIXELS],far=new float[PIXELS];
    private final double[] projected;
    private final Surface surface;
    private SurfaceExposure(Surface surface){
        this.surface=surface;
        hits=new int[surface.faceCount()];
        projected=new double[surface.xyz().length];
    }

    static void prioritize(Surface surface,double[] scores){
        var exposure=new SurfaceExposure(surface);
        for(int i=0;i<6;i++)exposure.project(i*Math.PI/6,0);
        for(int i=0;i<6;i++)exposure.project(i*Math.PI/3+Math.PI/12,Math.PI/4);
        exposure.project(0,Math.PI/2);
        // Keep area as a secondary criterion for partially obscured details
        // and animation parts that start out inside the body.
        for(int i=0;i<scores.length;i++)scores[i]=Math.sqrt(scores[i])*(1+exposure.hits[i]);
    }
    private void project(double yaw,double pitch){
        double cosYaw=Math.cos(yaw),sy=Math.sin(yaw),cp=Math.cos(pitch),sp=Math.sin(pitch);
        double minU=Double.POSITIVE_INFINITY,maxU=Double.NEGATIVE_INFINITY;
        double minV=minU,maxV=maxU;
        double[] p=projected,xyz=surface.xyz();
        for(int i=0;i<p.length;i+=3){
            double x=xyz[i],y=xyz[i+1],z=xyz[i+2];
            double d=sy*x+cosYaw*z;
            double u=cosYaw*x-sy*z,v=cp*y-sp*d;
            p[i]=u;p[i+1]=v;p[i+2]=cp*d+sp*y;
            minU=Math.min(minU,u);maxU=Math.max(maxU,u);
            minV=Math.min(minV,v);maxV=Math.max(maxV,v);
        }
        if(!(maxU-minU>1e-8 && maxV-minV>1e-8))return;
        double sx=(SIDE-1)/(maxU-minU),syScale=(SIDE-1)/(maxV-minV);
        for(int i=0;i<p.length;i+=3){
            p[i]=(p[i]-minU)*sx;
            p[i+1]=(p[i+1]-minV)*syScale;
        }
        Arrays.fill(front,-1);Arrays.fill(back,-1);
        int[] ix=surface.indices();
        // Bound preprocessing even if thousands of triangles overlap.
        int budget=600000;
        for(int f=0;f<hits.length;f++){
            int a=3*ix[3*f],b=3*ix[3*f+1],c=3*ix[3*f+2];
            double ax=p[a],ay=p[a+1],az=p[a+2];
            double bx=p[b]-ax,by=p[b+1]-ay,bz=p[b+2]-az;
            double cx=p[c]-ax,cy=p[c+1]-ay,cz=p[c+2]-az;
            double det=bx*cy-cx*by;
            if(Math.abs(det)<1e-8)continue;
            int x0=(int)Math.ceil(Math.min(ax,Math.min(p[b],p[c]))-.5);
            int x1=(int)(Math.max(ax,Math.max(p[b],p[c]))-.5);
            int y0=(int)Math.ceil(Math.min(ay,Math.min(p[b+1],p[c+1]))-.5);
            int y1=(int)(Math.max(ay,Math.max(p[b+1],p[c+1]))-.5);
            int area=(1+x1-x0)*(1+y1-y0);
            if(area>budget)continue;
            budget-=area;
            double du=cy/det,dv=-by/det;
            for(int y=y0;y<=y1;y++){
                double u=((x0+.5-ax)*cy-(y+.5-ay)*cx)/det;
                double v=((y+.5-ay)*bx-(x0+.5-ax)*by)/det;
                for(int x=x0;x<=x1;x++,u+=du,v+=dv){
                    if(u<0 || v<0 || u+v>1)continue;
                    float z=(float)(az+u*bz+v*cz);
                    int k=y*SIDE+x;
                    if(front[k]<0 || z<near[k]){front[k]=f;near[k]=z;}
                    if(back[k]<0 || z>far[k]){back[k]=f;far[k]=z;}
                }
            }
        }
        for(int k=0;k<PIXELS;k++)if(front[k]>=0){
            hits[front[k]]++;hits[back[k]]++;
        }
    }
}
