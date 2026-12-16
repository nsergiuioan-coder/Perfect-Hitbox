package perfecthitbox;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/** Scalar trajectories shared by identical corners across triangles, bones and
 * angles. This avoids resending a complete pose for every animation tick. */
public final class MotionCurves {
    public static final int TICKS=49;
    static final int ANGLES=9;
    static final int MAX_CURVES=8192;
    final int start,period,step,count;
    final short[][] paths;
    final short[][] slots;
    final double extent;
    private MotionCurves(int start,int period,int step,int count,short[][] paths,short[][] slots,double extent) {
        this.start=start;this.period=period;this.step=step;this.count=count;
        this.paths=paths;this.slots=slots;this.extent=extent;
    }
    private record Key(short[] values) {
        public boolean equals(Object obj){return obj instanceof Key k && Arrays.equals(values,k.values);}
        public int hashCode(){return Arrays.hashCode(values);}
    }
    public static short[] quantize(Surface s,double width,double height) throws IOException {
        if(s.faceCount()<1 || s.faceCount()>PoseProfile.MAX_FACES || !(width>0 && height>0))throw new IOException("Invalid geometry");
        short[] packed=new short[9*s.faceCount()];
        int i=0;
        for(int p:s.indices())for(int k=0;k<3;k++){
            double a=s.xyz()[3*p+k]/(k==1?height:width);
            if(!(Math.abs(a)<=8))throw new IOException("Extent");
            packed[i++]=(short)Math.round(a*4095);
        }
        return packed;
    }
    public static byte[] encode(short[][][] frames,boolean rotates,int start,int period) throws IOException {
        return encode(frames,rotates,start,period,false);
    }
    public static byte[] encode(short[][][] frames,boolean rotates,int start,int period,boolean view) throws IOException {
        boolean moving=frames[0].length>1;
        for(int step: moving?new int[]{1,2,4,0}:new int[]{0}){
            int ticks=step==0?1:1+(TICKS-1)/step;
            int n=frames[0][0].length;
            var dict=new LinkedHashMap<Key,Integer>();
            var slots=new short[ANGLES][n];
            for(int i=0;i<ANGLES;i++)for(int j=0;j<n;j++){
                short[] values=new short[ticks];
                for(int t=0;t<ticks;t++)values[t]=frames[i][t*step][j];
                slots[i][j]=(short)(int)dict.computeIfAbsent(new Key(values),key->dict.size());
            }
            if(dict.size()>MAX_CURVES)continue;
            var data=new ByteArrayOutputStream();
            try(var out=new DataOutputStream(new BufferedOutputStream(new DeflaterOutputStream(data)))){
                out.writeInt(0x50485034);
                out.writeBoolean(rotates);
                out.writeBoolean(view && step!=0);
                out.writeShort(n/9);
                out.writeByte(step);out.writeByte(start);out.writeByte(period);
                out.writeShort(dict.size());
                for(Key key:dict.keySet()){
                    int prev=0;
                    for(short value:key.values){out.writeShort(value-prev);prev=value;}
                }
                for(short[] row:slots)for(short id:row)out.writeShort(id);
            }
            if(data.size()<=PoseProfile.MAX_BYTES)return data.toByteArray();
        }
        throw new IOException("Excessive trajectory data");
    }
    static MotionCurves read(DataInputStream in,int n) throws IOException {
        int step=in.readUnsignedByte(),start=in.readUnsignedByte(),period=in.readUnsignedByte(),size=in.readUnsignedShort();
        if(!(step==0 || step==1 || step==2 || step==4) || start>12 || period>=TICKS ||
                size<1 || size>MAX_CURVES || size>n*9*ANGLES)throw new IOException("Invalid timeline");
        int count=step==0?1:1+(TICKS-1)/step;
        short[][] paths=new short[count][size];
        int bound=0;
        for(int j=0;j<size;j++){
            short value=0;
            for(short[] path:paths){
                value+=in.readShort();
                path[j]=value;
                bound=Math.max(bound,Math.abs((int)value));
            }
        }
        var slots=new short[ANGLES][9*n];
        for(short[] row:slots)for(int j=0;j<row.length;j++){
            int id=in.readUnsignedShort();
            if(id>=size)throw new IOException("Invalid trajectory index");
            row[j]=(short)id;
        }
        if(in.read()!=-1 || bound==0 || bound>8*4095)throw new IOException("Invalid collision data");
        return new MotionCurves(start,period,step,count,paths,slots,bound/4095.);
    }
    int phase(int elapsed,int firstUpdate) {
        if(step==0 || elapsed<=0)return 0;
        int delay=Math.max(0,firstUpdate-start);
        int tick=Math.max(0,elapsed-delay);
        if(period>0 && tick>=start+period){
            int cycle=period;
            if(firstUpdate>1 && firstUpdate<=12)cycle=((period+firstUpdate-1)/firstUpdate)*firstUpdate;
            tick=start+(tick-start)%cycle;
            if(tick>=start+period)tick=start;
        }
        return Math.min(tick,TICKS-1);
    }
    int cost(){return paths.length*paths[0].length+slots.length*slots[0].length;}
}
