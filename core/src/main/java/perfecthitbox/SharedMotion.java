package perfecthitbox;

import java.io.*;
import java.util.*;
import java.util.zip.DeflaterOutputStream;

/** Many vertices move together even when no two scalar trajectories match.
 * Factor the matrix of sampled positions into shared motion and per-point
 * coefficients. The server expands them once into the existing lookup tables.
 * There is no client code, expression or matrix solver in the query path. */
final class SharedMotion {
    static final int FORMAT=0x50485037;
    private static final int ANGLES=MotionCurves.ANGLES, TICKS=MotionCurves.TICKS;
    private static final int MAX_POINTS=1024, MAX_RANK=24;
    private static final int LIMIT=8*4095;
    private static final int MAX_VALUES=MotionCurves.MAX_CURVES*TICKS;

    private record Point(short[] samples){
        public int hashCode(){return Arrays.hashCode(samples);}
        public boolean equals(Object other){return other instanceof Point p && Arrays.equals(p.samples,samples);}
    }
    private record Term(int divisor,short[] motion,short[] weights){}

    static byte[] encode(short[][][] frames,boolean rotates,int start,int period,boolean age,byte[][] schedule)throws IOException{
        int corners=frames[0][0].length/3;
        var ids=new LinkedHashMap<Point,Integer>();
        var index=new int[corners];
        for(int p=0;p<corners;p++){
            short[] samples=new short[ANGLES*TICKS*3];
            int j=0;
            for(var angle:frames)for(var row:angle){
                samples[j++]=row[3*p];samples[j++]=row[3*p+1];samples[j++]=row[3*p+2];
            }
            index[p]=ids.computeIfAbsent(new Point(samples),key->ids.size());
            if(ids.size()>MAX_POINTS)return null;
        }
        var points=ids.keySet().toArray(Point[]::new);
        for(int step=1;step<=4;step*=2){
            int times=1+(TICKS-1)/step;
            if(ANGLES*times*3*points.length>MAX_VALUES)continue;
            for(int shift=0;shift<=(step==4?2:0);shift++){
                var terms=factor(points,times,step,1<<shift);
                if(terms==null)continue;
                var data=new ByteArrayOutputStream();
                try(var out=new DataOutputStream(new BufferedOutputStream(new DeflaterOutputStream(data)))){
                    out.writeInt(FORMAT);out.writeBoolean(rotates);out.writeBoolean(false);
                    out.writeShort(corners/3);
                    out.writeByte(step);out.writeByte(start);out.writeByte(period);
                    out.writeShort(points.length);out.writeByte(shift);
                    out.writeByte(age?1:schedule!=null?2:0);
                    if(!age && schedule!=null)for(int gap=2;gap<=12;gap++)out.write(schedule[gap]);
                    out.writeByte(terms.size());
                    int prev=0;
                    for(int id:index){out.writeShort(id-prev);prev=id;}
                    for(var term:terms){
                        out.writeShort(term.divisor);
                        for(int i=0;i<term.motion.length;i++){
                            int base=(i/3)%times==0?0:term.motion[i-3];
                            out.writeShort(term.motion[i]-base);
                        }
                        for(short w:term.weights)out.writeShort(w);
                    }
                }
                if(data.size()<=PoseProfile.MAX_BYTES)return data.toByteArray();
            }
        }
        return null;
    }

    // Greedy cross approximation with complete pivoting. Subtract the actual
    // quantized term so rounding errors are included in the next residual.
    private static List<Term> factor(Point[] points,int times,int step,int unit){
        int count=points.length;
        double[][] residual=new double[ANGLES*times*3][count];
        for(int r=0;r<residual.length;r++){
            int src=(r/(times*3)*TICKS+(r/3)%times*step)*3+r%3;
            for(int j=0;j<count;j++)residual[r][j]=points[j].samples[src];
        }
        var terms=new ArrayList<Term>();
        for(int k=0;k<=MAX_RANK;k++){
            double peak=0,square=0;
            int row=0,col=0;
            for(int r=0;r<residual.length;r++){
                double[] values=residual[r];
                for(int j=0;j<count;j++){
                    double x=values[j];
                    square+=x*x;
                    if(Math.abs(x)>Math.abs(peak)){peak=x;row=r;col=j;}
                }
            }
            if(k==0 && Math.abs(peak)>LIMIT-20)return null;
            if(k>0 && Math.abs(peak)<=Math.max(8,5*unit) &&
                    square<=Math.max(2.25,unit*unit)*count*residual.length)return terms;
            if(k==MAX_RANK || peak==0 || Math.abs(peak)>LIMIT*unit)return null;
            int div=(int)Math.ceil(Math.abs(peak)/unit);
            short[] motion=new short[residual.length],weights=new short[count];
            for(int j=0;j<count;j++)weights[j]=(short)Math.round(residual[row][j]/unit);
            for(int r=0;r<residual.length;r++){
                double[] values=residual[r];
                motion[r]=(short)Math.round(values[col]*div/peak);
                double scalar=motion[r]*(double)unit/div;
                for(int j=0;j<count;j++)values[j]-=scalar*weights[j];
            }
            terms.add(new Term(div,motion,weights));
        }
        return null;
    }

    static MotionCurves read(DataInputStream in,int faces,int step,int start,int period,int points,
                             int shift,boolean age,byte[][] schedule)throws IOException{
        int times=step==0?0:1+(TICKS-1)/step;
        int rows=ANGLES*times*3;
        if(times==0 || shift>2 || points>MAX_POINTS || points>faces*3 || points*rows>MAX_VALUES)
            throw new IOException("Motion matrix dimensions");
        int rank=in.readUnsignedByte();
        if(rank<1 || rank>MAX_RANK)throw new IOException("Motion matrix rank");
        var slots=new short[ANGLES][faces*9];
        int point=0;
        for(int j=0;j<faces*3;j++){
            point+=in.readShort();
            if(point<0 || point>=points)throw new IOException("Motion point index");
            for(int a=0;a<ANGLES;a++)for(int axis=0;axis<3;axis++)
                slots[a][j*3+axis]=(short)((a*3+axis)*points+point);
        }
        var terms=new Term[rank];
        for(int k=0;k<rank;k++){
            int div=in.readUnsignedShort();
            if(div<1 || div>LIMIT)throw new IOException("Motion divisor");
            short[] motion=new short[rows],weights=new short[points];
            for(int i=0;i<rows;i++){
                int base=(i/3)%times==0?0:motion[i-3];
                motion[i]=(short)(base+in.readShort());
                if(Math.abs((int)motion[i])>div)throw new IOException("Motion coefficient");
            }
            for(int j=0;j<points;j++){
                weights[j]=in.readShort();
                if(Math.abs((int)weights[j])>div)throw new IOException("Point coefficient");
            }
            terms[k]=new Term(div,motion,weights);
        }
        if(in.read()!=-1)throw new IOException("Trailing motion data");
        short[][] paths=new short[times][ANGLES*points*3];
        double[] sums=new double[points];
        int bound=0;
        for(int r=0;r<rows;r++){
            Arrays.fill(sums,0.);
            for(var term:terms){
                double scalar=term.motion[r]*(double)(1<<shift)/term.divisor;
                for(int j=0;j<points;j++)sums[j]+=scalar*term.weights[j];
            }
            int base=(r/(times*3)*3+r%3)*points;
            var path=paths[(r/3)%times];
            for(int j=0;j<points;j++){
                int value=(int)Math.round(sums[j]);
                if(Math.abs(value)>LIMIT)throw new IOException("Motion outside bounds");
                bound=Math.max(bound,Math.abs(value));
                path[base+j]=(short)value;
            }
        }
        if(bound==0)throw new IOException("Empty motion");
        return new MotionCurves(start,period,step,times,paths,slots,bound,4095.,age,schedule);
    }
}
