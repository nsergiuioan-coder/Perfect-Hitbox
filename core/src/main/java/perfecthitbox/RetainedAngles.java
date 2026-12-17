package perfecthitbox;

import java.util.Arrays;

/** Test whether a static renderer remembers its first head and pitch angles.
 * The ninth freshly sampled actor is still at (+45,+35). Reuse it first,
 * then start a second sequence at neutral. Check both immediate and delayed
 * changes, requiring identical quantized coordinates for the entire mesh. */
public final class RetainedAngles {
    private static final int[] ANGLES={4,0,4,8,0};
    private static final int[] AGES={1,8,0,1,8};
    private final short[] upper,neutral;
    private int index;

    private RetainedAngles(short[] upper,short[] neutral){
        this.upper=upper;
        this.neutral=neutral;
    }

    public static RetainedAngles probe(short[][][] frames){
        short[] center=frames[4][0];
        // A rigid actor, or one responding on only one axis, is not proof
        // that both angles should be held. Also check both combined extremes.
        if(!distinct(center,frames[5][0]) || !distinct(center,frames[7][0]) ||
           !distinct(center,frames[0][0]) || !distinct(center,frames[8][0]))return null;
        return new RetainedAngles(frames[8][0],center);
    }

    private static boolean distinct(short[] a,short[] b){
        if(a.length!=b.length)return false;
        long distance=0;
        for(int i=0;i<a.length;i++)distance+=Math.abs(a[i]-b[i]);
        return distance>a.length;
    }

    public int angle(){return ANGLES[index];}
    public int age(){return AGES[index];}
    public boolean confirmed(){return index==ANGLES.length;}

    /** Return true when probing is finished, including a failed comparison. */
    public boolean observe(short[] sample){
        if(!Arrays.equals(index<2?upper:neutral,sample)){
            index=-1;
            return true;
        }
        index++;
        return confirmed();
    }
}
