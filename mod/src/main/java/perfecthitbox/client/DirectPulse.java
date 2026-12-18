package perfecthitbox.client;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import net.minecraft.client.model.geom.ModelPart;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import perfecthitbox.Surface;
import perfecthitbox.VisualAlignment;
import perfecthitbox.VisualPulse;
import perfecthitbox.client.mixin.PartAccess;
import perfecthitbox.client.mixin.NormalAccess;

/** Replay only previously validated rigid translations for the same target.
 * The first actual cube gives us the parent matrix. Its moving children must
 * each have one static cube, invariant axes, and no descendants. */
final class DirectPulse {
    // At |camera| <=128 and |part| <=132 world positions are below 260.
    // Includes rounding of both the measured and subsequent float poses.
    private static final double MARGIN=.00022;
    private static final int MAX_NODES=64;
    private static final class Node {
        final ModelPart part;
        final ModelPart[] children;
        final ModelPart.Cube[] cubes;
        final java.util.List<ModelPart.Cube> fixedCubes;
        final java.util.Map<String,ModelPart> fixedChildren;
        Node(ModelPart part){
            this.part=part;
            var a=(PartAccess)(Object)part;
            var c=a.perfecthitbox$cubes();
            var kids=a.perfecthitbox$children();
            cubes=c.toArray(ModelPart.Cube[]::new);
            children=kids.values().toArray(ModelPart[]::new);
            // copyOf's result cannot reflect later mutations of its input.
            // Reuse by identity only when the input itself is that result.
            fixedCubes=c instanceof com.google.common.collect.ImmutableList<?> ||
                    java.util.List.copyOf(c)==c?c:null;
            fixedChildren=kids instanceof com.google.common.collect.ImmutableMap<?,?> ||
                    java.util.Map.copyOf(kids)==kids?kids:null;
        }
        boolean stable(){
            var p=part;
            if(!p.visible || p.skipDraw || p.xScale!=1 || p.yScale!=1 || p.zScale!=1 ||
                !(p.x*p.x+p.y*p.y+p.z*p.z<=1024) ||
                !(Math.abs(p.xRot)+Math.abs(p.yRot)+Math.abs(p.zRot)<=64))return false;
            var a=(PartAccess)(Object)p;
            var c=a.perfecthitbox$cubes();
            var kids=a.perfecthitbox$children();
            if(c!=fixedCubes){
                if(c.size()!=cubes.length)return false;
                for(int i=0;i<cubes.length;i++)if(c.get(i)!=cubes[i])return false;
            }
            if(kids==fixedChildren)return true;
            if(kids.size()!=children.length)return false;
            if(children.length==0)return true;
            int j=0;
            for(var child:kids.values())if(children[j++]!=child)return false;
            return j==children.length;
        }
    }

    private static final class Leaf {
        final ModelPart part;
        final float rx,ry,rz;
        double x,y,z;
        final int first;
        final double[] shape;
        final Quaternionf rotation;
        final Matrix4f relative=new Matrix4f();
        final double[] offsets;
        float tx,ty,tz;
        Leaf(ModelPart part,int first,double[] shape){
            this.part=part;
            rx=part.xRot;ry=part.yRot;rz=part.zRot;
            this.first=first;
            this.shape=shape;
            rotation=new Quaternionf().rotationZYX(rz,ry,rx);
            offsets=new double[3*shape.length/2];
        }
        void orient(Matrix4f anchor,Vector3f point,double c,double s){
            relative.set(anchor).rotate(rotation);
            for(int i=0,r=0;i<shape.length;i+=12){
                for(int k=0;k<6;k++){
                    int j=i+switch(k){case 0,3->0;case 1->3;case 2,4->6;default->9;};
                    relative.transformDirection((float)shape[j],(float)shape[j+1],(float)shape[j+2],point);
                    offsets[r++]=c*point.x+s*point.z;
                    offsets[r++]=point.y;
                    offsets[r++]=c*point.z-s*point.x;
                }
            }
        }
        boolean refresh(Surface target,double tol,double c,double s){
            var xyz=target.xyz();var indices=target.indices();
            int n=offsets.length/3;
            double dx=0,dy=0,dz=0;
            for(int i=0,j=0;i<n;i++,j+=3){
                int r=indices[first+i]*3;
                dx+=xyz[r]-offsets[j];dy+=xyz[r+1]-offsets[j+1];dz+=xyz[r+2]-offsets[j+2];
            }
            dx/=n;dy/=n;dz/=n;
            for(int i=0,j=0;i<n;i++,j+=3){
                int r=indices[first+i]*3;
                if(Math.abs(xyz[r]-offsets[j]-dx)>tol || Math.abs(xyz[r+1]-offsets[j+1]-dy)>tol ||
                        Math.abs(xyz[r+2]-offsets[j+2]-dz)>tol)return false;
            }
            x=c*dx-s*dz;y=dy;z=s*dx+c*dz;
            return true;
        }
    }

    private final Node[] nodes=new Node[MAX_NODES];
    private final ModelPart.Cube[] ordered;
    private final Node[] owners;
    private final ModelPart[] candidates;
    private final Leaf[] leaves,byCube;
    private final Matrix4f anchor;
    private final Matrix4f probe=new Matrix4f();
    private boolean exactLayout=true,unchanged;
    private double cos,sin,dx,dy,dz;
    private Surface reference;
    private final VisualPulse.Bounds bounds;
    private double yaw=Double.NaN;
    private final double max,spread,sum;
    private int nodeCount,index,moving;
    private ModelPart parent;
    private final Vector3f point=new Vector3f();

    private DirectPulse(int count,Matrix4f m,VisualPulse.Bounds b){
        anchor=new Matrix4f(m);
        ordered=new ModelPart.Cube[count];
        owners=new Node[count];
        candidates=new ModelPart[count];
        leaves=new Leaf[b.parts()];
        byCube=new Leaf[count];
        bounds=b;
        max=b.limit()-MARGIN;
        spread=5*b.tolerance()-2*MARGIN;
        sum=(3*b.tolerance()-MARGIN)*b.parts();
    }

    static DirectPulse learn(ModelPart root,ArrayList<AlignedCubes.Entry> entries,int count,
        VisualAlignment.Frame frame,VisualPulse.Bounds b){
        if(count==0 || count>128)return null;
        var anchor=entries.get(0).pose.pose();
        var plan=new DirectPulse(count,anchor,b);
        var seen=new IdentityHashMap<Object,Boolean>();
        if(!plan.collect(root,null,seen,0) || plan.index!=count)return null;
        seen.clear();
        for(int i=0,k=0;i<count;i++){
            var e=entries.get(i);
            if(e.cube!=plan.ordered[i])return null;
            var shape=e.shape.vertices();
            for(int j=0;j<shape.length;j+=3)
                if(!(shape[j]*shape[j]+shape[j+1]*shape[j+1]+shape[j+2]*shape[j+2]<=16))return null;
            var t=frame.transform(k);
            int end=k+shape.length/2;
            if(t!=null){
                if(seen.put(t,true)!=null || !e.translate || plan.candidates[i]==null)return null;
                var p=plan.candidates[i];
                var expected=new Matrix4f(anchor).translate(p.x/16,p.y/16,p.z/16);
                if(p.xRot!=0 || p.yRot!=0 || p.zRot!=0)
                    expected.rotate(new Quaternionf().rotationZYX(p.zRot,p.yRot,p.xRot));
                var m=e.pose.pose();
                if(!expected.equals(m,1e-6f))return null;
                if(!expected.equals(m) || p.getClass()!=ModelPart.class)plan.exactLayout=false;
                for(int j=k;j<end;j++)if(frame.transform(j)!=t)return null;
                plan.byCube[i]=plan.leaves[plan.moving++]=new Leaf(p,k,shape);
            }else plan.byCube[i]=null;
            k=end;
        }
        return plan.moving==plan.leaves.length?plan:null;
    }

    private boolean collect(ModelPart part,ModelPart owner,IdentityHashMap<Object,Boolean> seen,int depth){
        if(depth>8 || nodeCount==MAX_NODES || seen.put(part,true)!=null)return false;
        var n=nodes[nodeCount++]=new Node(part);
        if(!n.stable())return false;
        // The entire tree descends from the part whose matrix we sample.
        // With at most eight unit-scale translations of <=2 blocks, a
        // 4-block cube radius and a parent norm <=5, every position stays
        // within 32+5*(4+8*2)=132 blocks of the entity's origin.
        if(index==0 && n.cubes.length==0 && n.children.length!=1)return false;
        for(var cube:n.cubes){
            if(index>=ordered.length || seen.put(cube,true)!=null)return false;
            if(index==0)parent=part;
            if(parent==owner && n.cubes.length==1 && n.children.length==0)
                candidates[index]=part;
            owners[index]=n;
            ordered[index++]=cube;
        }
        for(var child:n.children)if(!collect(child,part,seen,depth+1))return false;
        return true;
    }

    private static boolean near(float x,float y,float z){
        return Math.abs(x)<=128 && Math.abs(y)<=128 && Math.abs(z)<=128;
    }

    boolean ready(ModelPart root,ModelPart part,PoseStack.Pose pose,Surface target,double yaw,float ox,float oy,float oz){
        var m=pose.pose();
        if(target==null || root!=nodes[0].part || part!=parent ||
            !near(ox,oy,oz) || !(Math.abs(m.m30()-ox)+Math.abs(m.m31()-oy)+Math.abs(m.m32()-oz)<=32) ||
            !m.isAffine())return false;
        for(int i=0;i<nodeCount;i++)if(!nodes[i].stable())return false;
        boolean changed=this.yaw!=yaw || m.m00()!=anchor.m00() || m.m01()!=anchor.m01() || m.m02()!=anchor.m02() ||
            m.m10()!=anchor.m10() || m.m11()!=anchor.m11() || m.m12()!=anchor.m12() ||
            m.m20()!=anchor.m20() || m.m21()!=anchor.m21() || m.m22()!=anchor.m22();
        if(changed || target!=reference){
            refreshes++;
            if(changed)basisChanges++;
            if(!refresh(m,target,yaw,changed)){refreshRejects++;return false;}
        }
        double sx=0,sy=0,sz=0,scale=-1;
        for(var leaf:leaves){
            var p=leaf.part;
            if(leaf.rx!=p.xRot || leaf.ry!=p.yRot || leaf.rz!=p.zRot)return false;
            m.transformPosition(p.x/16,p.y/16,p.z/16,point);
            double x=ox+leaf.x,y=oy+leaf.y,z=oz+leaf.z;
            leaf.tx=(float)x;leaf.ty=(float)y;leaf.tz=(float)z;
            x-=point.x;y-=point.y;z-=point.z;
            double length=Math.sqrt(x*x+y*y+z*z);
            if(scale<0)scale=length;
            if(length>max || Math.abs(length-scale)>spread){
                motionRejects++;
                return reject(leaf,pose,ox,oy,oz);
            }
            sx+=x;sy+=y;sz+=z;
        }
        if(!(sx*sx+sy*sy+sz*sz<=sum*sum)){
            motionRejects++;
            return reject(null,pose,ox,oy,oz);
        }
        return start(pose,false);
    }

    private boolean start(PoseStack.Pose pose,boolean original){
        index=0;
        unchanged=original;
        parentPose=pose;
        eligibleLeaves+=leaves.length;
        return true;
    }

    static long pairRejects,sumRejects,uncertain;
    boolean unchanged(){return unchanged;}

    // The tight preflight margins are insufficient to reject a frame. Check
    // the actual rounded positions just as AlignedCubes.prepare would. Each
    // enrolled component covers exactly one distinct, contiguous cube (learn
    // checked transform identity at every corner). The component roots are
    // therefore in cube order and the triangle corners are in ascending order.
    private boolean reject(Leaf failed,PoseStack.Pose pose,float ox,float oy,float oz){
        if(!exactLayout)return false;
        var m=pose.pose();
        if(failed!=null){
            double length=measure(failed,m,ox,oy,oz);
            if(length>bounds.limit() || failed!=leaves[0] &&
                    Math.abs(length-measure(leaves[0],m,ox,oy,oz))>bounds.tolerance()*5){
                pairRejects++;
                return start(pose,true);
            }
        }else{
            double x=0,y=0,z=0;
            for(var leaf:leaves){
                if(!Double.isFinite(measure(leaf,m,ox,oy,oz)))return false;
                x+=dx;y+=dy;z+=dz;
            }
            if(Math.sqrt(x*x+y*y+z*z)>bounds.tolerance()*leaves.length*3){
                sumRejects++;
                return start(pose,true);
            }
        }
        // A close call may still be a valid pulse. Keep full validation.
        uncertain++;
        return false;
    }

    private double measure(Leaf leaf,Matrix4f m,float ox,float oy,float oz){
        var part=leaf.part;
        if(part.xRot!=leaf.rx || part.yRot!=leaf.ry || part.zRot!=leaf.rz)return Double.NaN;
        probe.set(m).translate(part.x/16,part.y/16,part.z/16);
        if(leaf.rx!=0 || leaf.ry!=0 || leaf.rz!=0)probe.rotate(leaf.rotation);
        var target=reference.xyz();
        var ids=reference.indices();
        var shape=leaf.shape;
        double x=0,y=0,z=0;
        int corner=leaf.first;
        for(int p=0;p<shape.length;p+=12)for(int k=0;k<6;k++){
            int j=p+switch(k){case 0,3->0;case 1->3;case 2,4->6;default->9;};
            probe.transformPosition((float)shape[j],(float)shape[j+1],(float)shape[j+2],point);
            double rx=(double)point.x-ox,rz=(double)point.z-oz;
            int r=ids[corner++]*3;
            x+=target[r]-(cos*rx+sin*rz);
            y+=target[r+1]-((double)point.y-oy);
            z+=target[r+2]-(cos*rz-sin*rx);
        }
        int count=corner-leaf.first;
        dx=x/count;dy=y/count;dz=z/count;
        return Math.sqrt(dx*dx+dy*dy+dz*dz);
    }

    static long reusedLeaves,eligibleLeaves;
    static long reusedPushes,refreshes,basisChanges,refreshRejects,motionRejects;
    private PoseStack.Pose parentPose,entry;
    private StackAccess loan;
    private int parentDepth;

    // Restrict pooling to direct, single-cube leaves of the exact vanilla
    // hierarchy. Keep a distinct compile scratch pose, leave the original
    // parent unchanged, and let vanilla pop the copied entry as usual.
    boolean pushed(ModelPart part,PoseStack stack){
        if(index>=byCube.length || stack.getClass()!=PoseStack.class)return false;
        var leaf=byCube[index];
        if(leaf==null || leaf.part!=part || part.getClass()!=ModelPart.class || !part.visible || part.skipDraw)return false;
        // Check the stack implementation and acquire the entry once per
        // body. The push hook still validates the live parent and normals
        // on every copy and uses vanilla allocation on a trust change.
        if(loan==null){
            if(!((Object)stack instanceof StackAccess access))return false;
            int depth=access.perfecthitbox$depth(parentPose);
            if(depth<1)return false;
            loan=access;
            parentDepth=depth;
            if(entry==null || ((NormalAccess)(Object)entry).perfecthitbox$trusted()!=
                    ((NormalAccess)(Object)parentPose).perfecthitbox$trusted())entry=parentPose.copy();
        }else if(loan!=(Object)stack || parentDepth!=loan.perfecthitbox$depth(parentPose))return false;
        if(loan.perfecthitbox$push(parentPose,entry))reusedPushes++;
        return true;
    }

    void release(){
        // A renderer that unwound abnormally may still own the copied pose.
        // Retire that entry and never retain the actual stack or its parent.
        if(loan!=null && entry!=null && loan.perfecthitbox$contains(entry))entry=null;
        loan=null;
        parentPose=null;
    }
    // Same calls, order and live parent pose as ModelPart.translateAndRotate.
    // Reuse only the local unit-scale rotation measured during enrollment.
    boolean placed(ModelPart part,PoseStack stack){
        if(index>=byCube.length)return false;
        var leaf=byCube[index];
        if(leaf==null || leaf.part!=part || part.getClass()!=ModelPart.class || !part.visible || part.skipDraw ||
            part.xScale!=1 || part.yScale!=1 || part.zScale!=1 ||
            leaf.rx!=part.xRot || leaf.ry!=part.yRot || leaf.rz!=part.zRot)return false;
        stack.translate(part.x/16,part.y/16,part.z/16);
        if(leaf.rx!=0 || leaf.ry!=0 || leaf.rz!=0)stack.mulPose(leaf.rotation);
        reusedLeaves++;
        return true;
    }

    private boolean refresh(Matrix4f m,Surface target,double yaw,boolean changed){
        reference=null;
        if(!bounds.accepts(target))return false;
        double a=Math.toRadians(yaw),c=Math.cos(a),s=Math.sin(a);
        if(changed){
            float norm=m.m00()*m.m00()+m.m01()*m.m01()+m.m02()*m.m02()
                +m.m10()*m.m10()+m.m11()*m.m11()+m.m12()*m.m12()
                +m.m20()*m.m20()+m.m21()*m.m21()+m.m22()*m.m22();
            if(!(norm<=25))return false;
            this.yaw=Double.NaN;
            for(var leaf:leaves)leaf.orient(m,point,c,s);
            anchor.set(m);
            this.yaw=yaw;
        }
        double tol=bounds.tolerance()-MARGIN;
        for(var leaf:leaves)if(!leaf.refresh(target,tol,c,s))return false;
        cos=c;sin=s;
        reference=target;
        return true;
    }

    private PoseStack.Pose scratch;
    boolean complete(){return index==ordered.length;}
    PoseStack.Pose part(ModelPart part,PoseStack.Pose pose){
        if(part.isEmpty())return pose;
        if(index>=ordered.length || owners[index].part!=part){
            index=ordered.length+1;
            return pose;
        }
        var leaf=byCube[index];
        index+=owners[index].cubes.length;
        if(leaf==null || unchanged)return pose;
        // The private copy lives only for one leaf compile. No shared model,
        // stack or original buffer is modified, even if a renderer throws.
        if(scratch==null || ((NormalAccess)(Object)scratch).perfecthitbox$trusted()!=
                ((NormalAccess)(Object)pose).perfecthitbox$trusted())scratch=pose.copy();
        else{
            scratch.pose().set(pose.pose());
            scratch.normal().set(pose.normal());
        }
        scratch.pose().setTranslation(leaf.tx,leaf.ty,leaf.tz);
        return scratch;
    }
}
