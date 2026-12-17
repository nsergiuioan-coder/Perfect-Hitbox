package perfecthitbox.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.world.entity.Mob;
import perfecthitbox.*;

/** A CPU-only buffer source, private to one renderer invocation. */
public final class ClickGeometry implements MultiBufferSource {
    private static boolean sampling;
    private static ClickGeometry active;
    private static MultiBufferSource.BufferSource global;
    private static Thread owner;
    private void begin(Minecraft mc) {
        global=mc.renderBuffers().bufferSource();
        owner=Thread.currentThread();
        active=this;
    }
    private static void endSample() {
        active=null;global=null;owner=null;sampling=false;
    }
    public static ClickGeometry captureFor(Object source) {
        return global==source && owner==Thread.currentThread()?active:null;
    }
    private final ClickStream stream;
    private final float x,y,z;
    private boolean visual,unsupported;
    private int passes;
    private Sink translucent;
    private Assembler.Batch export;
    private boolean invalid;
    static final class InvalidMesh extends IllegalArgumentException {
        InvalidMesh(){super("Non-finite profile vertices");}
    }

    static Surface captureProfile(Minecraft mc,Mob mob) {
        return captureProfile(mc,mob,false,VisualSession.forMob(mob));
    }

    // A renderer can query the client clock instead of its partial-tick argument.
    // Only the recording thread, while drawing an isolated prototype, may see
    // a fixed clock. Live variants, transition sampling and normal draws keep
    // the actual timer, even when the recorder yields between frames.
    private static volatile Thread recordingThread;
    private static Mob seatedPrototype;
    public static boolean recordingSeat(net.minecraft.world.entity.LivingEntity subject){
        return recordingPrototype() && seatedPrototype==subject;
    }
    public static boolean recordingPrototype(){
        return recordingThread==Thread.currentThread();
    }

    static Surface captureDetached(Minecraft mc,Mob mob,boolean preserveSlots,boolean seated) {
        if(!mc.isSameThread() || sampling || recordingThread!=null || mob.isAddedToLevel())
            throw new IllegalStateException("Expected a detached prototype");
        seatedPrototype=seated?mob:null;
        recordingThread=Thread.currentThread();
        try{return captureProfile(mc,mob,preserveSlots,null);}
        finally{recordingThread=null;seatedPrototype=null;}
    }

    static Surface captureProfile(Minecraft mc,Mob mob,boolean preserveSlots) {
        return captureProfile(mc,mob,preserveSlots,null);
    }

    private static Surface captureProfile(Minecraft mc,Mob mob,boolean preserveSlots,VisualSession session) {
        if(sampling || !mc.isSameThread())throw new IllegalStateException("Renderer unavailable");
        sampling=true;
        try {
            var dispatcher=mc.getEntityRenderDispatcher();
            var renderer=dispatcher.getRenderer(mob);
            var offset=renderer.getRenderOffset(mob,1);
            var stack=new PoseStack();
            stack.translate(offset.x,offset.y,offset.z);
            var buffers=new ClickGeometry(new Ray(new Vec(0,0,0),new Vec(0,0,1),1),1,0,0,0);
            buffers.export=new Assembler.Batch(null,preserveSlots);
            buffers.begin(mc);
            var aligned=session==null?null:new AlignedBuffer(buffers,mob,1,stack.last().pose(),session);
            try{
                renderer.render(mob,mob.getYRot(),1,stack,aligned==null?buffers:aligned,dispatcher.getPackedLightCoords(mob,1));
                if(aligned!=null)aligned.finish();
            }finally{if(aligned!=null)aligned.abort();}
            if(!stack.clear() || buffers.unsupported)throw new IllegalArgumentException("Unsupported model pass");
            if(buffers.invalid)throw new InvalidMesh();
            return buffers.export.finish();
        } finally {endSample();}
    }

    private ClickGeometry(Ray ray,double wall,float x,float y,float z) {
        this(ray,wall,x,y,z,false);
    }

    private ClickGeometry(Ray ray,double wall,float x,float y,float z,boolean retain) {
        this.x=x;this.y=y;this.z=z;
        var eye=ray.origin();
        // Match the rounded model origin and the inverse dispatch translation
        // used by normal frame capture. No view or projection matrix is needed.
        Vec start=new Vec(eye.x()-(eye.x()+x),eye.y()-(eye.y()+y),eye.z()-(eye.z()+z));
        stream=new ClickStream(new Ray(start,ray.unitDirection(),ray.reach()),wall,retain);
    }

    public static boolean sampling() { return sampling; }
    // Glint and base layers are combined with VertexMultiConsumer. Even
    // ignored passes must have distinct delegates or vanilla rejects them.
    private static Sink discardSink(){return new Sink(null,0,0,0);}
    public static MultiBufferSource discard() { return ignored -> discardSink(); }

    static AttackPick.Entry sample(Minecraft mc,Mob mob,Ray ray,double wall) {
        var id=mob.getUUID();
        if (sampling || !mc.isSameThread() || mc.level!=mob.level() || mob.isRemoved())
            return new AttackPick.Entry(id,AttackPick.Source.UNAVAILABLE,null);
        sampling=true;
        try {
            var dispatcher=mc.getEntityRenderDispatcher();
            var renderer=dispatcher.getRenderer(mob);
            var offset=renderer.getRenderOffset(mob,1);
            var eye=ray.origin();
            var stack=new PoseStack();
            stack.translate(mob.getX()-eye.x()+offset.x,mob.getY()-eye.y()+offset.y,mob.getZ()-eye.z()+offset.z);
            var m=stack.last().pose();
            var buffers=new ClickGeometry(ray,wall,m.m30(),m.m31(),m.m32(),mc.getSingleplayerServer()!=null);
            buffers.begin(mc);
            var session=VisualSession.forMob(mob);
            // Use the renderer itself, excluding dispatcher shadows, debug boxes
            // and fire. Never publish this temporary pass as a displayed pose.
            var aligned=session==null?null:new AlignedBuffer(buffers,mob,1,stack.last().pose(),session);
            try{
                renderer.render(mob,mob.getYRot(),1,stack,aligned==null?buffers:aligned,dispatcher.getPackedLightCoords(mob,1));
                if(aligned!=null)aligned.finish();
            }finally{if(aligned!=null)aligned.abort();}
            Hit hit=buffers.stream.hit();
            if (!stack.clear() || buffers.unsupported || buffers.stream.faces()==0)
                return new AttackPick.Entry(id,AttackPick.Source.UNAVAILABLE,null);
            LocalFace face=hit==null?null:buffers.stream.localFace(eye.x()+buffers.x-mob.getX(),
                eye.y()+buffers.y-mob.getY(),eye.z()+buffers.z-mob.getZ());
            return new AttackPick.Entry(id,buffers.visualOnly() ? AttackPick.Source.CLICK_VISUAL : AttackPick.Source.CLICK,hit,face);
        } finally { endSample(); }
    }

    private boolean visualOnly() {
        if (translucent!=null && !RenderPass.acceptProvisional(passes,translucent.baked,
                translucent.raw,translucent.remaining>=0)) return true;
        return visual;
    }

    public MultiBufferSource layer(RenderLayer<?,?> layer) {
        RenderPass kind=Capture.layerKind(layer);
        if(kind==RenderPass.SKIP)return discard();
        MultiBufferSource geometry=type -> buffer(type,kind,false);
        return kind==RenderPass.AMBIGUOUS ? new LayerBuffers(geometry,null) : geometry;
    }

    @Override public VertexConsumer getBuffer(RenderType type) { return buffer(type,RenderPass.BODY,true); }

    private VertexConsumer buffer(RenderType type, RenderPass layer,boolean root) {
        RenderPass kind=RenderPass.classify(type.name,RenderPass.BODY);
        if (kind==RenderPass.SKIP) return discardSink();
        var mode=switch (type.mode()) {
            case QUADS -> Assembler.Mode.QUADS;
            case TRIANGLES -> Assembler.Mode.TRIANGLES;
            default -> null;
        };
        if (mode==null || type.format()!=DefaultVertexFormat.NEW_ENTITY) {
            unsupported=true;
            return discardSink();
        }
        if(export!=null) {
            var target=export.open(mode);
            return new Sink(null,0,0,0) {
                @Override public VertexConsumer addVertex(float x,float y,float z) {
                    // Finish the renderer's own matrix bookkeeping. The entire
                    // sample is discarded if even a single vertex is invalid.
                    if(!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z))invalid=true;
                    if(!invalid)target.accept(x,y,z);
                    return this;
                }
            };
        }
        // Keep unknown body-like passes, but expose the ambiguity to callers.
        Sink sink=new Sink(stream.open(mode),x,y,z);
        if (++passes==1 && RenderPass.provisional(type.name,layer,root,mode==Assembler.Mode.QUADS))
            translucent=sink;
        else if (kind==RenderPass.AMBIGUOUS || layer==RenderPass.AMBIGUOUS) visual=true;
        return sink;
    }

    static class Sink implements VertexConsumer {
        private final ClickStream.Pass pass;
        private final float dx,dy,dz;
        private int remaining=-1;
        private boolean baked,raw;
        Sink(ClickStream.Pass pass,float x,float y,float z) {
            this.pass=pass;dx=x;dy=y;dz=z;
        }
        void begin(int vertices) {
            if (pass==null) return;
            if (remaining>=0) raw=true;
            remaining=vertices;
            baked=true;
        }
        void end() {
            if (remaining>0) raw=true;
            remaining=-1;
        }
        @Override public VertexConsumer addVertex(float x,float y,float z) {
            if (pass!=null) {
                if (remaining>0) remaining--; else raw=true;
                pass.accept(x-dx,y-dy,z-dz);
            }
            return this;
        }
        @Override public void addVertex(float x,float y,float z,int color,float u,float v,
                                         int overlay,int light,float nx,float ny,float nz) {
            addVertex(x,y,z);
        }
        @Override public VertexConsumer setColor(int r,int g,int b,int a) { return this; }
        @Override public VertexConsumer setUv(float u,float v) { return this; }
        @Override public VertexConsumer setUv1(int u,int v) { return this; }
        @Override public VertexConsumer setUv2(int u,int v) { return this; }
        @Override public VertexConsumer setNormal(float x,float y,float z) { return this; }
    }
}
