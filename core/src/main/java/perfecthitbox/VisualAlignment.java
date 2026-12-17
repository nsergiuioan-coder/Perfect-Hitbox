package perfecthitbox;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * One-time registration of rigid, independently posed parts. Inputs use the
 * same model origin and axes in physical blocks, with corresponding triangle
 * corners. Calibration never retains caller-owned arrays. No state is written
 * to the actor, its renderer, or the authoritative profile.
 *
 * A correction C measured at spawn follows its body B as B C B^-1. This
 * carries the initial offset into the current frame without resetting later
 * animation to the pose at spawn. Missing or ambiguous data disables alignment.
 */
public final class VisualAlignment {
    private static final int MAX_PARTS=16, MAX_CORNERS=3*PoseProfile.MAX_FACES;
    private static final double MAX_COORD=256, MAX_TRAVEL=2;
    private final byte[] slots;
    private final Part anchor;
    private final List<Part> moving;
    private final double tolerance,limit;

    private VisualAlignment(byte[] slots,Part anchor,List<Part> moving,double tolerance,double limit){
        this.slots=slots;
        this.anchor=anchor;
        this.moving=List.copyOf(moving);
        this.tolerance=tolerance;
        this.limit=limit;
    }

    /** Rotation columns form a right-handed orthonormal basis. */
    public record Transform(Vec x,Vec y,Vec z,Vec offset) {
        public Vec normal(Vec n){
            return new Vec(x.x()*n.x()+y.x()*n.y()+z.x()*n.z(),
                           x.y()*n.x()+y.y()*n.y()+z.y()*n.z(),
                           x.z()*n.x()+y.z()*n.y()+z.z()*n.z());
        }
        public Vec point(Vec p){return add(normal(p),offset);}
        private Transform compose(Transform t){
            return new Transform(normal(t.x),normal(t.y),normal(t.z),point(t.offset));
        }
        private Transform inverse(){
            return new Transform(new Vec(x.x(),y.x(),z.x()),new Vec(x.y(),y.y(),z.y()),
                new Vec(x.z(),y.z(),z.z()),new Vec(-dot(x,offset),-dot(y,offset),-dot(z,offset)));
        }
    }

    public static final class Frame {
        private final byte[] slots;
        private final Transform[] transforms;
        Frame(byte[] slots,Transform[] transforms){
            this.slots=slots;
            this.transforms=transforms;
        }
        /** Address by position within Surface.indices, not by vertex ID.
         * Null is identity for unmodified parts. */
        public Transform transform(int corner){
            return corner<0 || corner>=slots.length?null:transforms[slots[corner]];
        }
        /** Restore the original renderer slots after registration on noncollapsed
         * triangles. Collapsed triangles keep their original coordinates. */
        public Frame expand(int[] compact){
            byte[] full=new byte[compact.length];
            int next=0;
            for(int i=0;i<full.length;i++){
                if(compact[i]==-1)continue;
                if(compact[i]!=next || next>=slots.length)return null;
                full[i]=slots[next++];
            }
            return next==slots.length?new Frame(full,transforms):null;
        }
        /** Apply to the same pose used for frame(). Preserve source buffers. */
        public Surface apply(Surface current){
            if(!valid(current) || current.indices().length!=slots.length)return current;
            int[] ids=current.indices();
            var out=current.xyz().clone();
            for(int i=0;i<ids.length;i++){
                var t=transform(i);
                if(t==null)continue;
                Vec v=t.point(at(current,i));
                int p=ids[i]*3;
                out[p]=v.x();out[p+1]=v.y();out[p+2]=v.z();
            }
            return new Surface(out,ids.clone());
        }
    }

    public static VisualAlignment create(Surface source,Surface reference){
        return create(source,reference,null);
    }

    /** When supplied, repeat is an independent instance at the same pose.
     * Only parts also observed to vary between instances may be corrected. */
    public static VisualAlignment create(Surface source,Surface reference,Surface repeat){
        return create(source,reference,repeat,null,false);
    }

    static VisualAlignment masked(Surface source,Surface reference,java.util.BitSet unstable,boolean fixed){
        return create(source,reference,null,unstable,fixed);
    }

    private static VisualAlignment create(Surface source,Surface reference,Surface repeat,java.util.BitSet unstable,boolean fixed){
        if(!valid(source) || !valid(reference))return null;
        int n=source.indices().length;
        if(reference.indices().length!=n || repeat!=null &&
                (!valid(repeat) || repeat.indices().length!=n))return null;
        double radius=0;
        for(int i=0;i<n;i++)radius=Math.max(radius,length(at(source,i)));
        // Allow sub-pixel differences from profile compression. Never accept
        // a whole-model offset, scaling, reflection or unbounded displacement.
        double tolerance=Math.clamp(radius*.003,.001,.012);
        double limit=Math.min(MAX_TRAVEL,radius);
        byte[] slots=new byte[n];
        List<Part> moving=new ArrayList<>();
        Part anchor=null;
        // A static pose may contain a tessellated appendage larger than
        // half the vertex count. Restrict its travel more tightly instead.
        int maxMoving=fixed?n*3/5:n/2;
        if(fixed)limit=Math.min(limit,radius*.5);
        int changed=0,stable=0;
        for(int[] group:components(source)){
            double delta=displacement(source,reference,group);
            if(delta>limit)return null;
            boolean variable=false;
            if(unstable!=null)for(int index:group)if(unstable.get(index)){variable=true;break;}
            boolean uncertain=repeat!=null && displacement(source,repeat,group)>tolerance;
            if(delta<=tolerance){
                if(uncertain || variable)continue;
                stable+=group.length;
                if(anchor==null || group.length>anchor.group.length){
                    Part candidate=Part.capture(source,group,tolerance);
                    if(candidate!=null)anchor=candidate;
                }
                continue;
            }
            if(repeat!=null && !uncertain || unstable!=null && !variable)continue;
            changed+=group.length;
            if(changed>maxMoving || moving.size()>=MAX_PARTS)return null;
            Part part=Part.capture(source,group,tolerance);
            if(part==null)return null;
            // Interpolating two different angular samples can introduce
            // modest shear in the reference. Fit a rigid map only, allowing
            // up to a quarter of a model pixel at calibration. Current draws
            // still have to match the original part dimensions tightly.
            Transform correction=part.fit(reference,Math.max(tolerance,1./64));
            if(correction==null || uncertain && part.fit(repeat,tolerance)==null)return null;
            moving.add(new Part(group,part.initial,part.basis,part.first,part.second,correction));
            for(int corner:group)slots[corner]=(byte)moving.size();
        }
        if(anchor==null || moving.isEmpty() || stable<n-maxMoving)return null;
        return new VisualAlignment(slots,anchor,moving,tolerance,limit);
    }

    /** Geometry required during frame(), after enrollment is complete. */
    public boolean[] requiredCorners(){
        var required=new boolean[slots.length];
        for(int p:anchor.group)required[p]=true;
        for(int i=0;i<slots.length;i++)if(slots[i]!=0)required[i]=true;
        return required;
    }

    /** Null means use the original pose for both targeting and rendering. */
    public Frame frame(Surface current){
        if(!valid(current) || current.indices().length!=slots.length)return null;
        Transform body=anchor.fit(current,tolerance);
        if(body==null)return null;
        Transform inverse=body.inverse();
        var transforms=new Transform[moving.size()+1];
        for(int i=0;i<moving.size();i++){
            Part part=moving.get(i);
            if(part.fit(current,tolerance)==null)return null;
            Transform t=body.compose(part.correction).compose(inverse);
            for(int j:part.group){
                Vec v=at(current,j);
                if(length(sub(t.point(v),v))>limit)return null;
            }
            transforms[i+1]=t;
        }
        return new Frame(slots,transforms);
    }

    // Choose two well-separated directions from the component centroid once.
    // Reconstruct a right-handed frame from the same correspondences on each
    // draw, then require every corner to agree with the resulting rigid map.
    private record Part(int[] group,Vec[] initial,Transform basis,int first,int second,Transform correction){
        static Part capture(Surface mesh,int[] group,double tolerance){
            Vec center=center(mesh,group);
            Vec[] points=new Vec[group.length];
            int a=0,b=0;
            double far=0,area=0;
            for(int i=0;i<group.length;i++){
                points[i]=at(mesh,group[i]);
                double d=length(sub(points[i],center));
                if(d>far){far=d;a=i;}
            }
            Vec x=sub(points[a],center);
            for(int i=0;i<group.length;i++){
                double d=length(cross(x,sub(points[i],center)));
                if(d>area){area=d;b=i;}
            }
            if(far<=tolerance || area<=far*tolerance)return null;
            Transform base=basis(center,points[a],points[b]);
            return base==null?null:new Part(group,points,base,a,b,null);
        }
        Transform fit(Surface mesh,double tolerance){
            Transform next=basis(center(mesh,group),at(mesh,group[first]),at(mesh,group[second]));
            if(next==null)return null;
            Transform result=next.compose(basis.inverse());
            for(int i=0;i<group.length;i++)
                if(length(sub(result.point(initial[i]),at(mesh,group[i])))>tolerance)return null;
            return result;
        }
        private static Vec center(Surface mesh,int[] group){
            double x=0,y=0,z=0;
            for(int i:group){
                Vec p=at(mesh,i);
                x+=p.x();y+=p.y();z+=p.z();
            }
            return new Vec(x/group.length,y/group.length,z/group.length);
        }
        private static Transform basis(Vec origin,Vec a,Vec b){
            Vec x=unit(sub(a,origin));
            if(x==null)return null;
            Vec z=unit(cross(x,sub(b,origin)));
            return z==null?null:new Transform(x,cross(z,x),z,origin);
        }
    }

    // Connectivity uses rendered positions, because quad faces can duplicate
    // each corner with a different normal or UV. Never split a shared vertex.
    static List<int[]> components(Surface mesh){
        int n=mesh.faceCount();
        int[] parent=new int[n];
        var seen=new HashMap<Vec,Integer>();
        for(int i=0;i<n;i++){
            parent[i]=i;
            for(int j=0;j<3;j++){
                Vec p=at(mesh,3*i+j);
                Vec key=new Vec(p.x()+0.,p.y()+0.,p.z()+0.);
                Integer other=seen.putIfAbsent(key,i);
                if(other!=null)parent[root(parent,i)]=root(parent,other);
            }
        }
        int[] counts=new int[n];
        for(int i=0;i<n;i++)counts[root(parent,i)]+=3;
        var groups=new ArrayList<int[]>();
        int[][] parts=new int[n][];
        for(int i=0;i<n;i++)if(counts[i]>0)groups.add(parts[i]=new int[counts[i]]);
        for(int i=3*n-1;i>=0;i--){
            int p=root(parent,i/3);
            parts[p][--counts[p]]=i;
        }
        return groups;
    }
    private static int root(int[] parent,int i){
        while(parent[i]!=i){parent[i]=parent[parent[i]];i=parent[i];}
        return i;
    }
    private static double displacement(Surface a,Surface b,int[] group){
        double max=0;
        for(int i:group)max=Math.max(max,length(sub(at(a,i),at(b,i))));
        return max;
    }
    static boolean valid(Surface mesh){
        if(mesh==null || mesh.xyz()==null || mesh.indices()==null)return false;
        int n=mesh.indices().length,k=mesh.xyz().length;
        if(n<6 || n>MAX_CORNERS || n%3!=0 || k==0 || k>3*MAX_CORNERS || k%3!=0)return false;
        for(int id:mesh.indices())if(id<0 || id>=k/3)return false;
        for(double v:mesh.xyz())if(!(Math.abs(v)<=MAX_COORD))return false;
        return true;
    }
    private static Vec at(Surface mesh,int corner){
        int i=3*mesh.indices()[corner];
        return new Vec(mesh.xyz()[i],mesh.xyz()[i+1],mesh.xyz()[i+2]);
    }
    private static Vec add(Vec a,Vec b){return new Vec(a.x()+b.x(),a.y()+b.y(),a.z()+b.z());}
    private static Vec sub(Vec a,Vec b){return new Vec(a.x()-b.x(),a.y()-b.y(),a.z()-b.z());}
    private static double dot(Vec a,Vec b){return a.x()*b.x()+a.y()*b.y()+a.z()*b.z();}
    private static Vec cross(Vec a,Vec b){
        return new Vec(a.y()*b.z()-a.z()*b.y(),a.z()*b.x()-a.x()*b.z(),a.x()*b.y()-a.y()*b.x());
    }
    private static double length(Vec a){return Math.sqrt(dot(a,a));}
    private static Vec unit(Vec a){
        double d=length(a);
        return d>1e-10?new Vec(a.x()/d,a.y()/d,a.z()/d):null;
    }
}
