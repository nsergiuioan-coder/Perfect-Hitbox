package perfecthitbox;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;

/** One base profile and at most one alternate, chosen by authoritative
 * entity state. An unpaired profile retains its original wire format. */
public record PoseBundle(PoseProfile base,int selector,PoseProfile alternate,long equipment) {
    public static final int EQUIPMENT=511;
    public PoseBundle(PoseProfile base,int selector,PoseProfile alternate){
        this(base,selector,alternate,0);
    }
    public static final int NONE=-1, BABY=255, BYTE_FLAG=256, LAST_BYTE_FLAG=BYTE_FLAG+254;
    public static final int MAX_BYTES=2*PoseProfile.MAX_BYTES+8;
    private static final int MAGIC=0x50485831, HEADER=8; // PHX1

    public PoseBundle {
        if(base==null || (selector==EQUIPMENT)!=(equipment!=0) || (alternate==null ? selector!=NONE :
                (!validSelector(selector) && selector!=EQUIPMENT) || base.scaleField()>=0 || alternate.scaleField()>=0))
            throw new IllegalArgumentException("Invalid pose bundle");
    }

    private static boolean validSelector(int selector){
        return selector>=0 && selector<=LAST_BYTE_FLAG;
    }

    public PoseProfile select(boolean flag){return flag && alternate!=null ? alternate : base;}
    public int faces(){return base.faces()+(alternate==null?0:alternate.faces());}
    public int cost(){return base.cost()+(alternate==null?0:alternate.cost());}

    private static boolean bundled(byte[] bytes){
        return bytes.length>=4 && ByteBuffer.wrap(bytes).getInt()==MAGIC;
    }

    private static PoseProfile profile(byte[] bytes,boolean paired) throws IOException {
        if(bytes==null || bytes.length==0 || bytes.length>PoseProfile.MAX_BYTES || bundled(bytes))
            throw new IOException("Invalid pose payload");
        PoseProfile profile=PoseProfile.read(bytes);
        if(paired && profile.scaleField()>=0)throw new IOException("Scaled pose in bundle");
        return profile;
    }

    public static PoseBundle read(byte[] wire) throws IOException {
        if(wire==null || wire.length>MAX_BYTES)throw new IOException("Invalid bundle size");
        if(!bundled(wire))return new PoseBundle(profile(wire,false),NONE,null);
        if(wire.length<HEADER)throw new IOException("Truncated bundle header");
        ByteBuffer in=ByteBuffer.wrap(wire);
        int selector=Short.toUnsignedInt(in.getShort(4));
        int size=Short.toUnsignedInt(in.getShort(6));
        int start=selector==EQUIPMENT?HEADER+Long.BYTES:HEADER;
        int remaining=wire.length-start-size;
        if((!validSelector(selector) && selector!=EQUIPMENT) || size==0 || size>PoseProfile.MAX_BYTES ||
                remaining<=0 || remaining>PoseProfile.MAX_BYTES)
            throw new IOException("Invalid bundle header");
        long equipment=selector==EQUIPMENT?in.getLong(HEADER):0;
        if(selector==EQUIPMENT && equipment==0)throw new IOException("Missing equipment key");
        PoseProfile base=profile(Arrays.copyOfRange(wire,start,start+size),true);
        PoseProfile alternate=profile(Arrays.copyOfRange(wire,start+size,wire.length),true);
        return new PoseBundle(base,selector,alternate,equipment);
    }

    public static byte[] packEquipment(byte[] base,long equipment,byte[] alternate) throws IOException {
        profile(base,true);
        profile(alternate,true);
        int size=HEADER+Long.BYTES+base.length+alternate.length;
        if(equipment==0 || size>MAX_BYTES)throw new IOException("Invalid equipment pair");
        return ByteBuffer.allocate(size).putInt(MAGIC).putShort((short)EQUIPMENT)
            .putShort((short)base.length).putLong(equipment).put(base).put(alternate).array();
    }

    /** Selectors 0..254 identify synchronized booleans, BABY is the server's
     * baby state, and 256..510 select bit zero of a synchronized byte at
     * index selector - BYTE_FLAG. NONE requires an absent alternate. */
    public static byte[] pack(byte[] base,int selector,byte[] alternate) throws IOException {
        if(alternate==null){
            if(selector!=NONE)throw new IOException("Missing alternate");
            profile(base,false);
            return base;
        }
        if(!validSelector(selector))throw new IOException("Invalid selector");
        profile(base,true);
        profile(alternate,true);
        return ByteBuffer.allocate(HEADER+base.length+alternate.length)
            .putInt(MAGIC).putShort((short)selector).putShort((short)base.length)
            .put(base).put(alternate).array();
    }
}
