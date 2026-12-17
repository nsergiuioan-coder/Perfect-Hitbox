package perfecthitbox.client;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Mob;
import perfecthitbox.*;

/** A bounded search for repeatable shapes. A capture runs on one detached
 * prototype at a time, under the same render budget as the primary shape. */
final class StateRecorder {
    private static final class Candidate {
        final int selector;
        final ModelNames name;
        long key;
        DefaultGear gear;
        double score;
        PoseRecorder recorder;
        Candidate(int selector,ModelNames name){this.selector=selector;this.name=name;}

        boolean apply(Mob m,boolean confirmation){
            if(name!=null){
                if(!ModelScale.setName(m,name.id(),name.name()))return false;
                long current=ModelScale.nameKey(m,name.id());
                if(current==0 || confirmation && current!=key)return false;
                key=current;
                return true;
            }
            if(selector==PoseBundle.EQUIPMENT){
                if(gear!=null)return gear.apply(m);
                if(!EquipmentProbe.apply(m,0))return false;
                gear=new DefaultGear(m);
                key=gear.key;
                return true;
            }
            if(confirmation && selector>=PoseBundle.INT_LOW)
                return ModelScale.confirmInt(m,selector);
            return ModelScale.enable(m,selector);
        }
    }

    private final Mob prototype;
    private final PoseRecorder base;
    private final ArrayList<Candidate> probes=new ArrayList<>();
    private final ArrayList<Candidate> selected=new ArrayList<>();
    private boolean baseDone,ranked;
    private int next;
    private StateGeometry reference,repeat,changed;

    StateRecorder(Mob mob){
        prototype=mob;
        base=new PoseRecorder(mob);
    }

    boolean waiting(){
        if(!ranked)return base.waiting();
        if(next>=selected.size())return false;
        PoseRecorder current=selected.get(next).recorder;
        return current!=null && current.waiting();
    }

    private StateGeometry capture(Minecraft mc,Candidate candidate,boolean confirmation){
        var m=(Mob)prototype.getType().create(mc.level);
        if(m==null || m.isAddedToLevel() || candidate!=null && !candidate.apply(m,confirmation))
            throw new IllegalArgumentException("Invalid state probe");
        m.tickCount=1;
        m.moveTo(0,83,0,0,PoseProfile.pitch(8));
        m.yBodyRot=m.yBodyRotO=0;
        m.yHeadRot=m.yHeadRotO=PoseProfile.yaw(8);
        var mesh=ClickGeometry.captureProfile(mc,m,true);
        var size=m.getDimensions(m.getPose());
        return new StateGeometry(mesh,size.width(),size.height());
    }

    private void discover(Minecraft mc){
        for(int selector:ModelScale.states(prototype))probes.add(new Candidate(selector,null));
        if(EquipmentProbe.candidate(prototype))probes.add(new Candidate(PoseBundle.EQUIPMENT,null));
        for(var name:ModelNames.candidates(mc,prototype))
            probes.add(new Candidate(PoseBundle.TEXT+name.id(),name));
    }

    boolean advance(Minecraft mc) throws IOException {
        if(!baseDone){
            if(!base.advance(mc))return false;
            baseDone=true;
            if(!base.canBranch())return true;
            try{discover(mc);}
            catch(RuntimeException | LinkageError unsupported){/* Keep any valid probes found so far. */}
            return probes.isEmpty();
        }
        if(ranked){
            var c=selected.get(next);
            try{
                if(c.recorder==null)c.recorder=new PoseRecorder(prototype,c.selector,c.gear,c.name);
                if(!c.recorder.advance(mc))return false;
            }catch(IOException | RuntimeException | LinkageError unsupported){c.recorder=null;}
            return ++next==selected.size();
        }
        try{
            if(reference==null){reference=capture(mc,null,false);return false;}
            if(repeat==null){
                repeat=capture(mc,null,false);
                return reference.distance(repeat)>.001;
            }
            var c=probes.get(next);
            var sample=capture(mc,c,changed!=null);
            if(changed==null){
                if(reference.distance(sample)>.001){changed=sample;return false;}
            }else{
                double score=reference.response(repeat,changed,sample);
                // Only infer a packed numeric model selector for a repeatable
                // topology change. The confirmation perturbs the next byte.
                if(c.selector>=PoseBundle.INT_LOW && c.selector<PoseBundle.TEXT &&
                    changed.mesh().faceCount()==reference.mesh().faceCount())score=0;
                if(score>0){
                    // Prefer age and model identity over incidental gestures.
                    c.score=score+(c.selector==PoseBundle.BABY?6:c.name!=null?4:c.gear!=null?2:0);
                    selected.add(c);
                }
            }
        }catch(RuntimeException | LinkageError unsupported){
            if(repeat==null)return true;
        }
        changed=null;
        if(++next<probes.size())return false;
        reference=repeat=null;
        selected.sort(Comparator.comparingDouble((Candidate c)->c.score).reversed());
        while(selected.size()>PoseBundle.MAX_CHOICES)selected.removeLast();
        probes.clear();
        ranked=true;
        next=0;
        return selected.isEmpty();
    }

    byte[] encode() throws IOException {
        byte[] first=base.encode();
        var choices=new ArrayList<PoseBundle.Encoded>();
        for(var c:selected){
            if(c.recorder==null)continue;
            try{
                byte[] second=c.recorder.encode();
                if(!Arrays.equals(first,second))choices.add(new PoseBundle.Encoded(c.selector,c.key,second));
            }catch(IOException | RuntimeException unsupported){
                // Optional state cannot invalidate an independently recorded base.
            }
        }
        while(!choices.isEmpty()){
            try{return PoseBundle.packMany(first,choices);}
            catch(IOException unsupported){choices.removeLast();}
        }
        return first;
    }
}
