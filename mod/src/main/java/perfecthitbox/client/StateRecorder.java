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
        final Candidate control;
        long key;
        DefaultGear gear;
        boolean oppositeHand;
        VariantSize size;
        double score;
        PoseRecorder recorder;
        Candidate(int selector,ModelNames name){this(selector,name,null);}
        Candidate(int selector,ModelNames name,Candidate control){
            this.selector=selector;
            this.name=name;
            this.control=control;
        }
        boolean shifted(){return selector==PoseBundle.SHIFT || selector>=PoseBundle.SHIFT_TEXT;}

        boolean apply(Mob m,boolean confirmation){
            if(selector==PoseBundle.SEATED)return true;
            if(size!=null)return size.apply(m);
            if(name!=null){
                if(!name.apply(m))return false;
                long current=ModelScale.nameKey(m,name.id());
                if(current==0 || confirmation && current!=key)return false;
                key=current;
                return true;
            }
            if(selector==PoseBundle.EQUIPMENT){
                if(gear!=null)return gear.apply(m);
                if(!EquipmentProbe.apply(m,0))return false;
                if(oppositeHand){
                    if(m.getMainHandItem().isEmpty() && m.getOffhandItem().isEmpty())return false;
                    boolean initial=m.isLeftHanded();
                    m.setLeftHanded(!initial);
                    if(m.isLeftHanded()==initial)return false;
                }
                gear=new DefaultGear(m);
                key=gear.key;
                return true;
            }
            if(confirmation && selector>=PoseBundle.INT_LOW && selector<PoseBundle.TEXT)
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
    private Candidate babyWithoutAi,seated,opposite;
    private Mob warming;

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

    private Mob create(Minecraft mc,Candidate candidate,boolean confirmation){
        var m=(Mob)prototype.getType().create(mc.level);
        if(m==null || m.isAddedToLevel() || candidate!=null && !candidate.apply(m,confirmation))
            throw new IllegalArgumentException("Invalid state probe");
        m.tickCount=1;
        m.moveTo(0,83,0,0,PoseProfile.pitch(8));
        m.yBodyRot=m.yBodyRotO=0;
        m.yHeadRot=m.yHeadRotO=PoseProfile.yaw(8);
        return m;
    }

    private StateGeometry capture(Minecraft mc,Candidate candidate,boolean confirmation,boolean warm){
        // Animation controllers can initially expose only the setup pose.
        // Use the same two draws for the matching control and changed model.
        // Never tick the prototype, and schedule at most one draw per advance.
        if(warm && warming==null){
            warming=create(mc,candidate,confirmation);
            ClickGeometry.captureDetached(mc,warming,true,false);
            return null;
        }
        var m=warm?warming:create(mc,candidate,confirmation);
        warming=null;
        if(warm)m.tickCount=8;
        var mesh=ClickGeometry.captureDetached(mc,m,true,candidate!=null && candidate.selector==PoseBundle.SEATED);
        var size=m.getDimensions(m.getPose());
        return new StateGeometry(mesh,size.width(),size.height());
    }

    private void discover(Minecraft mc){
        for(int selector:ModelScale.states(prototype))probes.add(new Candidate(selector,null));
        if(EquipmentProbe.candidate(prototype)){
            probes.add(new Candidate(PoseBundle.EQUIPMENT,null));
            var other=new Candidate(PoseBundle.EQUIPMENT,null);
            other.oppositeHand=true;
            probes.add(other);
        }
        if(!prototype.isMultipartEntity() && mc.getEntityRenderDispatcher().getRenderer(prototype)
                instanceof net.minecraft.client.renderer.entity.LivingEntityRenderer<?,?>)
            probes.add(new Candidate(PoseBundle.SEATED,null));
        var names=new ArrayList<Candidate>();
        for(var name:ModelNames.candidates(mc,prototype)){
            var c=new Candidate(PoseBundle.TEXT+name.id(),name);
            probes.add(c);
            names.add(c);
        }
        try{
            for(var size:VariantSize.candidates(prototype)){
                var c=new Candidate(PoseBundle.DIMENSIONS,null);
                c.key=size.key();
                c.size=size;
                probes.add(c);
            }
        }catch(RuntimeException | LinkageError unsupported){/* Continue with shared flags. */}
        if(ModelScale.canShift(prototype)){
            for(var c:names){
                var name=new ModelNames(c.name.id(),c.name.name(),true);
                probes.add(new Candidate(PoseBundle.SHIFT_TEXT+name.id(),name,c));
            }
            probes.add(new Candidate(PoseBundle.SHIFT,null));
        }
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
                if(c.recorder==null)c.recorder=new PoseRecorder(prototype,c.selector,c.gear,c.name,c.size);
                if(!c.recorder.advance(mc))return false;
            }catch(IOException | RuntimeException | LinkageError unsupported){c.recorder=null;}
            return ++next==selected.size();
        }
        var c=probes.get(next);
        boolean shift=c.shifted();
        try{
            if(reference==null){reference=capture(mc,c.control,false,shift);return false;}
            if(repeat==null){
                repeat=capture(mc,c.control,true,shift);
                if(repeat==null || reference.distance(repeat)<=.001)return false;
                if(!shift && c.control==null)return true;
                return finishProbe();
            }
            var sample=capture(mc,c,changed!=null,shift);
            if(sample==null)return false;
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
                    c.score=score+(c.selector==PoseBundle.BABY?6:c.name!=null || c.size!=null?4:c.gear!=null?2:0);
                    if(c.selector==PoseBundle.BABY_NO_AI)babyWithoutAi=c;
                    else if(c.selector==PoseBundle.SEATED)seated=c;
                    else if(c.oppositeHand)opposite=c;
                    else selected.add(c);
                    // The two independent probes must both have produced a
                    // repeatable change. Compare the combination against the
                    // baby alone, on fresh copies, before reserving any space.
                    if(c.selector==PoseBundle.NO_AI || c.selector==PoseBundle.BABY){
                        int other=c.selector==PoseBundle.NO_AI?PoseBundle.BABY:PoseBundle.NO_AI;
                        for(var prior:selected)if(prior.selector==other){
                            var baby=c.selector==PoseBundle.BABY?c:prior;
                            probes.add(new Candidate(PoseBundle.BABY_NO_AI,null,baby));
                            break;
                        }
                    }
                }
            }
        }catch(RuntimeException | LinkageError unsupported){
            if(!shift && c.control==null && repeat==null)return true;
        }
        return finishProbe();
    }

    private boolean finishProbe(){
        warming=null;
        changed=null;
        if(++next<probes.size()){
            // A named model may differ even without the shared flag.
            if(probes.get(next).shifted() || probes.get(next).control!=null)reference=repeat=null;
            return false;
        }
        reference=repeat=null;
        // Preserve the original three regular choices. Reserve space for
        // the general shifted pose before adding model-specific overrides.
        var shifted=new ArrayList<Candidate>();
        selected.removeIf(c->{
            if(!c.shifted())return false;
            shifted.add(c);
            return true;
        });
        var best=Comparator.comparingDouble((Candidate c)->c.score).reversed();
        selected.sort(best);
        while(selected.size()>3)selected.removeLast();
        // A conjunction must win over either single flag on the server.
        if(babyWithoutAi!=null)selected.addFirst(babyWithoutAi);
        shifted.sort(Comparator.comparingInt((Candidate c)->c.selector==PoseBundle.SHIFT?0:1).thenComparing(best));
        while(selected.size()+shifted.size()>PoseBundle.MAX_CHOICES)shifted.removeLast();
        shifted.sort(Comparator.comparingInt(c->c.selector==PoseBundle.SHIFT?1:0));
        selected.addAll(shifted);
        // Keep the normal alternatives in their original order and budget.
        if(seated!=null && selected.size()<PoseBundle.MAX_CHOICES)selected.add(seated);
        if(opposite!=null && selected.size()<PoseBundle.MAX_CHOICES &&
                selected.stream().noneMatch(c->c.selector==PoseBundle.EQUIPMENT && c.key==opposite.key))
            selected.add(opposite);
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
