package perfecthitbox.client;

import java.io.IOException;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Mob;
import perfecthitbox.*;

/** One isolated recording. Workers receive only detached geometry or quantized snapshots. */
final class PoseRecorder {
    private final Mob prototype;
    private final int state;
    private final DefaultGear gear;
    private final ModelNames named;
    private final VariantSize size;
    private Mob current;
    private final short[][][] frames=new short[9][MotionCurves.TICKS][];
    private final short[][] delayed=new short[4][];
    private final int[][] fixed=new int[9][];
    private final short[][] precise=new short[9][];
    private static final int[] PROBES={10,23,37};
    private long ageError,relativeError;
    private boolean ageDriven;
    private static final int[] IDS=IdMotion.probeIds();
    private short[][] idSamples;
    private boolean neutralMatched;
    private short[] firstStatic;
    private int idIndex;
    private int gap=2;
    private short[][][] sparse;
    private int angle=-2,tick;
    private boolean moving,rotates=true,view,preserveSlots,rigid,clip;
    private Surface neutral;
    private boolean bends;
    private short[] positiveYaw;
    private LocalYaw localYaw;
    private short[][] bodyFrames;
    private int bodyIndex;
    private int warmup;
    private Mob recovering;
    private boolean prime;
    private double width,height;
    private int scaleField=-1,probe;
    private UniformScale.Sample[] scales;
    private FaceBudget budget;
    private java.util.concurrent.CompletableFuture<FaceBudget> ranking;
    boolean waiting(){return ranking!=null && !ranking.isDone();}
    private static final class ChangedTopology extends IOException {}
    PoseRecorder(Mob mob){
        this(mob,PoseBundle.NONE);
    }
    PoseRecorder(Mob mob,int state){
        this(mob,state,null,null);
    }
    PoseRecorder(Mob mob,int state,DefaultGear gear,ModelNames named){
        this(mob,state,gear,named,null);
    }
    PoseRecorder(Mob mob,int state,DefaultGear gear,ModelNames named,VariantSize size){
        prototype=mob;
        this.state=state;
        this.gear=gear;
        this.named=named;
        this.size=size;
        if(state==PoseBundle.NONE && ModelScale.canVary(mob))scales=new UniformScale.Sample[4];
    }
    boolean canBranch(){return scaleField<0;}
    private Mob create(Minecraft mc) throws IOException {
        var m=(Mob)prototype.getType().create(mc.level);
        if(m==null || m.isAddedToLevel())throw new IOException("Missing detached prototype");
        if(state!=PoseBundle.NONE && state!=PoseBundle.SEATED && !(size!=null?size.apply(m):named!=null?named.apply(m):
                gear!=null?gear.apply(m):ModelScale.enable(m,state)))
            throw new IOException("Unsupported state");
        return m;
    }

    // Sample one detached prototype per scheduling unit. Some renderers
    // initialize their synchronized scale during the very first render.
    private void measureScale(Minecraft mc){
        try{
            var m=(Mob)prototype.getType().create(mc.level);
            m.tickCount=1;
            m.moveTo(0,83,0,0,0);
            m.yBodyRot=m.yBodyRotO=m.yHeadRot=m.yHeadRotO=0;
            var mesh=ClickGeometry.captureDetached(mc,m,true,state==PoseBundle.SEATED);
            var values=ModelScale.candidates(m);
            if(values.isEmpty() || m.getBbWidth()!=prototype.getBbWidth() ||
                    m.getBbHeight()!=prototype.getBbHeight() || mesh.faceCount()>16384){
                scales=null;return;
            }
            scales[probe++]=new UniformScale.Sample(mesh,values);
            if(probe==scales.length){
                scaleField=UniformScale.infer(scales);
                scales=null;
            }
        }catch(RuntimeException | LinkageError ignored){scales=null;}
    }

    private short[] sample(Minecraft mc,int body,int key,int age) throws IOException {
        return sample(mc,body,key,age,idSamples==null?-1:0);
    }
    private short[] sample(Minecraft mc,int body,int key,int age,int id) throws IOException {
        boolean fresh=age==0 || current==null;
        if(fresh){
            current=create(mc);
            if(id>=0){
                if(current.isAddedToLevel() || current.isMultipartEntity())throw new IOException("Registered prototype");
                current.setId(id);
            }
        }
        current.tickCount=age+1;
        current.moveTo(0,83,0,body,PoseProfile.pitch(key));
        current.yBodyRot=current.yBodyRotO=body;
        current.yHeadRot=current.yHeadRotO=body+(state==PoseBundle.SEATED?RiderPose.yaw(key):PoseProfile.yaw(key));
        if(fresh && prime){
            // The very first draw can expose a setup mesh which disappears
            // immediately. Start the sequence after its initialization pass.
            current.tickCount=0;
            ClickGeometry.captureDetached(mc,current,false,state==PoseBundle.SEATED);
            current.tickCount=age+1;
        }
        return record(mc,current);
    }

    private short[] record(Minecraft mc,Mob mob) throws IOException {
        Surface surface=ClickGeometry.captureDetached(mc,mob,preserveSlots,state==PoseBundle.SEATED);
        if(scaleField>=0){
            double scale=ModelScale.value(mob,scaleField);
            if(!Double.isFinite(scale))throw new IOException("Scale lost during capture");
            double[] xyz=surface.xyz().clone();
            for(int i=0;i<xyz.length;i++)xyz[i]/=scale;
            surface=new Surface(xyz,surface.indices());
        }
        double w=mob.getBbWidth(),h=mob.getBbHeight();
        if(scaleField<0){
            // A detached instance can still have the raw type's cached box.
            // Query the pose without refreshDimensions, which can spawn parts.
            try{
                var dimensions=mob.getDimensions(mob.getPose());
                if(dimensions.width()>0 && dimensions.height()>0 &&
                        Float.isFinite(dimensions.width()+dimensions.height())){
                    w=dimensions.width();
                    h=dimensions.height();
                }
            }catch(RuntimeException | LinkageError unavailable){
                // Some custom poses require a fully added entity.
            }
        }
        if(clip)surface=BoundedSurface.clip(surface,w,h);
        if(neutral==null){
            neutral=surface;
            width=w;
            height=h;
            if(surface.faceCount()>PoseProfile.MAX_FACES){
                Surface captured=surface;
                ranking=java.util.concurrent.CompletableFuture.supplyAsync(()->{
                    try{return new FaceBudget(captured);}
                    catch(IOException ex){throw new java.io.UncheckedIOException(ex);}
                });
                return null;
            }
        }
        if(surface.faceCount()!=neutral.faceCount())throw new ChangedTopology();
        if(budget!=null)surface=budget.select(surface,PoseProfile.MAX_FACES);
        if(angle>=0 && angle<9 && !moving && !view){
            precise[angle]=MotionCurves.fine(surface,w,h);
            fixed[angle]=MotionCurves.fixed(surface,w,h);
        }
        return MotionCurves.quantize(surface,w,h);
    }
    private short[] observer(Minecraft mc,int azimuth,int elevation) throws IOException {
        var m=create(mc);
        m.tickCount=1;
        var eye=mc.gameRenderer.getMainCamera().getPosition();
        double u=(azimuth/48.-.5)*Math.PI*2,v=(elevation-4)*Math.PI/8;
        double horizontal=6*Math.cos(v);
        m.moveTo(eye.x-horizontal*Math.sin(u),eye.y-6*Math.sin(v),eye.z-horizontal*Math.cos(u),0,0);
        m.yHeadRot=m.yBodyRot=m.yHeadRotO=m.yBodyRotO=0;
        return record(mc,m);
    }

    private RetainedAngles retention;

    boolean advance(Minecraft mc) throws IOException {
        if(retention!=null){
            // Optional probe: one draw per credit. Keep all nine original
            // angles untouched if this renderer cannot be sampled again.
            try{return retention.observe(sample(mc,0,retention.angle(),retention.age()));}
            catch(IOException | RuntimeException | LinkageError unsupported){
                retention=null;
                return true;
            }
        }
        if(recovering!=null){
            // Some models only initialize bone transforms after a full render.
            // Do not tick or insert the detached entity into the level.
            recovering.tickCount++;
            try{ClickGeometry.captureDetached(mc,recovering,true,state==PoseBundle.SEATED);}
            catch(ClickGeometry.InvalidMesh ignored){}
            if(++warmup==7)recovering=null;
            return false;
        }
        if(angle==-3){
            try{
                if(idSamples==null){
                    // Avoid touching IDs for renderers with stable first frames.
                    short[] initial=sample(mc,0,4,0);
                    if(!PoseProfile.needsInstanceProbes(frames[4][0],initial)){
                        // Independent constructors can draw nearly the same pose
                        // by chance. Confirm once on a later scheduling credit.
                        if(neutralMatched || state!=PoseBundle.NONE || clip || budget!=null)angle=-1;
                        neutralMatched=true;
                        return false;
                    }
                    idSamples=new short[IDS.length][];
                }else{
                    idSamples[idIndex]=sample(mc,0,4,0,IDS[idIndex]);
                    if(++idIndex==IDS.length)angle=-1;
                }
            }catch(RuntimeException | IOException failure){angle=-1;idSamples=null;}
            return false;
        }
        if(bodyFrames!=null){
            try{
                int i=bodyIndex, yaw=(i%9)*40;
                short[] v=sample(mc,yaw,(i/9)*3+1,0);
                double rad=Math.toRadians(yaw),c=Math.cos(rad),s=Math.sin(rad);
                for(int j=0;j<v.length;j+=3){
                    long x=Math.round(c*v[j]+s*v[j+2]),z=Math.round(c*v[j+2]-s*v[j]);
                    if(Math.abs(x)>32760 || Math.abs(z)>32760)throw new IOException("Body extent");
                    v[j]=(short)x;v[j+2]=(short)z;
                }
                bodyFrames[i]=v;
                return ++bodyIndex==bodyFrames.length;
            }catch(IOException | RuntimeException failed){bodyFrames=null;return true;}
        }
        if(scales!=null){measureScale(mc);return false;}
        try{return step(mc);}
        catch(ClickGeometry.InvalidMesh invalid){
            if(warmup!=0)throw invalid;
            recovering=current==null?prototype:current;
            prime=true;
            warmup=1;
            restart();
            return false;
        }
        catch(MotionCurves.OutsideBounds outside){
            if(clip)throw outside;
            clip=true;
            restart();
            return false;
        }
        catch(ChangedTopology ex){
            if(angle>=9){sparse=null;ageDriven=false;return true;}
            // Faces can briefly collapse during an animation. Retain their
            // slots before considering an initialization draw that advances time.
            if(!preserveSlots){
                preserveSlots=true;
                restart();
                return false;
            }
            if(!prime){
                prime=true;
                restart();
                return false;
            }
            // Never mix incompatible topologies in one trajectory.
            rigid=true;
            return true;
        }
    }
    private void restart(){
        neutral=null;budget=null;current=null;ranking=null;positiveYaw=null;localYaw=null;
        moving=view=ageDriven=false;rotates=true;
        ageError=relativeError=0;sparse=null;gap=2;
        idSamples=null;idIndex=0;neutralMatched=false;firstStatic=null;
        angle=-2;tick=0;
    }
    private boolean step(Minecraft mc) throws IOException {
        if(angle>=9)return calibrate(mc);
        if(angle==-2){
            if(tick==0){
                if(ranking==null){
                    frames[4][0]=sample(mc,0,4,0);
                    if(ranking!=null)return false;
                }else{
                    if(waiting())return false;
                    budget=ranking.join();
                    ranking=null;
                    frames[4][0]=MotionCurves.quantize(budget.select(neutral,PoseProfile.MAX_FACES),width,height);
                }
            }
            else delayed[tick-1]=sample(mc,0,4,11+tick);
            if(++tick==5){
                for(short[] s:delayed)if(!Arrays.equals(s,frames[4][0]))moving=true;
                // The normal angular sweep records an independent neutral
                // prototype at tick one. Preserve the matching original now,
                // without another draw or changing any entity identifiers.
                if(!moving && scaleField<0 && !clip && budget==null && state==PoseBundle.NONE &&
                        !prototype.isMultipartEntity())firstStatic=frames[4][0];
                angle=moving && scaleField<0 && !prototype.isMultipartEntity()?-3:-1;tick=0;
            }
        }else if(angle==-4){
            localYaw=LocalYaw.infer(frames[4][0],positiveYaw,sample(mc,-90,4,0));
            positiveYaw=null;
            angle=0;
        }else if(angle==-1){
            var a=frames[4][0];var b=sample(mc,90,4,0);
            double fixed=0,turned=0;
            for(int j=0;j<a.length;j+=3){
                fixed+=Math.abs(a[j]-b[j])+Math.abs(a[j+2]-b[j+2]);
                turned+=Math.abs(-a[j+2]-b[j])+Math.abs(a[j]-b[j+2]);
            }
            rotates=fixed>=turned*.5;
            bends=turned>4*a.length && turned<fixed;
            if(bends && rotates && moving && !clip && budget==null && scaleField<0){
                positiveYaw=b;
                angle=-4;
                return false;
            }
            if(!moving && rotates)view=observerDependent(mc);
            angle=0;
        }else{
            frames[angle][tick]=view?observer(mc,tick,angle):sample(mc,0,angle,tick);
            if(++tick==(moving || view?MotionCurves.TICKS:1)){tick=0;angle++;}
        }
        if(angle!=9 || moving && !view)return false;
        if(bends && rotates && !view && !clip && budget==null){
            // Replace the head axis only if it has no measurable effect.
            for(int i=0;i<9;i+=3){
                var middle=frames[i+1][0];
                if(difference(middle,frames[i][0])>middle.length ||
                        difference(middle,frames[i+2][0])>middle.length)return true;
            }
            bodyFrames=new short[BodyRotation.COUNT][];
            return false;
        }
        if(state==PoseBundle.NONE && !view && !bends && rotates && !prime && !clip &&
                budget==null && scaleField<0 && !prototype.isMultipartEntity()){
            retention=RetainedAngles.probe(frames);
            return retention==null;
        }
        return true;
    }

    // A pose chosen independently for each entity can look like a response
    // to the observer. Compare equal-height views and repeat the experiment
    // in reverse order before discarding the head and pitch samples.
    private boolean observerDependent(Minecraft mc) throws IOException {
        var left=observer(mc,12,4);
        var right=observer(mc,36,4);
        long response=difference(left,right);
        if(response<=100)return false;
        var repeatRight=observer(mc,36,4);
        var repeatLeft=observer(mc,12,4);
        long variation=difference(left,repeatLeft)+difference(right,repeatRight);
        return variation*8<Math.min(response,difference(repeatLeft,repeatRight));
    }

    // Measure whether an independently created renderer starts at frame zero
    // or jumps to the current entity age. An idle loop alone cannot tell us.
    private boolean calibrate(Minecraft mc) throws IOException {
        if(angle==9){
            current=null;
            int age=PROBES[tick];
            short[] fresh=sample(mc,0,4,age);
            ageError+=difference(fresh,frames[4][age]);
            relativeError+=difference(fresh,frames[4][0]);
            if(++tick<PROBES.length)return false;
            ageDriven=ageError<relativeError;
            if(ageDriven)return true;
            angle=10;tick=0;
            sparse=new short[13][][];
        }else{
            if(tick==0){
                current=null;
                sparse[gap]=new short[(MotionCurves.TICKS-1)/gap][];
            }
            // Record infrequent updates without sharing state across cadences.
            short[] actual=sample(mc,0,4,tick*gap);
            if(tick>0)sparse[gap][tick-1]=actual;
            if(++tick>sparse[gap].length){
                tick=0;
                if(++gap==sparse.length)return true;
            }
        }
        return false;
    }
    private byte[][] matchPhases(){
        if(sparse==null)return null;
        byte[][] map=new byte[13][];
        for(int interval=2;interval<map.length;interval++){
            var sequence=sparse[interval];
            map[interval]=new byte[sequence.length];
            for(int i=0;i<sequence.length;i++){
                int expected=(i+1)*interval,closest=expected;
                long error=difference(sequence[i],frames[4][expected]);
                for(int j=0;j<MotionCurves.TICKS && error!=0;j++){
                    long d=difference(sequence[i],frames[4][j]);
                    if(d<error){closest=j;error=d;}
                }
                map[interval][i]=(byte)closest;
            }
        }
        return map;
    }
    private static long difference(short[] a,short[] b) {
        long total=0;
        for(int i=0;i<a.length;i++)total+=Math.abs(a[i]-b[i]);
        return total;
    }
    byte[] encode() throws IOException {
        var data=geometry();
        if(localYaw!=null){
            var base=PoseProfile.read(data);
            if(base.moving() && base.idMotion()==null && base.faces()*9==frames[4][0].length)
                return localYaw.wrap(data);
        }
        if(retention!=null && retention.confirmed() && data.length<=PoseProfile.MAX_BYTES-4)
            return PoseProfile.withInitialAngles(data);
        if(firstStatic!=null && !moving && rotates && !view && !rigid && bodyFrames==null &&
                !Arrays.equals(firstStatic,frames[4][0]))
            return PoseProfile.markUnstable(data,new short[][]{firstStatic,frames[4][0]});
        if(idSamples!=null && ageDriven && rotates && !view && !rigid && !clip && budget==null &&
                localYaw==null && scaleField<0 && state==PoseBundle.NONE)
            return PoseProfile.markUnstable(data,idSamples);
        return scaleField<0?data:PoseProfile.scaled(data,scaleField);
    }
    private byte[] geometry() throws IOException {
        if(bodyFrames!=null){
            byte[] articulated=BodyRotation.encode(bodyFrames);
            if(articulated!=null)return articulated;
        }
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
            byte[] exact=MotionCurves.fixedStatic(fixed,rotates);
            if(exact!=null)return exact;
            byte[] fine=MotionCurves.fineStatic(precise,rotates);
            if(fine!=null)return fine;
            var single=new short[9][1][];
            for(int i=0;i<9;i++)single[i][0]=frames[i][0];
            return MotionCurves.encode(single,rotates,0,0);
        }
        // Infer transition length from a delayed second update, and find
        // repeated trajectory segments without hardcoding any model timings.
        var center=frames[4];
        if(idSamples!=null && ageDriven){
            var motion=IdMotion.infer(center,IDS,idSamples);
            if(motion!=null){
                byte[] base=MotionCurves.encode(frames,rotates,0,0,false,true,null);
                if(base.length<=PoseProfile.MAX_BYTES-13 && PoseProfile.read(base).followsAge())
                    return PoseProfile.withIdMotion(base,motion);
            }
        }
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
        return MotionCurves.encode(frames,rotates,start,period,false,ageDriven,matchPhases());
    }
}
