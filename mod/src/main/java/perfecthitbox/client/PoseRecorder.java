package perfecthitbox.client;

import java.io.IOException;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Mob;
import perfecthitbox.*;

/** One isolated, incremental recording. Only quantized snapshots leave the render thread. */
final class PoseRecorder {
    private final Mob prototype;
    private Mob current;
    private final short[][][] frames=new short[9][MotionCurves.TICKS][];
    private final short[][] delayed=new short[4][];
    private int angle=-2,tick;
    private boolean moving,rotates=true,view,preserveSlots,rigid;
    private Surface neutral;
    private double width,height;
    private FaceBudget budget;
    private static final class ChangedTopology extends IOException {}
    PoseRecorder(Mob mob){prototype=mob;}

    private short[] sample(Minecraft mc,int body,int key,int age) throws IOException {
        if(age==0)current=(Mob)prototype.getType().create(mc.level);
        current.tickCount=age+1;
        current.moveTo(0,83,0,body,PoseProfile.pitch(key));
        current.yBodyRot=current.yBodyRotO=body;
        current.yHeadRot=current.yHeadRotO=body+PoseProfile.yaw(key);
        return record(mc,current);
    }

    private short[] record(Minecraft mc,Mob mob) throws IOException {
        Surface surface=ClickGeometry.captureProfile(mc,mob,preserveSlots);
        if(neutral==null){
            neutral=surface;
            width=mob.getBbWidth();
            height=mob.getBbHeight();
            if(surface.faceCount()>PoseProfile.MAX_FACES)budget=new FaceBudget(surface);
        }
        if(surface.faceCount()!=neutral.faceCount())throw new ChangedTopology();
        if(budget!=null)surface=budget.select(surface,PoseProfile.MAX_FACES);
        return MotionCurves.quantize(surface,mob.getBbWidth(),mob.getBbHeight());
    }
    private short[] observer(Minecraft mc,int azimuth,int elevation) throws IOException {
        var m=(Mob)prototype.getType().create(mc.level);
        m.tickCount=1;
        var eye=mc.gameRenderer.getMainCamera().getPosition();
        double u=(azimuth/48.-.5)*Math.PI*2,v=(elevation-4)*Math.PI/8;
        double horizontal=6*Math.cos(v);
        m.moveTo(eye.x-horizontal*Math.sin(u),eye.y-6*Math.sin(v),eye.z-horizontal*Math.cos(u),0,0);
        m.yHeadRot=m.yBodyRot=m.yHeadRotO=m.yBodyRotO=0;
        return record(mc,m);
    }

    boolean advance(Minecraft mc) throws IOException {
        try{return step(mc);}
        catch(ChangedTopology ex){
            if(preserveSlots){
                // A renderer genuinely swapped meshes. Keep a single valid
                // neutral capture instead of mixing incompatible poses.
                rigid=true;
                return true;
            }
            preserveSlots=true;
            neutral=null;budget=null;current=null;
            moving=view=false;rotates=true;
            angle=-2;tick=0;
            return false;
        }
    }
    private boolean step(Minecraft mc) throws IOException {
        if(angle==-2){
            if(tick==0)frames[4][0]=sample(mc,0,4,0);
            else delayed[tick-1]=sample(mc,0,4,11+tick);
            if(++tick==5){
                for(short[] s:delayed)if(!Arrays.equals(s,frames[4][0]))moving=true;
                angle=-1;tick=0;
            }
        }else if(angle==-1){
            var a=frames[4][0];var b=sample(mc,90,4,0);
            double fixed=0,turned=0;
            for(int j=0;j<a.length;j+=3){
                fixed+=Math.abs(a[j]-b[j])+Math.abs(a[j+2]-b[j+2]);
                turned+=Math.abs(-a[j+2]-b[j])+Math.abs(a[j]-b[j+2]);
            }
            rotates=fixed>=turned*.5;
            if(!moving && rotates){
                var left=observer(mc,12,3);
                var right=observer(mc,36,5);
                view=left.length==right.length && difference(left,right)>100;
            }
            angle=0;
        }else{
            frames[angle][tick]=view?observer(mc,tick,angle):sample(mc,0,angle,tick);
            if(++tick==(moving || view?MotionCurves.TICKS:1)){tick=0;angle++;}
        }
        return angle==9;
    }
    private static long difference(short[] a,short[] b) {
        long total=0;
        for(int i=0;i<a.length;i++)total+=Math.abs(a[i]-b[i]);
        return total;
    }
    byte[] encode() throws IOException {
        if(!rigid){
            try{return encodeMotion();}
            catch(IOException tooLarge){
                // All samples have passed quantization. Only encoding can fail here.
            }
        }
        return FaceBudget.rigid(neutral,width,height,rotates);
    }
    private byte[] encodeMotion() throws IOException {
        if(view)return MotionCurves.encode(frames,rotates,0,0,true);
        if(!moving) {
            var single=new short[9][1][];
            for(int i=0;i<9;i++)single[i][0]=frames[i][0];
            return MotionCurves.encode(single,rotates,0,0);
        }
        // Infer transition length from a delayed second update, and find
        // repeated trajectory segments without hardcoding any model timings.
        var center=frames[4];
        int start=12,period=0;
        long best=Long.MAX_VALUE;
        for(int i=12;i>=1;i--){
            long error=0;
            for(int j=0;j<delayed.length;j++)error+=difference(center[i+j],delayed[j]);
            if(error<best){start=i;best=error;}
        }
        for(int length=3;length+start+4<center.length;length++){
            long diff=0,travel=0;
            for(int j=0;j<5;j++){
                diff+=difference(center[start+j],center[start+length+j]);
                travel+=difference(center[start],center[start+j]);
            }
            if(travel>0 && diff*50<travel){period=length;break;}
        }
        return MotionCurves.encode(frames,rotates,start,period);
    }
}
