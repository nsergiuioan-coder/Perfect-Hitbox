package perfecthitbox;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.zip.DataFormatException;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.Inflater;

/** Add a yaw correction only to corners whose local offset keeps a fixed
 * heading while their pivot turns with the body. Samples are taken at the
 * same age and relative head angles, in normalized world coordinates. */
public final class LocalYaw {
    static final int MAGIC=0x50485931;
    private static final int SCALE=4095;
    private final short[] offsets;

    private LocalYaw(short[] offsets){this.offsets=offsets;}
    int cost(){return offsets.length;}

    public static LocalYaw infer(short[] neutral,short[] positive,short[] negative){
        if(neutral==null || positive==null || negative==null || neutral.length!=positive.length ||
            neutral.length!=negative.length || neutral.length==0 || neutral.length%9!=0 ||
            neutral.length>PoseProfile.MAX_FACES*9)return null;
        var offsets=new short[neutral.length/3*2];
        int unstable=0,moved=0;
        for(int i=0,k=0;i<neutral.length;i+=9,k+=6){
            int active=0;
            boolean stable=true;
            for(int j=0;j<3;j++){
                int p=i+3*j;
                // For a corner v and a fixed offset q, world(θ)=Rθ(v-q)+q.
                // Solve (I-Rθ)q=world(θ)-Rθ v separately at +90 and -90.
                int ax=positive[p]+neutral[p+2],az=positive[p+2]-neutral[p];
                int bx=negative[p]-neutral[p+2],bz=negative[p+2]+neutral[p];
                int dx=ax-az-bx-bz,dz=ax+az-bz+bx;
                int x=Math.round((ax-az+bx+bz)*.25f),z=Math.round((ax+az+bz-bx)*.25f);
                long radius=(long)x*x+(long)z*z;
                if(Math.abs(positive[p+1]-neutral[p+1])>4 || Math.abs(negative[p+1]-neutral[p+1])>4 ||
                    (long)dx*dx+(long)dz*dz>24*24 || radius>SCALE*SCALE){
                    stable=false;
                    break;
                }
                if(radius<=40*40)continue;
                offsets[k+2*j]=(short)x;
                offsets[k+2*j+1]=(short)z;
                active++;
            }
            if(stable)moved+=active;
            else{
                // Never distort a triangle based on partial evidence.
                java.util.Arrays.fill(offsets,k,k+6,(short)0);
                unstable++;
            }
        }
        if(moved<3 || unstable*10>neutral.length/9 || unstable*3>moved)return null;
        return new LocalYaw(offsets);
    }

    /** In local space the adjustment is (R(-yaw)-I)q. Even at 180 degrees
     * the displacement in either axis is at most two normalized units. */
    void apply(double[] xyz,double c,double s){
        if(xyz.length!=offsets.length/2*3)throw new IllegalArgumentException("Yaw topology mismatch");
        double dc=(c-1)/SCALE,ds=s/SCALE;
        for(int k=0,p=0;k<offsets.length;k+=2,p+=3){
            int x=offsets[k],z=offsets[k+1];
            if(x==0 && z==0)continue;
            xyz[p]+=dc*x+ds*z;
            xyz[p+2]+=dc*z-ds*x;
        }
    }

    public byte[] wrap(byte[] profile)throws IOException{
        var raw=ByteBuffer.allocate(2*offsets.length);
        for(short offset:offsets)raw.putShort(offset);
        var packed=new ByteArrayOutputStream();
        try(var out=new DeflaterOutputStream(packed)){out.write(raw.array());}
        int size=packed.size();
        if(profile.length>PoseProfile.MAX_BYTES-6-size)return profile;
        return ByteBuffer.allocate(6+size+profile.length).putInt(MAGIC).putShort((short)size)
            .put(packed.toByteArray()).put(profile).array();
    }

    static LocalYaw read(byte[] wire,int size,int faces)throws IOException{
        if(faces<1 || faces>PoseProfile.MAX_FACES || size<1 || size>=wire.length-6 ||
            wire.length>PoseProfile.MAX_BYTES)throw new IOException("Invalid yaw envelope");
        var header=ByteBuffer.wrap(wire);
        if(header.getInt()!=MAGIC || Short.toUnsignedInt(header.getShort())!=size)
            throw new IOException("Invalid yaw header");
        // One spare byte detects overflow without inflating arbitrary data.
        byte[] raw=new byte[12*faces+1];
        var in=new Inflater();
        try{
            in.setInput(wire,6,size);
            int n=in.inflate(raw);
            if(n!=raw.length-1 || !in.finished() || in.getRemaining()!=0)
                throw new IOException("Invalid yaw length");
        }catch(DataFormatException malformed){
            throw new IOException("Corrupt yaw data",malformed);
        }finally{in.end();}
        var values=ByteBuffer.wrap(raw);
        short[] offsets=new short[6*faces];
        boolean any=false;
        for(int k=0;k<offsets.length;k+=2){
            int x=offsets[k]=values.getShort(),z=offsets[k+1]=values.getShort();
            if((long)x*x+(long)z*z>SCALE*SCALE)throw new IOException("Yaw offset outside bounds");
            if(x!=0 || z!=0)any=true;
        }
        if(!any)throw new IOException("Empty yaw correction");
        return new LocalYaw(offsets);
    }
}
