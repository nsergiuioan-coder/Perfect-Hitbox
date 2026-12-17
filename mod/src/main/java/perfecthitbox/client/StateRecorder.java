package perfecthitbox.client;

import java.io.IOException;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Mob;
import perfecthitbox.*;

/** A bounded search for a second, reproducible shape. Each probe owns a
 * detached entity and runs under the same render budget as the main capture. */
final class StateRecorder {
    private final Mob prototype;
    private final PoseRecorder base;
    private PoseRecorder alternate;
    private int[] states;
    private int next,selected=PoseBundle.NONE;
    private StateGeometry reference,repeat,changed;
    private double best;

    StateRecorder(Mob mob){
        prototype=mob;
        base=new PoseRecorder(mob);
    }

    boolean waiting(){return (alternate==null?base:alternate).waiting();}

    private StateGeometry capture(Minecraft mc,int state){
        var m=(Mob)prototype.getType().create(mc.level);
        if(m==null || m.isAddedToLevel() || (state!=PoseBundle.NONE && !ModelScale.enable(m,state)))
            throw new IllegalArgumentException("Invalid state probe");
        m.tickCount=1;
        m.moveTo(0,83,0,0,0);
        m.yHeadRot=m.yHeadRotO=m.yBodyRot=m.yBodyRotO=0;
        var mesh=ClickGeometry.captureProfile(mc,m,true);
        var size=m.getDimensions(m.getPose());
        return new StateGeometry(mesh,size.width(),size.height());
    }

    boolean advance(Minecraft mc) throws IOException {
        if(states==null){
            if(!base.advance(mc))return false;
            if(!base.canBranch())return true;
            try{states=ModelScale.states(prototype);}
            catch(RuntimeException | LinkageError unsupported){return true;}
            return states.length==0;
        }
        if(alternate!=null){
            try{return alternate.advance(mc);}
            catch(IOException | RuntimeException | LinkageError unsupported){
                alternate=null;
                return true;
            }
        }
        try{
            if(reference==null){reference=capture(mc,PoseBundle.NONE);return false;}
            if(repeat==null){
                repeat=capture(mc,PoseBundle.NONE);
                return reference.distance(repeat)>.001;
            }
            int state=states[next];
            var sample=capture(mc,state);
            if(changed==null){
                if(reference.distance(sample)>.001){changed=sample;return false;}
            }else{
                double score=reference.response(repeat,changed,sample);
                if(score>best){
                    selected=state;
                    best=score;
                }
            }
        }catch(RuntimeException | LinkageError unsupported){
            if(repeat==null)return true;
        }
        changed=null;
        if(++next<states.length)return false;
        reference=repeat=null;
        if(selected==PoseBundle.NONE)return true;
        try{alternate=new PoseRecorder(prototype,selected);}
        catch(RuntimeException | LinkageError unsupported){return true;}
        return false;
    }

    byte[] encode() throws IOException {
        byte[] first=base.encode();
        if(alternate!=null){
            try{
                byte[] second=alternate.encode();
                if(!Arrays.equals(first,second))return PoseBundle.pack(first,selected,second);
            }catch(IOException | RuntimeException unsupported){
                // Optional state cannot invalidate an independently recorded base.
            }
        }
        return first;
    }
}
