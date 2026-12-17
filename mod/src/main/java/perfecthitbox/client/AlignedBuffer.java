package perfecthitbox.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelPart;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import java.util.Objects;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import org.joml.Matrix4f;
import perfecthitbox.PoseProfile;
import perfecthitbox.RenderPass;
import perfecthitbox.Surface;
import perfecthitbox.Vec;
import perfecthitbox.VisualAlignment;

/** Buffer a body before changing positions and normals. A settling model may
 * use multiple textures in a contiguous body draw. Keep those draw boundaries
 * even though registration needs their combined ordered vertices. */
public final class AlignedBuffer implements MultiBufferSource,Runnable {
    private Runnable publish;

    public Runnable publishing(Runnable next){publish=next;return this;}

    @Override public void run(){
        Runnable next=publish;
        publish=null;
        finish();
        if(next!=null)next.run();
    }
    private final MultiBufferSource delegate;
    private final VisualSession session;
    private final float partial,ox,oy,oz;
    private final double yaw;
    private Pass pass;
    private RenderType selected;
    private boolean closed;
    private double[] firstBody;
    private VisualAlignment.Frame firstFrame;
    private boolean copied;

    public AlignedBuffer(MultiBufferSource delegate,Mob mob,float partial,Matrix4f pose,VisualSession session){
        this.delegate=delegate;
        this.session=session;
        this.partial=partial;
        ox=pose.m30();oy=pose.m31();oz=pose.m32();
        yaw=Mth.rotLerp(partial,mob.yBodyRotO,mob.yBodyRot);
        closed=session==null || !Double.isFinite(yaw+ox+oy+oz) || !(partial>=0 && partial<=1);
    }

    @Override public VertexConsumer getBuffer(RenderType type){
        return buffer(delegate,type,false);
    }

    private VertexConsumer buffer(MultiBufferSource target,RenderType type,boolean layer){
        if(pass!=null && type==selected)return pass.consumer();
        var kind=RenderPass.classify(type.name,RenderPass.BODY);
        boolean material=!closed && !layer && target==delegate && session.segmented() &&
                kind==RenderPass.BODY && type.mode()==VertexFormat.Mode.QUADS &&
                type.format()==DefaultVertexFormat.NEW_ENTITY;
        if(pass!=null){
            if(material && pass.extend(type)){
                selected=type;
                return pass.consumer();
            }
            finish();
        }
        var original=target.getBuffer(type);
        boolean repeat=firstBody!=null && !copied;
        if((closed || layer) && !repeat || type.mode()!=VertexFormat.Mode.QUADS ||
                type.format()!=DefaultVertexFormat.NEW_ENTITY || kind==RenderPass.SKIP && !(repeat && session.dynamic()) ||
                kind!=RenderPass.BODY && !repeat && !session.repeatedBody() && !session.dynamic())return original;
        selected=type;
        pass=new Pass(original);
        if(material && !closed)pass.start(type);
        return pass.consumer();
    }

    public MultiBufferSource layer(RenderLayer<?,?> layer){
        if(pass!=null)finish();
        MultiBufferSource target=delegate instanceof ClickGeometry click?click.layer(layer):
                delegate instanceof Capture capture?capture.layer(layer):
                delegate instanceof DebugMesh debug?debug.layer(layer):delegate;
        if(firstBody==null || copied || !session.dynamic() && Capture.layerKind(layer)==RenderPass.SKIP)return target;
        MultiBufferSource next=type->buffer(target,type,true);
        return target instanceof LayerBuffers item?new LayerBuffers(next,item.heldItem()):next;
    }

    public void finish(){
        closed=true;
        var pending=pass;
        pass=null;
        if(pending!=null)pending.flush(true);
    }

    // Abnormal renderer termination must release a borrowed stack without
    // emitting partial geometry or publishing a partially calibrated pose.
    public void abort(){
        publish=null;
        closed=true;
        var failed=pass;
        pass=null;
        if(failed==null)return;
        failed.data=null;
        var batch=failed.pending;
        failed.pending=null;
        if(batch!=null)batch.abort();
    }

    // Only primitive storage is recycled. A nested render gets its own array.
    private static final int CAP=2*PoseProfile.MAX_FACES;
    private static final int STRIDE=18,FLAGS=16,ORDER=17,ALL=31,PACKED=-1;
    private static final ThreadLocal<int[]> SPARE=new ThreadLocal<>();
    private static final int[] EMPTY=new int[0];

    public interface Deferred {
        void body(ModelPart root);
        boolean placed(ModelPart part,PoseStack parent);
        boolean pushed(ModelPart part,PoseStack stack);
        PoseStack.Pose part(ModelPart part,PoseStack.Pose pose);
        VertexConsumer stream();
        boolean defer(ModelPart.Cube cube,Preload.Shape shape,PoseStack.Pose pose,int light,int overlay,int color);
    }

    private final class Pass implements VertexConsumer,Deferred {
        private VertexConsumer out;
        private static final int MAX_MATERIALS=16;
        private Material[] materials;
        private int materialCount;
        private Material active;
        private boolean resumed;
        private int[] logical;
        private int[] data=EMPTY;
        private int count;
        private AlignedCubes pending;
        private ModelPart root;

        @Override public void body(ModelPart root){
            if(count==0 && data!=null && pending==null)this.root=root;
        }

        @Override public boolean placed(ModelPart part,PoseStack parent){
            return pending!=null && pending.fast && pending.placed(part,parent);
        }

        @Override public boolean pushed(ModelPart part,PoseStack stack){
            return pending!=null && pending.fast && pending.pushed(part,stack);
        }

        @Override public PoseStack.Pose part(ModelPart part,PoseStack.Pose pose){
            if(pending==null){
                if(root==null || data!=EMPTY || session.repeatedBody() || session.dynamic() || part.isEmpty())return pose;
                var batch=session.cubes();
                if(!batch.begin())return pose;
                pending=batch;
                pending.root=root;
                pending.fast=pending.direct(session,part,pose,yaw,partial,ox,oy,oz);
            }
            return pending.fast?pending.part(part,pose):pose;
        }

        @Override public VertexConsumer stream(){
            return pending!=null && pending.fast?out:this;
        }

        @Override public boolean defer(ModelPart.Cube cube,Preload.Shape shape,PoseStack.Pose pose,int light,int overlay,int color){
            if(data==null || count!=0 || session.repeatedBody() || session.dynamic())return false;
            if(pending==null){
                var batch=session.cubes();
                if(!batch.begin())return false;
                pending=batch;
                pending.root=root;
            }
            if(!pending.fast && pending.add(cube,shape,pose,light,overlay,color))return true;
            flush(false);
            return false;
        }

        Pass(VertexConsumer out){
            this.out=out;
        }

        // Dynamic profiles never use Deferred's cube batch. Each consumer
        // retains its own material, so a stale consumer cannot accidentally
        // write geometry under a subsequently requested texture.
        private final class Material implements VertexConsumer {
            final RenderType type;
            final int start;
            int replayStart;
            Material owner=this;
            Material(RenderType type){
                this.type=type;
                this.start=replayStart=count;
            }
            private VertexConsumer target(){
                if(data!=null){
                    var last=materials[materialCount-1];
                    if(this==last.owner)return Pass.this;
                    // Some renderers request A / B / A, then resume writing
                    // to the original A sink. Assembler orders vertices by
                    // sink creation, so the continuation belongs to A1.
                    if(last.start==count && type==last.type && owner==this){
                        last.owner=this;
                        resumed=true;
                        return Pass.this;
                    }
                }
                // Out-of-order writes cancel registration. Replay intact data
                // before reacquiring the exact material for the stale sink.
                if(data!=null)flush(false);
                if(active!=this){
                    out=delegate.getBuffer(type);
                    active=this;
                }
                return out;
            }
            @Override public VertexConsumer addVertex(float x,float y,float z){
                target().addVertex(x,y,z);return this;
            }
            @Override public void addVertex(float x,float y,float z,int color,float u,float v,
                                            int overlay,int light,float nx,float ny,float nz){
                target().addVertex(x,y,z,color,u,v,overlay,light,nx,ny,nz);
            }
            @Override public VertexConsumer setColor(int r,int g,int b,int a){
                target().setColor(r,g,b,a);return this;
            }
            @Override public VertexConsumer setUv(float u,float v){
                target().setUv(u,v);return this;
            }
            @Override public VertexConsumer setUv1(int u,int v){
                target().setUv1(u,v);return this;
            }
            @Override public VertexConsumer setUv2(int u,int v){
                target().setUv2(u,v);return this;
            }
            @Override public VertexConsumer setNormal(float x,float y,float z){
                target().setNormal(x,y,z);return this;
            }
            @Override public VertexConsumer misc(VertexFormatElement element,int... values){
                target().misc(element,values);return this;
            }
        }

        private void start(RenderType type){
            materials=new Material[MAX_MATERIALS];
            materials[materialCount++]=active=new Material(type);
        }

        private VertexConsumer consumer(){
            return materials==null?this:materials[materialCount-1];
        }

        private boolean extend(RenderType type){
            if(materials==null || data==null)return false;
            if(materialCount==MAX_MATERIALS || (count&3)!=0){
                flush(false);
                return false;
            }
            // Do not request the next underlying consumer yet. Minecraft
            // may close the previous buffer as soon as its type changes.
            materials[materialCount++]=new Material(type);
            return true;
        }

        private void orderMaterials(){
            if(!resumed || count==0)return;
            logical=new int[count];
            int pos=0;
            for(int i=0;i<materialCount;i++){
                var sink=materials[i];
                sink.replayStart=pos;
                for(int j=i;j<materialCount;j++){
                    var segment=materials[j];
                    if(segment.owner!=sink)continue;
                    int end=j+1<materialCount?materials[j+1].start:count;
                    for(int k=segment.start;k<end;k++)logical[pos++]=k;
                }
            }
        }

        private int offset(int j){return (logical==null?j:logical[j])*STRIDE;}

        private int begin(float x,float y,float z){
            if(pending!=null)flush(false);
            if(data==null)return -1;
            if(data==EMPTY){
                data=SPARE.get();
                if(data==null)data=new int[CAP*STRIDE];
                else SPARE.remove();
            }
            // A previous dynamic pass can leave a larger array in SPARE.
            if(count==CAP && !session.dynamic()){flush(false);return -1;}
            if(count==data.length/STRIDE){
                // Flat model pieces may emit four collapsed quads in addition
                // to both visible sides. Bound the raw stream independently.
                if(!session.dynamic() || count>=4*CAP){flush(false);return -1;}
                data=java.util.Arrays.copyOf(data,data.length*2);
            }
            int i=count++*STRIDE;
            put(i,x);put(i+1,y);put(i+2,z);
            data[i+FLAGS]=data[i+ORDER]=0;
            return i;
        }
        private void put(int i,float v){data[i]=Float.floatToRawIntBits(v);}
        private float get(int i){return Float.intBitsToFloat(data[i]);}

        @Override public VertexConsumer addVertex(float x,float y,float z){
            if(begin(x,y,z)<0)out.addVertex(x,y,z);
            return this;
        }
        @Override public void addVertex(float x,float y,float z,int color,float u,float v,
                                       int overlay,int light,float nx,float ny,float nz){
            int i=begin(x,y,z);
            if(i<0){out.addVertex(x,y,z,color,u,v,overlay,light,nx,ny,nz);return;}
            put(i+3,nx);put(i+4,ny);put(i+5,nz);
            put(i+6,u);put(i+7,v);
            data[i+8]=color;data[i+12]=overlay;data[i+14]=light;
            data[i+FLAGS]=PACKED;
        }

        // Preserve the exact order of chained attribute writes on replay.
        private int attribute(int opcode){
            if(data==null)return -1;
            int i=(count-1)*STRIDE,bit=1<<(opcode-1);
            if(i<0 || (data[i+FLAGS]&bit)!=0){flush(false);return -1;}
            data[i+FLAGS]|=bit;
            int order=data[i+ORDER];
            data[i+ORDER]=order | (opcode<<(3*(Integer.bitCount(data[i+FLAGS])-1)));
            return i;
        }
        @Override public VertexConsumer setColor(int r,int g,int b,int a){
            int i=attribute(1);
            if(i<0)out.setColor(r,g,b,a);
            else{data[i+8]=r;data[i+9]=g;data[i+10]=b;data[i+11]=a;}
            return this;
        }
        @Override public VertexConsumer setUv(float u,float v){
            int i=attribute(2);
            if(i<0)out.setUv(u,v);
            else{put(i+6,u);put(i+7,v);}
            return this;
        }
        @Override public VertexConsumer setUv1(int u,int v){
            int i=attribute(3);
            if(i<0)out.setUv1(u,v);
            else{data[i+12]=u;data[i+13]=v;}
            return this;
        }
        @Override public VertexConsumer setUv2(int u,int v){
            int i=attribute(4);
            if(i<0)out.setUv2(u,v);
            else{data[i+14]=u;data[i+15]=v;}
            return this;
        }
        @Override public VertexConsumer setNormal(float x,float y,float z){
            int i=attribute(5);
            if(i<0)out.setNormal(x,y,z);
            else{put(i+3,x);put(i+4,y);put(i+5,z);}
            return this;
        }
        @Override public VertexConsumer misc(VertexFormatElement element,int... values){
            flush(false);
            out.misc(element,values);
            return this;
        }

        private float[] adjusted(){
            if(count==0 || count%4!=0)return null;
            double angle=Math.toRadians(yaw),c=Math.cos(angle),s=Math.sin(angle);
            var xyz=new double[count*3];
            var indices=new int[count/4*6];
            for(int j=0;j<count;j++){
                int i=offset(j),flags=data[i+FLAGS];
                if(flags!=PACKED && flags!=ALL && !(flags==0 && delegate instanceof ClickGeometry))return null;
                double x=(double)get(i)-ox,y=(double)get(i+1)-oy,z=(double)get(i+2)-oz;
                if(!Double.isFinite(x+y+z))return null;
                xyz[3*j]=c*x+s*z;xyz[3*j+1]=y;xyz[3*j+2]=c*z-s*x;
                if((j&3)==0){
                    int q=j/4*6;
                    indices[q]=indices[q+3]=j;
                    indices[q+1]=j+1;
                    indices[q+2]=indices[q+4]=j+2;
                    indices[q+5]=j+3;
                }
            }
            VisualAlignment.Frame frame;
            if(firstBody!=null){
                // Replay the same correction only on an identical ordered
                // draw. Additional equipment and effects are never enrolled.
                if(copied || !java.util.Arrays.equals(xyz,firstBody))return null;
                copied=true;
                frame=firstFrame;
            }else{
                int[] mapping=null;
                if((session.repeatedBody() || session.dynamic()) && !session.accepts(indices.length)){
                    // Match Assembler's ordered triangle stream. Never drop a
                    // nonzero face to make a foreign model fit the profile.
                    mapping=new int[indices.length];
                    int size=0;
                    for(int i=0;i<indices.length;i+=3){
                        boolean empty=perfecthitbox.Assembler.collapsed(xyz,indices[i],indices[i+1],indices[i+2]);
                        for(int k=i;k<i+3;k++){
                            mapping[k]=empty?-1:size;
                            if(!empty)indices[size++]=indices[k];
                        }
                    }
                    if(!session.accepts(size))return null;
                    indices=java.util.Arrays.copyOf(indices,size);
                }
                double[] compact=xyz;
                if(mapping!=null && session.dynamic()){
                    compact=new double[3*indices.length];
                    for(int i=0;i<indices.length;i++){
                        System.arraycopy(xyz,3*indices[i],compact,3*i,3);
                        indices[i]=i;
                    }
                }
                frame=session.frame(new Surface(compact,indices),yaw,partial);
                if(frame!=null && mapping!=null)frame=frame.expand(mapping);
            }
            if(frame==null)return null;
            float[] result=null;
            for(int j=0;j<count;j++){
                int q=j/4*6,k=j&3;
                var correction=frame.transform(q+(k==3?5:k));
                if(k==0 && !Objects.equals(correction,frame.transform(q+3)) ||
                   k==2 && !Objects.equals(correction,frame.transform(q+4)))return null;
                if(correction==null)continue;
                if(result==null)result=new float[count*6];
                int i=offset(j),a=j*6;
                var v=correction.point(new Vec(xyz[3*j],xyz[3*j+1],xyz[3*j+2]));
                result[a]=(float)(ox+c*v.x()-s*v.z());
                result[a+1]=(float)(oy+v.y());
                result[a+2]=(float)(oz+s*v.x()+c*v.z());
                if(data[i+FLAGS]!=0){
                    double x=get(i+3),y=get(i+4),z=get(i+5);
                    var n=correction.normal(new Vec(c*x+s*z,y,c*z-s*x));
                    result[a+3]=(float)(c*n.x()-s*n.z());
                    result[a+4]=(float)n.y();
                    result[a+5]=(float)(s*n.x()+c*n.z());
                }
                for(int l=0;l<6;l++)if(!Float.isFinite(result[a+l]))return null;
            }
            if(result!=null){
                if(firstBody==null && (session.repeatedBody() || session.dynamic())){
                    firstBody=xyz;
                    firstFrame=frame;
                }
                // Identity slots keep the renderer's original float bits.
                for(int j=0;j<count;j++)if(frame.transform(j/4*6+((j&3)==3?5:j&3))==null)
                    for(int l=0;l<6;l++)result[j*6+l]=get(offset(j)+l);
            }
            return result;
        }

        private void flush(boolean align){
            if(data==null)return;
            float[] result=null;
            orderMaterials();
            if(align)try{result=adjusted();}
            catch(RuntimeException | LinkageError unsupported){/* Restore unmodified positions. */}
            try{
                if(pending!=null){
                    var batch=pending;
                    pending=null;
                    batch.finish(out,align?session:null,ox,oy,oz,yaw,partial);
                    return;
                }
                int next=1;
                for(int j=0;j<=count;j++){
                    // Preserve empty segments as well as A/B/A switches.
                    while(next<materialCount && materials[next].replayStart==j){
                        active=materials[next++];
                        out=delegate.getBuffer(active.type);
                    }
                    if(j==count)break;
                    int i=offset(j);
                    if(result!=null)for(int l=0;l<6;l++)put(i+l,result[j*6+l]);
                    if(data[i+FLAGS]==PACKED){
                        out.addVertex(get(i),get(i+1),get(i+2),data[i+8],get(i+6),get(i+7),
                            data[i+12],data[i+14],get(i+3),get(i+4),get(i+5));
                        continue;
                    }
                    out.addVertex(get(i),get(i+1),get(i+2));
                    for(int order=data[i+ORDER];order!=0;order>>>=3)switch(order&7){
                        case 1->out.setColor(data[i+8],data[i+9],data[i+10],data[i+11]);
                        case 2->out.setUv(get(i+6),get(i+7));
                        case 3->out.setUv1(data[i+12],data[i+13]);
                        case 4->out.setUv2(data[i+14],data[i+15]);
                        case 5->out.setNormal(get(i+3),get(i+4),get(i+5));
                    }
                }
            }finally{
                if(data!=EMPTY && SPARE.get()==null)SPARE.set(data);
                data=null;
            }
        }
    }
}
