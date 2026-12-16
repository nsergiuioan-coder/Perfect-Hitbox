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
    final boolean ageDriven;
    private final byte[][] schedule;
    final short[][] paths;
    final short[][] slots;
    final double extent;
    private MotionCurves(int start,int period,int step,int count,short[][] paths,short[][] slots,double extent,boolean ageDriven,byte[][] schedule) {
        this.ageDriven=ageDriven;
        this.schedule=schedule;
        this.start=start;this.period=period;this.step=step;this.count=count;
        this.paths=paths;this.slots=slots;this.extent=extent;
    }
    private record Key(short[] values) {
        public boolean equals(Object obj){return obj instanceof Key k && Arrays.equals(values,k.values);}
        public int hashCode(){return Arrays.hashCode(values);}
    }
    public static final class OutsideBounds extends IOException {
        private OutsideBounds(){super("Extent");}
    }
    public static short[] quantize(Surface s,double width,double height) throws IOException {
        if(s.faceCount()<1 || s.faceCount()>PoseProfile.MAX_FACES || !(width>0 && height>0))throw new IOException("Invalid geometry");
        short[] packed=new short[9*s.faceCount()];
        int i=0;
        for(int p:s.indices())for(int k=0;k<3;k++){
            double a=s.xyz()[3*p+k]/(k==1?height:width);
            if(!Double.isFinite(a))throw new IOException("Invalid coordinate");
            if(Math.abs(a)>8)throw new OutsideBounds();
            packed[i++]=(short)Math.round(a*4095);
        }
        return packed;
    }
    public static byte[] encode(short[][][] frames,boolean rotates,int start,int period) throws IOException {
        return encode(frames,rotates,start,period,false);
    }
    public static byte[] encode(short[][][] frames,boolean rotates,int start,int period,boolean view) throws IOException {
        return encode(frames,rotates,start,period,view,start==12 && period==0,null);
    }
    public static byte[] encode(short[][][] frames,boolean rotates,int start,int period,boolean view,boolean ageDriven,byte[][] schedule) throws IOException {
        boolean moving=frames[0].length>1;
        // Keep full precision whenever possible. A few bits of spatial precision
        // are cheaper to lose than all temporal samples for a complex mesh.
        int[][] trials=moving?new int[][]{{1,0},{2,0},{2,2},{4,0},{4,2},{4,3},{0,0}}:new int[][]{{0,0}};
        for(int[] trial:trials){
            int step=trial[0],shift=trial[1];
            int ticks=step==0?1:1+(TICKS-1)/step;
            int n=frames[0][0].length;
            var dict=new LinkedHashMap<Key,Integer>();
            var slots=new short[ANGLES][n];
            for(int i=0;i<ANGLES;i++)for(int j=0;j<n;j++){
                short[] values=new short[ticks];
                for(int t=0;t<ticks;t++) {
                    int value=frames[i][t*step][j];
                    values[t]=(short)((value+((1<<shift)>>1))>>shift);
                }
                slots[i][j]=(short)(int)dict.computeIfAbsent(new Key(values),key->dict.size());
            }
            if(dict.size()>MAX_CURVES)continue;
            var data=new ByteArrayOutputStream();
            try(var out=new DataOutputStream(new BufferedOutputStream(new DeflaterOutputStream(data)))){
                out.writeInt(0x50485035);
                out.writeBoolean(rotates);
                out.writeBoolean(view && step!=0);
                out.writeShort(n/9);
                out.writeByte(step);out.writeByte(start);out.writeByte(period);
                out.writeShort(dict.size());
                out.writeByte(shift);
                boolean age=ageDriven && !view && step!=0;
                boolean useSchedule=schedule!=null && !age && !view && step!=0;
                out.writeByte(age?1:useSchedule?2:0);
                if(useSchedule){
                    for(int gap=2;gap<=12;gap++){
                        if(schedule[gap].length!=(TICKS-1)/gap)throw new IOException("Wrong phase count");
                        out.write(schedule[gap]);
                    }
                }
                for(Key key:dict.keySet()){
                    int prev=0;
                    for(short value:key.values){out.writeShort(value-prev);prev=value;}
                }
                // Adjacent angle samples often share the whole body. Zeros
                // compress well even when the mesh exceeds the DEFLATE window.
                for(int i=0;i<ANGLES;i++)for(int j=0;j<n;j++)
                    out.writeShort(slots[i][j]-(i==0?0:slots[i-1][j]));
            }
            if(data.size()<=PoseProfile.MAX_BYTES)return data.toByteArray();
        }
        throw new IOException("Excessive trajectory data");
    }
    static MotionCurves read(DataInputStream in,int n,boolean compact) throws IOException {
        int step=in.readUnsignedByte(),start=in.readUnsignedByte(),period=in.readUnsignedByte(),size=in.readUnsignedShort();
        int shift=compact?in.readUnsignedByte():0;
        if(shift>3)throw new IOException("Invalid precision");
        int mode=compact?in.readUnsignedByte():start==12 && period==0?1:0;
        if(mode>2 || (compact && mode!=0 && step==0))throw new IOException("Invalid clock mode");
        byte[][] schedule=null;
        if(mode==2){
            schedule=new byte[13][];
            for(int gap=2;gap<=12;gap++){
                schedule[gap]=new byte[(TICKS-1)/gap];
                in.readFully(schedule[gap]);
                for(byte phase:schedule[gap])if(phase<0 || phase>=TICKS)throw new IOException("Invalid phase");
            }
        }
        if(!(step==0 || step==1 || step==2 || step==4) || start>12 || period>=TICKS ||
                size<1 || size>MAX_CURVES || size>n*9*ANGLES)throw new IOException("Invalid timeline");
        int count=step==0?1:1+(TICKS-1)/step;
        short[][] paths=new short[count][size];
        int bound=0;
        for(int j=0;j<size;j++){
            int value=0;
            for(short[] path:paths){
                value=(short)(value+in.readShort());
                int scaled=value<<shift;
                if(Math.abs(scaled)>8*4095)throw new IOException("Trajectory outside bounds");
                path[j]=(short)scaled;
                bound=Math.max(bound,Math.abs(scaled));
            }
        }
        var slots=new short[ANGLES][9*n];
        for(int i=0;i<ANGLES;i++)for(int j=0;j<slots[i].length;j++){
            int id=compact && i>0?slots[i-1][j]+in.readShort():in.readUnsignedShort();
            if(id<0 || id>=size)throw new IOException("Invalid trajectory index");
            slots[i][j]=(short)id;
        }
        if(in.read()!=-1 || bound==0 || bound>8*4095)throw new IOException("Invalid collision data");
        return new MotionCurves(start,period,step,count,paths,slots,bound/4095.,mode==1,schedule);
    }
    int phase(int elapsed,int firstUpdate) {
        if(step==0 || elapsed<=0)return 0;
        if(schedule!=null && firstUpdate>=2 && firstUpdate<=12 && elapsed<TICKS && elapsed%firstUpdate==0)
            return schedule[firstUpdate][elapsed/firstUpdate-1];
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
