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
    final double scale;
    private final byte[][] schedule;
    final short[][] paths;
    final short[][] slots;
    final double extent;
    final int[] staticValues;
    private final int retainedSlots;
    MotionCurves(int start,int period,int step,int count,short[][] paths,short[][] slots,int bound,double scale,boolean ageDriven,byte[][] schedule) {
        this(start,period,step,count,paths,slots,bound,scale,ageDriven,schedule,null);
    }
    private MotionCurves(int start,int period,int step,int count,short[][] paths,short[][] slots,int bound,double scale,
                         boolean ageDriven,byte[][] schedule,int[] staticValues) {
        this.staticValues=staticValues;
        this.ageDriven=ageDriven;
        this.schedule=schedule;
        this.start=start;this.period=period;this.step=step;this.count=count;
        this.paths=paths;this.slots=slots.clone();this.scale=scale;this.extent=bound/scale;
        // The nine immutable angular tables often repeat for models with
        // limited head motion. Share only byte-for-byte identical rows inside
        // this decoded profile. Keep the time series and wire limits intact.
        int retained=0;
        outer:for(int i=0;i<this.slots.length;i++){
            for(int j=0;j<i;j++){
                if(Arrays.equals(this.slots[i],this.slots[j])){
                    this.slots[i]=this.slots[j];
                    continue outer;
                }
            }
            retained+=this.slots[i].length;
        }
        retainedSlots=retained;
    }
    private record Key(short[] values) {
        public boolean equals(Object obj){return obj instanceof Key k && Arrays.equals(values,k.values);}
        public int hashCode(){return Arrays.hashCode(values);}
    }
    public static final class OutsideBounds extends IOException {
        private OutsideBounds(){super("Extent");}
    }
    public static short[] quantize(Surface s,double width,double height) throws IOException {
        return quantize(s,width,height,1);
    }
    public static short[] fine(Surface s,double width,double height) throws IOException {
        try{return quantize(s,width,height,4);}
        catch(OutsideBounds large){return null;}
    }
    private static short[] quantize(Surface s,double width,double height,int factor) throws IOException {
        if(s.faceCount()<1 || s.faceCount()>PoseProfile.MAX_FACES || !(width>0 && height>0))throw new IOException("Invalid geometry");
        short[] packed=new short[9*s.faceCount()];
        int i=0;
        for(int p:s.indices())for(int k=0;k<3;k++){
            double a=s.xyz()[3*p+k]/(k==1?height:width);
            if(!Double.isFinite(a))throw new IOException("Invalid coordinate");
            if(Math.abs(a)*factor>8)throw new OutsideBounds();
            packed[i++]=(short)Math.round(a*factor*4095);
        }
        return packed;
    }
    // A flat face near a ray can flip a whole row of contacts after rounding
    // to 16 bits. Store a wider dictionary when it fits the same wire budget.
    private static final int GRID=1<<22;
    public static int[] fixed(Surface s,double width,double height) throws IOException {
        if(s.faceCount()<1 || s.faceCount()>PoseProfile.MAX_FACES || !(width>0 && height>0))
            throw new IOException("Invalid geometry");
        int[] values=new int[9*s.faceCount()];
        int offset=0;
        for(int p:s.indices())for(int k=0;k<3;k++){
            double v=s.xyz()[3*p+k]/(k==1?height:width);
            if(!Double.isFinite(v) || Math.abs(v)>8)throw new OutsideBounds();
            values[offset++]=(int)Math.round(v*GRID);
        }
        return values;
    }
    public static byte[] fixedStatic(int[][] frames,boolean rotates) throws IOException {
        if(frames.length!=ANGLES || frames[0]==null)return null;
        int n=frames[0].length;
        if(n==0 || n%9!=0 || n>9*PoseProfile.MAX_FACES)return null;
        var dict=new LinkedHashMap<Integer,Integer>();
        var slots=new short[ANGLES][n];
        for(int i=0;i<ANGLES;i++){
            if(frames[i]==null || frames[i].length!=n)return null;
            for(int j=0;j<n;j++){
                int value=frames[i][j];
                if(value< -8*GRID || value>8*GRID)throw new OutsideBounds();
                int slot=dict.computeIfAbsent(value,k->dict.size());
                if(slot>=MAX_CURVES)return null;
                slots[i][j]=(short)slot;
            }
        }
        var data=new ByteArrayOutputStream();
        try(var out=new DataOutputStream(new BufferedOutputStream(new DeflaterOutputStream(data)))){
            out.writeInt(0x50485036);
            out.writeBoolean(rotates);out.writeBoolean(false);out.writeShort(n/9);
            out.writeByte(0);out.writeByte(0);out.writeByte(0);out.writeShort(dict.size());
            out.writeByte(0);out.writeByte(0);out.writeByte(3);
            for(int v:dict.keySet())out.writeInt(v);
            for(int i=0;i<ANGLES;i++)for(int j=0;j<n;j++)
                out.writeShort(slots[i][j]-(i==0?0:slots[i-1][j]));
        }
        return data.size()<=PoseProfile.MAX_BYTES?data.toByteArray():null;
    }

    /** A smaller normalized model can use two extra bits in the same shorts. */
    public static byte[] fineStatic(short[][] angles,boolean rotates) throws IOException {
        var frames=new short[ANGLES][1][];
        for(int i=0;i<ANGLES;i++){
            if(angles[i]==null)return null;
            frames[i][0]=angles[i];
        }
        return attempt(frames,rotates,0,0,false,false,null,0,0,1);
    }
    public static byte[] encode(short[][][] frames,boolean rotates,int start,int period) throws IOException {
        return encode(frames,rotates,start,period,false);
    }
    // Keep every vertex paired with the original mesh. Temporal decimation
    // is preferable to dropping faces from a displacement field.
    static byte[] walkDelta(short[][] path,int budget)throws IOException{
        if(budget<1024)return null;
        var frames=new short[ANGLES][][];
        Arrays.fill(frames,path);
        for(int[] trial:new int[][]{{1,0},{1,2},{1,3},{2,2},{2,3}}){
            var data=attempt(frames,true,12,0,false,true,null,trial[0],trial[1],0);
            if(data!=null && data.length<=budget)return data;
        }
        return null;
    }
    public static byte[] encode(short[][][] frames,boolean rotates,int start,int period,boolean view) throws IOException {
        return encode(frames,rotates,start,period,view,start==12 && period==0,null);
    }
    public static byte[] encode(short[][][] frames,boolean rotates,int start,int period,boolean view,boolean ageDriven,byte[][] schedule) throws IOException {
        boolean moving=frames[0].length>1;
        if(moving){
            int[][] trials=ageDriven && !view?
                new int[][]{{1,0},{1,1},{1,2},{1,3},{2,0},{2,2},{4,0},{4,2},{4,3}}:
                new int[][]{{1,0},{2,0},{2,2},{4,0},{4,2},{4,3}};
            byte[] full=pack(frames,rotates,start,period,view,ageDriven,schedule,trials);
            if(full!=null)return full;
            if(!view && frames[0][0].length>=9*128){
                byte[] shared=SharedMotion.encode(frames,rotates,start,period,ageDriven,schedule);
                if(shared!=null)return shared;
                byte[] smaller=reduceMotion(frames,rotates,start,period,ageDriven,schedule);
                if(smaller!=null)return smaller;
            }
        }
        byte[] stationary=pack(frames,rotates,start,period,false,false,null,new int[][]{{0,0},{0,2},{0,3}});
        if(stationary==null)throw new IOException("Excessive trajectory data");
        return stationary;
    }

    // Keep a consistent subset of the exterior across all angles and times.
    // Only try this after the full mesh exhausted its temporal encodings.
    private static byte[] reduceMotion(short[][][] frames,boolean rotates,int start,int period,
                                       boolean ageDriven,byte[][] schedule) throws IOException {
        short[] rest=frames[4][0];
        int faces=rest.length/9;
        double[] xyz=new double[rest.length];
        int[] ix=new int[rest.length/3];
        for(int i=0;i<rest.length;i++)xyz[i]=rest[i]/4095.;
        for(int i=0;i<ix.length;i++)ix[i]=i;
        var mesh=new Surface(xyz,ix);
        var order=new FaceBudget(mesh,true);
        for(int limit=faces*4/5;limit>=faces/3;limit=limit*4/5){
            int[] selected=order.select(mesh,limit).indices();
            Arrays.sort(selected);
            var sample=new short[ANGLES][TICKS][9*limit];
            for(int i=0;i<ANGLES;i++)for(int t=0;t<TICKS;t++){
                short[] dst=sample[i][t],src=frames[i][t];
                for(int j=0;j<selected.length;j+=3)
                    System.arraycopy(src,3*selected[j],dst,3*j,9);
            }
            byte[] compact=pack(sample,rotates,start,period,false,ageDriven,schedule,new int[][]{{4,3}});
            if(compact==null)continue;
            byte[] finer=pack(sample,rotates,start,period,false,ageDriven,schedule,new int[][]{{1,0},{2,0},{2,2},{4,0},{4,2}});
            return finer==null?compact:finer;
        }
        return null;
    }
    private static byte[] pack(short[][][] frames,boolean rotates,int start,int period,boolean view,
                              boolean ageDriven,byte[][] schedule,int[][] trials) throws IOException {
        for(int[] trial:trials){
            int step=trial[0],shift=trial[1];
            if(step>0 && shift>0 && !view){
                byte[] anchored=attempt(frames,rotates,start,period,false,ageDriven,schedule,step,shift,2);
                if(anchored!=null)return anchored;
            }
            byte[] normal=attempt(frames,rotates,start,period,view,ageDriven,schedule,step,shift,0);
            if(normal!=null)return normal;
        }
        return null;
    }

    // Mode 1 increases static precision. Mode 2 preserves the first
    // sample before reducing precision on the rest of the trajectory.
    private static byte[] attempt(short[][][] frames,boolean rotates,int start,int period,boolean view,
                                  boolean ageDriven,byte[][] schedule,int step,int shift,int mode) throws IOException {
        int ticks=step==0?1:1+(TICKS-1)/step;
        int n=frames[0][0].length;
        var dict=new LinkedHashMap<Key,Integer>();
        var slots=new short[ANGLES][n];
        for(int i=0;i<ANGLES;i++)for(int j=0;j<n;j++){
            short[] values=new short[ticks];
            for(int t=0;t<ticks;t++) {
                int value=frames[i][t*step][j];
                values[t]=mode==2 && t==0?(short)value:(short)((value+((1<<shift)>>1))>>shift);
            }
            slots[i][j]=(short)(int)dict.computeIfAbsent(new Key(values),key->dict.size());
        }
        if(dict.size()>MAX_CURVES)return null;
        byte[] wire=serialize(dict,slots,rotates,start,period,view,ageDriven,schedule,step,shift,mode,false);
        if(wire.length<=PoseProfile.MAX_BYTES)return wire;
        // A second layout can retain all corners and time samples. Only try
        // this near the size limit, before losing precision or dropping faces.
        if(step!=0 && wire.length<=PoseProfile.MAX_BYTES*3/2){
            byte[] planar=serialize(dict,slots,rotates,start,period,view,ageDriven,schedule,step,shift,mode,true);
            if(planar.length<wire.length)wire=planar;
            if(wire.length<=PoseProfile.MAX_BYTES)return wire;
        }
        if(wire.length>PoseProfile.MAX_BYTES*1.1)return null;
        var deflater=new Deflater(Deflater.BEST_COMPRESSION);
        var retry=new ByteArrayOutputStream();
        try(var raw=new InflaterInputStream(new ByteArrayInputStream(wire));
            var packed=new DeflaterOutputStream(retry,deflater)){
            raw.transferTo(packed);
        }finally{deflater.end();}
        return retry.size()<=PoseProfile.MAX_BYTES?retry.toByteArray():null;
    }

    // Store small signed differences together in the low byte plane. Preserve
    // the original 16-bit wrapping for deltas between opposite coordinates.
    private static void putDelta(byte[] planes,int index,int delta){
        int d=(short)delta;
        int v=(d<<1)^(d>>31);
        planes[index]=(byte)(v>>>8);
        planes[planes.length/2+index]=(byte)v;
    }
    private static int getDelta(byte[] planes,int index){
        int v=((planes[index]&255)<<8)|(planes[planes.length/2+index]&255);
        return (v>>>1)^-(v&1);
    }
    private static byte[] serialize(LinkedHashMap<Key,Integer> dict,short[][] slots,boolean rotates,
            int start,int period,boolean view,boolean ageDriven,byte[][] schedule,
            int step,int shift,int mode,boolean planar)throws IOException{
        int ticks=step==0?1:1+(TICKS-1)/step;
        int n=slots[0].length;
        var data=new ByteArrayOutputStream();
        try(var out=new DataOutputStream(new BufferedOutputStream(new DeflaterOutputStream(data)))){
            int precision=planar?(mode==2?5:4):mode;
            out.writeInt(precision==0?0x50485035:0x50485036);
            out.writeBoolean(rotates);
            out.writeBoolean(view && step!=0);
            out.writeShort(n/9);
            out.writeByte(step);out.writeByte(start);out.writeByte(period);
            out.writeShort(dict.size());
            out.writeByte(shift);
            boolean age=ageDriven && !view && step!=0;
            boolean useSchedule=schedule!=null && !age && !view && step!=0;
            out.writeByte(age?1:useSchedule?2:0);
            if(precision!=0)out.writeByte(precision);
            if(useSchedule){
                for(int gap=2;gap<=12;gap++){
                    if(schedule[gap].length!=(TICKS-1)/gap)throw new IOException("Wrong phase count");
                    out.write(schedule[gap]);
                }
            }
            // Group deltas from a single tick, then the nine angle deltas
            // for each corner coordinate. Both sections have fixed lengths.
            byte[] planes=planar?new byte[2*dict.size()*ticks]:null;
            int index=0;
            for(Key key:dict.keySet()){
                int prev=0;
                for(int t=0;t<ticks;t++){
                    int value=key.values[t];
                    if(planar)putDelta(planes,t*dict.size()+index,value-prev);
                    else out.writeShort(value-prev);
                    prev=mode==2 && t==0?(value+((1<<shift)>>1))>>shift:value;
                }
                index++;
            }
            if(planar){
                out.write(planes);
                planes=new byte[2*ANGLES*n];
            }
            // Adjacent angle samples often share the whole body. Zeros
            // compress well even when the mesh exceeds the DEFLATE window.
            for(int i=0;i<ANGLES;i++)for(int j=0;j<n;j++){
                int delta=slots[i][j]-(i==0?0:slots[i-1][j]);
                if(planar)putDelta(planes,j*ANGLES+i,delta);
                else out.writeShort(delta);
            }
            if(planar)out.write(planes);
        }
        return data.toByteArray();
    }
    static MotionCurves read(DataInputStream in,int n,int format) throws IOException {
        boolean compact=format>=0x50485035;
        int step=in.readUnsignedByte(),start=in.readUnsignedByte(),period=in.readUnsignedByte(),size=in.readUnsignedShort();
        int shift=compact?in.readUnsignedByte():0;
        if(shift>3)throw new IOException("Invalid precision");
        int mode=compact?in.readUnsignedByte():start==12 && period==0?1:0;
        if(mode>2 || (compact && mode!=0 && step==0))throw new IOException("Invalid clock mode");
        int precision=format==0x50485036?in.readUnsignedByte():0;
        boolean planar=precision==4 || precision==5;
        if(planar){
            if(step==0)throw new IOException("Missing planar timeline");
            precision=precision==5?2:0;
        }
        if(precision>3 || (precision==1 || precision==3) && (step!=0 || shift!=0) || precision==2 && (step==0 || shift==0))
            throw new IOException("Invalid precision mode");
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
        if(format==SharedMotion.FORMAT)
            return SharedMotion.read(in,n,step,start,period,size,shift,mode==1,schedule);
        int count=step==0?1:1+(TICKS-1)/step;
        byte[] planes=null;
        if(planar){
            planes=new byte[2*count*size];
            in.readFully(planes);
        }
        short[][] paths=new short[count][size];
        int bound=0;
        int[] fixed=precision==3?new int[size]:null;
        for(int j=0;j<size;j++){
            if(fixed!=null){
                int v=in.readInt();
                if(v< -8*GRID || v>8*GRID)throw new IOException("Static geometry outside bounds");
                bound=Math.max(bound,Math.abs(v));
                fixed[j]=v;
                continue;
            }
            int value=0;
            for(int t=0;t<count;t++){
                value=(short)(value+(planar?getDelta(planes,t*size+j):in.readShort()));
                boolean anchor=precision==2 && t==0;
                int scaled=anchor?value:value<<shift;
                if(anchor)value=(value+((1<<shift)>>1))>>shift;
                if(Math.abs(scaled)>8*4095)throw new IOException("Trajectory outside bounds");
                paths[t][j]=(short)scaled;
                bound=Math.max(bound,Math.abs(scaled));
            }
        }
        var slots=new short[ANGLES][9*n];
        if(planar){
            planes=new byte[2*ANGLES*9*n];
            in.readFully(planes);
        }
        for(int i=0;i<ANGLES;i++)for(int j=0;j<slots[i].length;j++){
            int id=planar?(i>0?slots[i-1][j]:0)+getDelta(planes,j*ANGLES+i):
                compact && i>0?slots[i-1][j]+in.readShort():in.readUnsignedShort();
            if(id<0 || id>=size)throw new IOException("Invalid trajectory index");
            slots[i][j]=(short)id;
        }
        if(in.read()!=-1 || bound==0 || fixed==null && bound>8*4095)throw new IOException("Invalid collision data");
        if(fixed!=null)return new MotionCurves(0,0,0,1,paths,slots,bound,GRID,false,null,fixed);
        return new MotionCurves(start,period,step,count,paths,slots,bound,precision==1?16380.:4095.,mode==1,schedule);
    }
    int phase(int elapsed,int firstUpdate) {
        if(step==0 || elapsed<=0)return 0;
        if(schedule!=null && firstUpdate>=2 && firstUpdate<=12 && elapsed<TICKS && elapsed%firstUpdate==0)
            return schedule[firstUpdate][elapsed/firstUpdate-1];
        int delay=Math.max(0,firstUpdate-start);
        int tick=Math.max(0,elapsed-delay);
        // Preserve actual samples while the original cadence is available.
        // On a strided loop the first interpolated pose can straddle the
        // startup animation, so use its next full-cycle equivalent instead.
        if(firstUpdate==1 && tick<TICKS)return tick;
        if(period>0 && tick>=start+period){
            int cycle=period;
            if(firstUpdate>1 && firstUpdate<=12)cycle=((period+firstUpdate-1)/firstUpdate)*firstUpdate;
            tick=start+(tick-start)%cycle;
            if(tick>=start+period)tick=start;
            if(firstUpdate==1 && tick/step*step<start && tick+period<TICKS)tick+=period;
        }
        return Math.min(tick,TICKS-1);
    }
    int cost(){return (staticValues==null?0:2*staticValues.length)+paths.length*paths[0].length+retainedSlots;}
}
