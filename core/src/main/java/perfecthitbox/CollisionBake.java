package perfecthitbox;

import java.util.Arrays;
import java.util.BitSet;

/** Offline only. Sample triangle shells, preserving gaps, then greedily merge
 * occupied cells into normalized prisms. No model data is stored in the file. */
public final class CollisionBake {
    private static final int N=50;
    private CollisionBake() {}
    private static int at(int x,int y,int z){return (x*N+y)*N+z;}
    public static float[] cells(Surface mesh,double width,double height) {
        if(!(width>0 && height>0) || mesh.faceCount()==0 || mesh.faceCount()>250000)
            throw new IllegalArgumentException("Invalid dimensions or triangle count");
        var v=mesh.xyz();
        var index=mesh.indices();
        double[] dim={width,height,width};
        double[] lo={Double.MAX_VALUE,Double.MAX_VALUE,Double.MAX_VALUE};
        double[] hi={-Double.MAX_VALUE,-Double.MAX_VALUE,-Double.MAX_VALUE};
        for(int p:index)for(int k=0;k<3;k++){
            double a=v[3*p+k];
            if(!(Math.abs(a/dim[k])<8))throw new IllegalArgumentException("Out of range");
            lo[k]=Math.min(lo[k],a);
            hi[k]=Math.max(hi[k],a);
        }
        double step=.002;
        for(int k=0;k<3;k++)step=Math.max(step,(hi[k]-lo[k])/(N-2));
        var filled=new BitSet(N*N*N);
        int[] pos=new int[3];
        long budget=16000000;
        for(int i=0;i<index.length;i+=3) {
            int a=index[i]*3,b=index[i+1]*3,c=index[i+2]*3;
            double span=0;
            for(int j=0;j<3;j++)
                span=Math.max(span,Math.max(v[a+j],Math.max(v[b+j],v[c+j]))-Math.min(v[a+j],Math.min(v[b+j],v[c+j])));
            int n=Math.max(1,(int)Math.ceil(2*span/step));
            if((budget-=(n+1)*(n+2)/2)<0)throw new IllegalArgumentException("Too many samples");
            for(int u=0;u<=n;u++)for(int w=0;w<=n-u;w++){
                for(int j=0;j<3;j++) {
                    double p=v[a+j]+(u*(v[b+j]-v[a+j])+w*(v[c+j]-v[a+j]))/n;
                    pos[j]=(int)((p-lo[j])/step+.5);
                }
                filled.set(at(pos[0],pos[1],pos[2]));
            }
        }
        float[] out=new float[6*8192];
        int used=0;
        for(int id=filled.nextSetBit(0);id>=0;id=filled.nextSetBit(id+1)){
            int x=id/(N*N),y=id/N%N,z=id%N,X=x+1,Y=y+1,Z=z+1;
            while(Z<N && filled.get(at(x,y,Z)))Z++;
            while(Y<N && filled.nextClearBit(at(x,Y,z))>=at(x,Y,Z))Y++;
            grow:while(X<N) {
                for(int j=y;j<Y;j++)if(filled.nextClearBit(at(X,j,z))<at(X,j,Z))break grow;
                X++;
            }
            for(int i=x;i<X;i++)for(int j=y;j<Y;j++)filled.clear(at(i,j,z),at(i,j,Z));
            if(used==out.length)throw new IllegalArgumentException("Too many cells");
            for(int k=0;k<3;k++){
                double pad=Math.min(.002,dim[k]*.0015);
                double l=lo[k]+((k==0?x:k==1?y:z)-.51)*step;
                double h=lo[k]+((k==0?X:k==1?Y:Z)-.49)*step;
                out[used+k]=(float)Math.max(-8,Math.max(l,lo[k]-pad)/dim[k]);
                out[used+3+k]=(float)Math.min(8,Math.min(h,hi[k]+pad)/dim[k]);
                if(!(out[used+k]<out[used+k+3]))throw new IllegalArgumentException("Empty cell");
            }
            used+=6;
        }
        return Arrays.copyOf(out,used);
    }
}
