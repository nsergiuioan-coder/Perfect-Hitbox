package perfecthitbox;

/** Compare rendered geometry in the same coordinate system as the proxy.
 * Uniform size differences already covered by physical dimensions do not
 * require a second profile. Measure triangle corners, not vertex storage. */
public record StateGeometry(Surface mesh,double width,double height) {
    public StateGeometry {
        if(!(width>0 && height>0 && Double.isFinite(width+height)) ||
                mesh.faceCount()==0 || mesh.faceCount()>16384)
            throw new IllegalArgumentException("Invalid state probe");
    }
    public double distance(StateGeometry other){
        int[] a=mesh.indices(), b=other.mesh.indices();
        if(a.length!=b.length)return 1;
        double[] x=mesh.xyz(), y=other.mesh.xyz();
        double total=0;
        for(int i=0;i<a.length;i++){
            int u=3*a[i],v=3*b[i];
            total+=Math.abs(x[u]/width-y[v]/other.width)+
                Math.abs(x[u+1]/height-y[v+1]/other.height)+
                Math.abs(x[u+2]/width-y[v+2]/other.width);
        }
        if(!Double.isFinite(total))throw new IllegalArgumentException("Non-finite probe");
        return Math.min(1,total/(3.*a.length));
    }
    public double response(StateGeometry repeat,StateGeometry changed,StateGeometry confirmation){
        double noise=Math.max(distance(repeat),changed.distance(confirmation));
        double signal=Math.min(distance(changed),repeat.distance(confirmation));
        if(!(signal>Math.max(.001,8*noise)))return 0;
        // With room for a single alternative, prefer a state independently
        // confirmed by physical dimensions over a transient visual gesture.
        boolean resized=(width!=changed.width || height!=changed.height) &&
            width==repeat.width && height==repeat.height &&
            changed.width==confirmation.width && changed.height==confirmation.height;
        return resized?1+signal:signal;
    }
}
