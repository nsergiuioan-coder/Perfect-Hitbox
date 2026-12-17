package perfecthitbox.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import net.minecraft.client.model.geom.ModelPart;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import perfecthitbox.PoseProfile;
import perfecthitbox.Surface;
import perfecthitbox.VisualAlignment;

/** For baked vanilla-format cubes, defer compile rather than copying all
 * attributes twice. The original renderer still emits every face exactly once. */
final class AlignedCubes {
    static final class Entry {
        Preload.Shape shape;
        ModelPart.Cube cube;
        PoseStack.Pose pose,corrected;
        int light,overlay,color;
        boolean required;
        boolean translate;
        float tx,ty,tz;
    }
    private final ArrayList<Entry> entries=new ArrayList<>();
    private boolean busy,scanned,focused,mismatch;
    private int count,vertices,expected;
    private Surface surface;
    private DirectPulse pulse;
    private boolean attempted;
    // Render-thread diagnostics. A hit requires the entire ordered body.
    static long directAttempts,directHits,directMismatches;
    ModelPart root;
    boolean fast;

    boolean direct(VisualSession session,ModelPart part,PoseStack.Pose pose,double yaw,float partial,float ox,float oy,float oz){
        if(pulse==null)return false;
        directAttempts++;
        try {
            return pose.normal().isFinite() && pulse.ready(root,part,pose,session.quickTarget(yaw,partial),yaw,ox,oy,oz);
        } catch(RuntimeException | LinkageError incompatible){return false;}
    }

    PoseStack.Pose part(ModelPart part,PoseStack.Pose pose){return pulse.part(part,pose);}
    boolean placed(ModelPart part,PoseStack parent){return pulse.placed(part,parent);}
    boolean pushed(ModelPart part,PoseStack stack){return pulse.pushed(part,stack);}

    boolean begin(){
        if(busy)return false;
        busy=true;
        mismatch=false;
        count=vertices=0;
        return true;
    }

    boolean add(ModelPart.Cube cube,Preload.Shape shape,PoseStack.Pose pose,int light,int overlay,int color){
        if(cube.getClass()!=ModelPart.Cube.class)return false;
        int n=shape.vertices().length/3;
        if(n==0 || n%4!=0 || n>2*PoseProfile.MAX_FACES-vertices || !pose.pose().isAffine() ||
                !pose.pose().isFinite() || !pose.normal().isFinite())return false;
        if(entries.size()==count)entries.add(new Entry());
        var e=entries.get(count++);
        if(!scanned)e.shape=shape;
        else if(e.shape!=shape)mismatch=true;
        e.cube=cube;
        e.pose=pose.copy();
        e.translate=false;
        e.light=light;e.overlay=overlay;e.color=color;
        vertices+=n;
        return true;
    }

    void finish(VertexConsumer sink,VisualSession session,float ox,float oy,float oz,double yaw,float partial){
        boolean use=false;
        try{
            if(fast){
                pulse.release();
                if(pulse.complete() && session!=null)directHits++;
                else {
                    // A renderer altered a previously static hierarchy. Never
                    // reuse its preflight assumptions on subsequent draws.
                    directMismatches++;
                    pulse=null;
                }
                return;
            }
            if(session!=null && count!=0 && !mismatch)try{
                use=prepare(session,ox,oy,oz,yaw,partial);
            }catch(RuntimeException | LinkageError incompatible){/* Use the untouched poses. */}
            for(int i=0;i<count;i++){
                var e=entries.get(i);
                if(use && e.translate)e.pose.pose().setTranslation(e.tx,e.ty,e.tz);
                e.cube.compile(use && e.corrected!=null?e.corrected:e.pose,sink,e.light,e.overlay,e.color);
            }
        }finally{clearBatch();}
    }

    void abort(){
        try{
            if(fast)pulse.release();
        }finally{clearBatch();}
    }

    private void clearBatch(){
        for(int i=0;i<count;i++){
            var e=entries.get(i);
            e.pose=e.corrected=null;
            e.cube=null;
            if(!scanned)e.shape=null;
        }
        busy=false;
        fast=false;
        root=null;
    }

    private boolean prepare(VisualSession session,float ox,float oy,float oz,double yaw,float partial){
        if(!scanned){
            expected=count;
            var ids=new int[vertices/4*6];
            for(int j=0,q=0;j<vertices;j+=4,q+=6){
                ids[q]=ids[q+3]=j;
                ids[q+1]=j+1;
                ids[q+2]=ids[q+4]=j+2;
                ids[q+5]=j+3;
            }
            surface=new Surface(new double[vertices*3],ids);
        }else if(count!=expected || vertices*3!=surface.xyz().length)return false;
        var point=new Vector3f();
        double angle=Math.toRadians(yaw),c=Math.cos(angle),s=Math.sin(angle);
        int start=0;
        var xyz=surface.xyz();
        for(int i=0;i<count;i++){
            var e=entries.get(i);
            var matrix=e.pose.pose();
            var source=e.shape.vertices();
            if(!e.shape.bounded(matrix,ox,oy,oz))return false;
            if(!focused || e.required){
                for(int p=0;p<source.length;p+=3){
                    matrix.transformPosition((float)source[p],(float)source[p+1],(float)source[p+2],point);
                    double x=(double)point.x-ox,z=(double)point.z-oz;
                    xyz[start+p]=c*x+s*z;
                    xyz[start+p+1]=(double)point.y-oy;
                    xyz[start+p+2]=c*z-s*x;
                }
            }
            start+=source.length;
        }
        var frame=session.frame(surface,yaw,partial);
        scanned=true;
        if(frame==null)return false;
        var required=focused?null:session.requiredCorners();
        if(required!=null && required.length!=surface.indices().length)return false;
        int offset=0;
        for(int i=0;i<count;i++){
            var e=entries.get(i);
            int end=offset+e.shape.vertices().length/2;
            if(required!=null){
                e.required=false;
                for(int p=offset;p<end;p++)if(required[p]){e.required=true;break;}
            }
            if(!focused || e.required){
                var correction=frame.transform(offset);
                for(int p=offset+1;p<end;p++)if(frame.transform(p)!=correction)return false;
                if(correction!=null && session.translationOnly()){
                    // The pulse path only translates. It leaves the entire
                    // 3x3 linear transform and normal matrix untouched.
                    var d=correction.offset();
                    var matrix=e.pose.pose();
                    e.tx=(float)(matrix.m30()+c*d.x()-s*d.z());
                    e.ty=(float)(matrix.m31()+d.y());
                    e.tz=(float)(matrix.m32()+s*d.x()+c*d.z());
                    if(!Float.isFinite(e.tx+e.ty+e.tz))return false;
                    e.translate=true;
                }else if(correction!=null){
                    e.corrected=e.pose.copy();
                    var change=world(correction,ox,oy,oz,(float)angle);
                    change.mul(e.pose.pose(),e.corrected.pose());
                    new Matrix3f(change).mul(e.pose.normal(),e.corrected.normal());
                    if(!e.corrected.pose().isFinite() || !e.corrected.normal().isFinite())return false;
                }
            }
            offset=end;
        }
        if(required!=null)focused=true;
        if(!attempted && root!=null && session.translationOnly())try{
            attempted=true;
            pulse=DirectPulse.learn(root,entries,count,frame,session.bounds());
        }catch(RuntimeException | LinkageError incompatible){pulse=null;}
        return true;
    }

    // Conjugate the local rigid transformation by the yaw and translation of
    // this dispatch. JOML positive Y rotates the XZ plane opposite entity yaw.
    private static Matrix4f world(VisualAlignment.Transform t,float x,float y,float z,float a){
        var local=new Matrix4f(
            (float)t.x().x(),(float)t.x().y(),(float)t.x().z(),0,
            (float)t.y().x(),(float)t.y().y(),(float)t.y().z(),0,
            (float)t.z().x(),(float)t.z().y(),(float)t.z().z(),0,
            (float)t.offset().x(),(float)t.offset().y(),(float)t.offset().z(),1);
        return new Matrix4f().translation(x,y,z).rotateY(-a).mul(local).rotateY(a).translate(-x,-y,-z);
    }
}
