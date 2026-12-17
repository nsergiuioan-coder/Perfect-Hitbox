package perfecthitbox;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/** A periodic, body-local surface. Nine equally spaced yaw samples resolve
 * the first four harmonics of articulated rotations without a wrap seam. */
public final class BodyRotation {
    static final int FORMAT=0x50484231;
    public static final int COUNT=27;
    private static final int MAX_TRACKS=2048;
    private final int[] slots;
    private final short[][] paths;
    private BodyRotation(int[] slots,short[][] paths){this.slots=slots;this.paths=paths;}
    int size(){return slots.length;}
    int cost(){return slots.length+paths.length*COUNT;}
    private record Key(short[] values) {
        public boolean equals(Object obj){return obj instanceof Key k && Arrays.equals(values,k.values);}
        public int hashCode(){return Arrays.hashCode(values);}
    }
    public static byte[] encode(short[][] frames) throws IOException {
        if(frames.length!=COUNT || frames[0].length%9!=0 || frames[0].length<9 ||
                frames[0].length>PoseProfile.MAX_FACES*9)throw new IOException("Invalid body samples");
        for(var frame:frames)if(frame.length!=frames[0].length)throw new IOException("Topology changed");
        for(int shift=0;shift<=3;shift++){
            int[] slots=new int[frames[0].length];
            Map<Key,Integer> dict=new LinkedHashMap<>();
            for(int j=0;j<slots.length;j++){
                short[] track=new short[COUNT];
                for(int i=0;i<COUNT;i++){
                    int v=frames[i][j];
                    if(Math.abs(v)>32760)throw new IOException("Body sample outside bounds");
                    track[i]=(short)((v+((1<<shift)>>1))>>shift);
                }
                slots[j]=dict.computeIfAbsent(new Key(track),k->dict.size());
            }
            if(dict.size()>MAX_TRACKS)continue;
            var bytes=new ByteArrayOutputStream();
            try(var out=new DataOutputStream(new DeflaterOutputStream(bytes))){
                out.writeInt(FORMAT);out.writeShort(slots.length/9);out.writeShort(dict.size());out.writeByte(shift);
                for(int s:slots)out.writeShort(s);
                for(var key:dict.keySet()){
                    short[] t=key.values;
                    for(int i=0;i<COUNT;i++)out.writeShort(i<9?t[i]:t[i]-t[i-9]);
                }
            }
            if(bytes.size()<=PoseProfile.MAX_BYTES-5)return bytes.toByteArray();
        }
        return null;
    }
    static BodyRotation read(DataInputStream in)throws IOException{
        int faces=in.readUnsignedShort(),count=in.readUnsignedShort(),shift=in.readUnsignedByte();
        if(faces<1 || faces>PoseProfile.MAX_FACES || count<1 || count>Math.min(faces*9,MAX_TRACKS) || shift>3)
            throw new IOException("Invalid body profile");
        int[] slots=new int[faces*9];
        for(int j=0;j<slots.length;j++)if((slots[j]=in.readUnsignedShort())>=count)throw new IOException("Body track");
        short[][] paths=new short[count][COUNT];
        for(short[] path:paths)for(int i=0;i<COUNT;i++){
            int v=(short)(in.readShort()+(i<9?0:path[i-9]>>shift))<<shift;
            if(Math.abs(v)>32760)throw new IOException("Out of range body track");
            path[i]=(short)v;
        }
        if(in.read()!=-1)throw new IOException("Trailing body profile data");
        return new BodyRotation(slots,paths);
    }
    Surface surface(double yaw,double[] pitch,int[] indices){
        double[] weights=new double[COUNT];
        for(int i=0;i<9;i++){
            double angle=Math.toRadians(yaw%360-40*i);
            double sum=1;
            for(int k=1;k<=4;k++)sum+=2*Math.cos(k*angle);
            for(int j=0;j<3;j++)weights[j*9+i]=sum*pitch[j]/(9*4095.);
        }
        double[] values=new double[paths.length];
        for(int i=0;i<values.length;i++){
            double x=0;
            for(int j=0;j<COUNT;j++)x+=weights[j]*paths[i][j];
            if(Math.abs(x)>8.00001)return null;
            values[i]=x;
        }
        double[] xyz=new double[slots.length];
        for(int i=0;i<xyz.length;i++)xyz[i]=values[slots[i]];
        return new Surface(xyz,indices);
    }
}
