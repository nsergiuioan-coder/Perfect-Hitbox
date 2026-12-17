package perfecthitbox.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexMultiConsumer;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import perfecthitbox.PerfectHitbox;
import perfecthitbox.RenderPass;
import perfecthitbox.SurfaceSections;
import org.joml.Matrix4f;

/** Only replace the native F3+B drawing after a valid set of sections has
 * been produced. No extra renderer invocation, ray, attack or packet. */
public final class DebugMesh implements MultiBufferSource,SurfaceSections.Segment {
    private static boolean enabled;
    private static Entity current,ready;
    private static int count;
    private static int remaining;
    private static float[] lines=new float[6*512];
    private final MultiBufferSource delegate;
    private int used;
    private boolean invalid;
    private final float ox,oy,oz,spacing;
    private DebugMesh(MultiBufferSource delegate,Entity entity,Matrix4f pose){
        this.delegate=delegate;
        ox=pose.m30();oy=pose.m31();oz=pose.m32();
        float size=Math.max(entity.getBbWidth(),entity.getBbHeight());
        float dist=(float)Math.sqrt(ox*ox+oy*oy+oz*oz);
        spacing=Math.max(.025f,Math.max(size/11f,dist*.021f));
    }

    static void beginFrame(){
        current=ready=null;
        remaining=65536;
        var mc=Minecraft.getInstance();
        enabled=mc.level!=null && mc.player!=null && mc.getEntityRenderDispatcher().shouldRenderHitBoxes()
            && !mc.showOnlyReducedInfo() && mc.getConnection()!=null
            && (mc.hasSingleplayerServer() || mc.getConnection().hasChannel(PerfectHitbox.Combat.TYPE));
    }
    public static boolean enabled(){return enabled;}
    static void enter(Entity entity){if(enabled){current=entity;ready=null;}}
    static void leave(){current=ready=null;}
    public static DebugMesh open(Entity entity,MultiBufferSource buffers,Matrix4f pose){
        if(!enabled || current!=entity || remaining==0 || !(entity instanceof Mob)
                || entity.isInvisible() || Capture.tracking())return null;
        var mc=Minecraft.getInstance();
        if(mc.player==null || !AttackPick.eligible(entity,mc.getCameraEntity(),mc.player))return null;
        current=null;
        return new DebugMesh(buffers,entity,pose);
    }
    public MultiBufferSource layer(RenderLayer<?,?> layer){
        return switch(Capture.layerKind(layer)){
            case SKIP -> delegate;
            case BODY -> this;
            case AMBIGUOUS -> new LayerBuffers(this,delegate);
        };
    }
    @Override public VertexConsumer getBuffer(RenderType type){
        var original=delegate.getBuffer(type);
        if(invalid || RenderPass.classify(type.name,RenderPass.BODY)==RenderPass.SKIP)return original;
        int n=switch(type.mode()){case QUADS->4;case TRIANGLES->3;default->0;};
        if(n==0 || type.format()!=DefaultVertexFormat.NEW_ENTITY){invalid=true;return original;}
        // The vertices already contain the renderer's model and camera translations.
        var tap=new ClickGeometry.Sink(null,0,0,0){
            int count;
            final float[] corners=new float[3*n];
            @Override public VertexConsumer addVertex(float x,float y,float z){
                if(invalid)return this;
                if(!Float.isFinite(x+y+z)){invalid=true;return this;}
                corners[3*count]=x-ox;corners[3*count+1]=y-oy;corners[3*count+2]=z-oz;
                if(++count==n){
                    if(!SurfaceSections.trace(corners,n,spacing,DebugMesh.this))invalid=true;
                    count=0;
                }
                return this;
            }
        };
        return VertexMultiConsumer.create(original,tap);
    }
    @Override public boolean emit(float a,float b,float c,float x,float y,float z){
        if(used>=remaining*6)return false;
        if(used==lines.length)lines=Arrays.copyOf(lines,lines.length*2);
        lines[used++]=a+ox;lines[used++]=b+oy;lines[used++]=c+oz;
        lines[used++]=x+ox;lines[used++]=y+oy;lines[used++]=z+oz;
        return true;
    }
    public void finish(Entity entity){
        if(invalid || used==0)return;
        ready=entity;
        count=used;
    }
    public static boolean draw(Entity entity,VertexConsumer out){
        if(ready!=entity)return false;
        ready=null;
        remaining-=count/6;
        for(int i=0;i<count;i+=6){
            float dx=lines[i+3]-lines[i],dy=lines[i+4]-lines[i+1],dz=lines[i+5]-lines[i+2];
            float length=(float)Math.sqrt(dx*dx+dy*dy+dz*dz);
            if(!(length>1e-6f) || !Float.isFinite(length))continue;
            for(int j=i;j<=i+3;j+=3){
                // Small depth bias against surface flicker. Retain normal depth testing.
                out.addVertex(lines[j]*.9995f,lines[j+1]*.9995f,lines[j+2]*.9995f)
                    .setColor(104,255,216,255).setNormal(dx/length,dy/length,dz/length);
            }
        }
        return true;
    }
}
