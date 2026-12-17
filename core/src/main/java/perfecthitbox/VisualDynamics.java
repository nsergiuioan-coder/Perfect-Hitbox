package perfecthitbox;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import perfecthitbox.VisualAlignment.Transform;

/** Optional local-space registration of passive appendages that settle after
 * an initial displacement. Construct once from a verified generic profile.
 * The server owns the timeline. No actor, input or world state is changed. */
public final class VisualDynamics {
    private static final int MAX_PARTS=24,MAX_TRANSFORMS=127;
    private static final double MAX_SHIFT=2,MAX_RESIDUAL=1./64;
    private final MotionCurves curves;
    private final int[][] moving,stationary;
    private final int corners,compact;
    private final int[] identity;
    private final double[][] amplitudes;

    /** Count check only. Actual degenerate positions are checked again against
     * the interpolated reference for every compact pass. */
    public boolean accepts(int n){return n==corners || n>0 && n==compact;}

    private VisualDynamics(MotionCurves curves,List<int[]> moving,List<int[]> stationary){
        this.curves=curves;
        this.moving=moving.toArray(int[][]::new);
        this.stationary=stationary.toArray(int[][]::new);
        corners=curves.slots[0].length/3;
        identity=new int[corners];
        for(int i=0;i<corners;i++)identity[i]=i;
        amplitudes=new double[this.stationary.length][4];
        var p=curves.paths[0];var slots=curves.slots;
        for(int j=0;j<this.stationary.length;j++){
            var a=amplitudes[j];
            for(int i:this.stationary[j])for(int axis=0;axis<3;axis++){
                int k=3*i+axis,offset=axis==1?1:0;
                double center=p[slots[4][k]];
                double low=p[slots[1][k]]-center,high=p[slots[7][k]]-center;
                a[offset]+=low*low;
                a[offset+2]+=high*high;
            }
        }
        int n=0;
        for(int i=0;i<corners;i+=3){
            var v=angular(i,4,1,1);
            if(sq(cross(sub(angular(i+1,4,1,1),v),sub(angular(i+2,4,1,1),v)))>0)n+=3;
        }
        compact=n;
    }

    /** Caller excludes view, nonrotating, scaled, ID- or local-yaw-driven,
     * initial-angle and already marked visual profiles. */
    static VisualDynamics infer(MotionCurves c){
        if(c==null || c.step<1 || c.period!=0 ||
                c.paths.length<3 || c.slots.length!=9 || c.staticValues!=null)return null;
        int n=c.slots[4].length/3;
        if(n<6 || n>3*PoseProfile.MAX_FACES)return null;
        if(c.ageDriven)return settling(c);
        if(c.start!=1)return null;
        var varying=new boolean[c.paths[0].length];
        long early=0,late=0;
        int split=c.paths.length/3;
        for(int p=0;p<varying.length;p++){
            int min=c.paths[0][p],max=min;
            for(int t=1;t<c.paths.length;t++){
                min=Math.min(min,c.paths[t][p]);max=Math.max(max,c.paths[t][p]);
            }
            varying[p]=max-min>1;
        }
        // Damping is measured at neutral head and pitch. The temporal mask
        // covers all angles so no moving vertex enters a stationary hinge.
        var active=new boolean[n];
        double[] xyz=new double[3*n];int[] indices=new int[n];
        for(int k=0;k<3*n;k++){
            for(short[] row:c.slots)if(varying[row[k]])active[k/3]=true;
            int id=c.slots[4][k];
            for(int t=1;t<=split;t++){
                int last=c.paths.length-t;
                early+=Math.abs(c.paths[t][id]-c.paths[t-1][id]);
                late+=Math.abs(c.paths[last][id]-c.paths[last-1][id]);
            }
            xyz[k]=c.paths[0][id]/c.scale;
            indices[k/3]=k/3;
        }
        if(early<c.scale/2 || late*2>early)return null;
        var moving=new ArrayList<int[]>();
        var stationary=new ArrayList<int[]>();
        int changed=0;
        for(var group:VisualAlignment.components(new Surface(xyz,indices))){
            boolean variable=false;
            for(int i:group)if(active[i]){variable=true;break;}
            if(variable){
                changed+=group.length;
                moving.add(group);
                if(changed>n/2 || moving.size()>MAX_PARTS)return null;
            }else if(group.length>=3)stationary.add(group);
        }
        return moving.size()<2 || stationary.isEmpty()?null:new VisualDynamics(c,moving,stationary);
    }

    // In a timed startup animation the main body can settle while passive
    // parts still swing. Only register these parts, identified across all
    // calibration angles without changing the underlying clock or pose.
    private static VisualDynamics settling(MotionCurves c){
        if(c.paths.length<6 || c.start<=1)return null;
        int n=c.slots[4].length/3;
        var xyz=new double[3*n];var indices=new int[n];
        for(int i=0;i<3*n;i++){
            xyz[i]=c.paths[0][c.slots[4][i]]/c.scale;
            indices[i/3]=i/3;
        }
        int count=c.paths[0].length,split=c.paths.length/3;
        var first=new long[count];var last=new long[count];var total=new long[count];
        var tail=new boolean[count];
        for(int k=0;k<count;k++){
            int min=c.paths[c.paths.length-split-1][k],max=min;
            for(int t=1;t<c.paths.length;t++){
                long d=c.paths[t][k]-c.paths[t-1][k];
                total[k]+=d*d;
                if(t<=split)first[k]+=d*d;
                if(t>=c.paths.length-split){
                    last[k]+=d*d;
                    min=Math.min(min,c.paths[t][k]);max=Math.max(max,c.paths[t][k]);
                }
            }
            tail[k]=max-min>1;
        }
        var moving=new ArrayList<int[]>();var rest=new ArrayList<int[]>();
        int changed=0;
        for(var group:VisualAlignment.components(new Surface(xyz,indices))){
            long early=0,late=0,neutral=0,peak=0;
            boolean stillMoving=false;
            for(int angle=0;angle<c.slots.length;angle++){
                long energy=0;
                for(int i:group)for(int j=0;j<3;j++){
                    int k=c.slots[angle][3*i+j];
                    stillMoving|=tail[k];
                    early+=first[k];late+=last[k];energy+=total[k];
                }
                peak=Math.max(peak,energy);
                if(angle==4)neutral=energy;
            }
            if(!stillMoving){rest.add(group);continue;}
            if(early<4*late || peak<=4*neutral || neutral==0)return null;
            moving.add(group);
            changed+=group.length;
            if(changed>n/2 || moving.size()>MAX_PARTS)return null;
        }
        return moving.size()<2 || rest.isEmpty()?null:new VisualDynamics(c,moving,rest);
    }

    private Vec angular(int i,int angle,double width,double height){
        var s=curves.slots[angle];
        var p=curves.paths[0];
        return new Vec(width*p[s[3*i]]/curves.scale,height*p[s[3*i+1]]/curves.scale,
                       width*p[s[3*i+2]]/curves.scale);
    }
    private Vec blend(int i,int base,double width,double height,double a,double b,double c){
        var p=curves.paths[0];var slots=curves.slots;
        var left=slots[base];var middle=slots[base+1];var right=slots[base+2];
        int x=3*i,y=x+1,z=x+2;
        return new Vec((a*p[left[x]]+b*p[middle[x]]+c*p[right[x]])*width/curves.scale,
                       (a*p[left[y]]+b*p[middle[y]]+c*p[right[y]])*height/curves.scale,
                       (a*p[left[z]]+b*p[middle[z]]+c*p[right[z]])*width/curves.scale);
    }

    /** For a hinge with a stop, the shorter arc does not include information
     * from the opposite side. Interpolate only that arc, preserving a shared
     * pivot. The original profile remains the fallback for every other part.
     * xyz is the fresh normalized output, not a cached or shared sample. */
    public void pitch(double[] xyz,double width,double height,double head,double pitch){
        if(curves.ageDriven || xyz.length!=3*corners || !dimensions(width,height) || !Double.isFinite(head+pitch) ||
                pitch==0 || Math.abs(pitch)>=35)return;
        double angle=Math.toRadians(Math.clamp(head,-45,45));
        double sum=(1-Math.cos(angle))/(1-Math.cos(Math.PI/4)),diff=Math.sin(angle)/Math.sin(Math.PI/4);
        double l=(sum-diff)*.5,m=1-sum,r=(sum+diff)*.5;
        double f=Math.abs(pitch/35),w2=width*width,h2=height*height,noise=Math.sqrt(2*w2+h2);
        for(int k=0;k<stationary.length;k++){
            var ids=stationary[k];
            var amp=amplitudes[k];
            double low=w2*amp[0]+h2*amp[1],high=w2*amp[2]+h2*amp[3];
            double delta=Math.sqrt(high/ids.length)-Math.sqrt(low/ids.length);
            if(Math.abs(delta)<=noise || (delta<0)!=(pitch>=0))continue;
            var from=new Vec[ids.length];
            var to=new Vec[ids.length];
            for(int j=0;j<ids.length;j++){
                from[j]=blend(ids[j],3,width,height,l,m,r);
                to[j]=blend(ids[j],pitch<0?0:6,width,height,l,m,r);
            }
            var fit=rotation(from,to);
            if(fit==null)continue;
            var axis=axis(fit);
            double theta=angle(fit);
            if(axis==null || theta<1e-7 || theta>Math.PI-.001)continue;
            double scale=Math.sin(theta*f/2)/Math.sin(theta/2);
            double a=scale*Math.sin((f-1)*theta/2),b=f-scale*Math.cos((f-1)*theta/2);
            boolean valid=true;
            for(int j=0;j<ids.length;j++){
                double dx=to[j].x()-from[j].x(),dy=to[j].y()-from[j].y(),dz=to[j].z()-from[j].z();
                double x=axis.x(),y=axis.y(),z=axis.z(),along=b*(x*dx+y*dy+z*dz);
                // axis x (axis x d) = axis (axis . d) - d
                to[j]=new Vec((from[j].x()+dx*(f-b)+a*(y*dz-z*dy)+along*x)/width,
                              (from[j].y()+dy*(f-b)+a*(z*dx-x*dz)+along*y)/height,
                              (from[j].z()+dz*(f-b)+a*(x*dy-y*dx)+along*z)/width);
                if(!bounded(to[j],8)){valid=false;break;}
            }
            if(valid)for(int j=0;j<ids.length;j++){
                int p=3*ids[j];
                xyz[p]=to[j].x();xyz[p+1]=to[j].y();xyz[p+2]=to[j].z();
            }
        }
    }

    private static boolean dimensions(double w,double h){
        return w>0 && h>0 && Double.isFinite(w+h);
    }
    private static boolean bounded(Vec v,double limit){
        return Math.abs(v.x())<=limit && Math.abs(v.y())<=limit && Math.abs(v.z())<=limit;
    }
    private static Vec point(Surface s,int i){
        var v=s.xyz();int p=3*s.indices()[i];
        return new Vec(v[p],v[p+1],v[p+2]);
    }
    private static boolean valid(Surface s){
        if(s==null || s.indices()==null || s.xyz()==null || s.indices().length%3!=0 ||
                s.indices().length>PoseProfile.MAX_FACES*3 || s.xyz().length>PoseProfile.MAX_FACES*9 ||
                s.xyz().length%3!=0)return false;
        for(int i:s.indices())if(i<0 || i>=s.xyz().length/3)return false;
        for(double x:s.xyz())if(!(Math.abs(x)<=256))return false;
        return true;
    }

    // Only remove exactly collapsed triangles, never remap by proximity.
    private static int[] map(Surface source,Surface target){
        int n=target.indices().length,m=source.indices().length;
        int[] map=new int[n];
        if(n==m){for(int i=0;i<n;i++)map[i]=i;return map;}
        Arrays.fill(map,-1);
        var larger=n>m?target:source;
        int j=0;
        for(int i=0;i<Math.max(n,m);i+=3){
            var v=point(larger,i);
            if(sq(cross(sub(point(larger,i+1),v),sub(point(larger,i+2),v)))==0)continue;
            if(j>=Math.min(n,m))return null;
            for(int k=0;k<3;k++)map[(n>m?i:j)+k]=(n>m?j:i)+k;
            j+=3;
        }
        return j==Math.min(n,m)?map:null;
    }

    /** Inputs and output transforms are local, unscaled block coordinates. */
    public VisualAlignment.Frame frame(Surface source,Surface target){
        if(!valid(source) || !valid(target) || target.indices().length!=corners)return null;
        int[] map=source.indices().length==corners?identity:map(source,target);
        if(map==null)return null;
        int stable=0,near=0;
        for(var group:stationary)for(int i:group)if(map[i]>=0){
            stable++;
            int a=3*source.indices()[map[i]],b=3*target.indices()[i];
            double dx=source.xyz()[a]-target.xyz()[b],dy=source.xyz()[a+1]-target.xyz()[b+1],
                   dz=source.xyz()[a+2]-target.xyz()[b+2];
            if(dx*dx+dy*dy+dz*dz<=.25)near++;
        }
        if(stable<6 || near*2<stable)return null;
        int n=source.indices().length;
        byte[] slots=new byte[n];
        var transforms=new ArrayList<Transform>();
        transforms.add(null);
        int changed=0;
        for(var ids:moving){
            var x=new Vec[ids.length];
            var y=new Vec[ids.length];
            boolean incomplete=false;
            for(int j=0;j<ids.length;j++){
                if(map[ids[j]]<0){incomplete=true;break;}
                x[j]=point(source,map[ids[j]]);
                y[j]=point(target,ids[j]);
            }
            if(incomplete)continue;
            var fit=rotation(x,y);
            if(fit==null)continue;
            boolean flat=planar(x);
            Vec center=mean(x),goal=mean(y);
            Transform t=position(fit,center,goal);
            if(!flat){
                if(error(t,x,y)>MAX_RESIDUAL)continue;
                if(error(t,x,x)>MAX_SHIFT)t=clipped(fit,x,center,goal);
                if(t==null)continue;
                if(transforms.size()>MAX_TRANSFORMS)return null;
                for(int i:ids)slots[map[i]]=(byte)transforms.size();
                transforms.add(t);
            }else{
                // Flat cards change length in some chain solvers. Keep the
                // transported normal, adjusting only individual positions.
                int start=transforms.size();
                for(int j=0;j<ids.length;j++){
                    var d=sub(y[j],x[j]);
                    if(len(d)>MAX_SHIFT)d=mul(d,MAX_SHIFT/len(d));
                    var at=position(fit,x[j],add(x[j],d));
                    int id=start;
                    while(id<transforms.size() && !at.equals(transforms.get(id)))id++;
                    if(id>MAX_TRANSFORMS)return null;
                    if(id==transforms.size())transforms.add(at);
                    slots[map[ids[j]]]=(byte)id;
                }
            }
            changed+=ids.length;
        }
        if(changed==0 || changed>n/2)return null;
        return new VisualAlignment.Frame(slots,transforms.toArray(Transform[]::new));
    }

    private static Vec add(Vec a,Vec b){return new Vec(a.x()+b.x(),a.y()+b.y(),a.z()+b.z());}
    private static Vec sub(Vec a,Vec b){return new Vec(a.x()-b.x(),a.y()-b.y(),a.z()-b.z());}
    private static Vec mul(Vec a,double f){return new Vec(a.x()*f,a.y()*f,a.z()*f);}
    private static Vec cross(Vec a,Vec b){
        return new Vec(a.y()*b.z()-a.z()*b.y(),a.z()*b.x()-a.x()*b.z(),a.x()*b.y()-a.y()*b.x());
    }
    private static double dot(Vec a,Vec b){return a.x()*b.x()+a.y()*b.y()+a.z()*b.z();}
    private static double sq(Vec a){return dot(a,a);}
    private static double len(Vec a){return Math.sqrt(sq(a));}
    private static Vec unit(Vec a){return len(a)>1e-10?mul(a,1/len(a)):null;}
    private static Vec mean(Vec[] values){
        double x=0,y=0,z=0;
        for(Vec p:values){x+=p.x();y+=p.y();z+=p.z();}
        double f=1./values.length;
        return new Vec(x*f,y*f,z*f);
    }
    private static final Vec ZERO=new Vec(0,0,0);
    private static Transform basis(Vec a,Vec b){
        var x=unit(a);var z=unit(cross(a,b));
        return x==null || z==null?null:new Transform(x,cross(z,x),z,ZERO);
    }
    private static boolean planar(Vec[] points){
        Vec a=points[0],normal=unit(cross(sub(points[1],a),sub(points[2],a)));
        if(normal==null)return false;
        // Front and back of a thin card can be merged by quantization.
        for(Vec p:points)if(Math.abs(dot(normal,sub(p,a)))>1./4095)return false;
        return true;
    }
    private static Transform rotation(Vec[] x,Vec[] y){
        Vec a=mean(x),b=mean(y);
        int i=0,k=0;double radius=0,area=0;
        for(int j=0;j<x.length;j++){
            double dx=x[j].x()-a.x(),dy=x[j].y()-a.y(),dz=x[j].z()-a.z();
            double q=dx*dx+dy*dy+dz*dz;
            if(q>radius){i=j;radius=q;}
        }
        var arm=sub(x[i],a);
        for(int j=0;j<x.length;j++){
            double dx=x[j].x()-a.x(),dy=x[j].y()-a.y(),dz=x[j].z()-a.z();
            double u=dy*arm.z()-dz*arm.y(),v=dz*arm.x()-dx*arm.z(),w=dx*arm.y()-dy*arm.x();
            double q=u*u+v*v+w*w;
            if(q>area){k=j;area=q;}
        }
        if(radius<1e-10 || area<1e-10*radius)return null;
        var A=basis(arm,sub(x[k],a));
        var B=basis(sub(y[i],b),sub(y[k],b));
        if(A==null || B==null)return null;
        return new Transform(B.normal(new Vec(A.x().x(),A.y().x(),A.z().x())),
                B.normal(new Vec(A.x().y(),A.y().y(),A.z().y())),
                B.normal(new Vec(A.x().z(),A.y().z(),A.z().z())),ZERO);
    }
    private static double angle(Transform r){
        return Math.acos(Math.clamp((r.x().x()+r.y().y()+r.z().z()-1)/2,-1,1));
    }
    private static Vec axis(Transform r){
        return unit(new Vec(r.y().z()-r.z().y(),r.z().x()-r.x().z(),r.x().y()-r.y().x()));
    }
    private static Transform position(Transform r,Vec src,Vec dst){
        return new Transform(r.x(),r.y(),r.z(),sub(dst,r.normal(src)));
    }
    private static double error(Transform r,Vec[] x,Vec[] y){
        double worst=0;
        for(int i=0;i<x.length;i++){
            double a=x[i].x(),b=x[i].y(),c=x[i].z();
            double dx=(r.x().x()*a+r.y().x()*b+r.z().x()*c)+r.offset().x()-y[i].x();
            double dy=(r.x().y()*a+r.y().y()*b+r.z().y()*c)+r.offset().y()-y[i].y();
            double dz=(r.x().z()*a+r.y().z()*b+r.z().z()*c)+r.offset().z()-y[i].z();
            worst=Math.max(worst,dx*dx+dy*dy+dz*dz);
        }
        return Math.sqrt(worst);
    }
    private static Vec rotate(Vec p,Vec axis,double c,double s){
        return add(add(mul(p,c),mul(cross(axis,p),s)),mul(axis,dot(axis,p)*(1-c)));
    }
    private static Transform clipped(Transform r,Vec[] x,Vec src,Vec dst){
        Vec axis=axis(r);
        if(axis==null)return null;
        double theta=angle(r),lo=0,hi=1;
        Transform best=null;
        for(int i=0;i<10;i++){
            double t=(lo+hi)/2,c=Math.cos(theta*t),s=Math.sin(theta*t);
            var partial=new Transform(rotate(new Vec(1,0,0),axis,c,s),
                    rotate(new Vec(0,1,0),axis,c,s),rotate(new Vec(0,0,1),axis,c,s),ZERO);
            var candidate=position(partial,src,add(src,mul(sub(dst,src),t)));
            if(error(candidate,x,x)>MAX_SHIFT)hi=t;
            else{lo=t;best=candidate;}
        }
        return best;
    }
}
