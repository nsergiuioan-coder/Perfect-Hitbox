package perfecthitbox;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/** A base profile and ordered alternatives selected from authoritative state.
 * Plain profiles and single-alternative PHX1 entries retain their wire format. */
public record PoseBundle(PoseProfile base,List<Choice> choices) {
    public static final int NONE=-1, BABY=255, BYTE_FLAG=256, LAST_BYTE_FLAG=BYTE_FLAG+254;
    public static final int EQUIPMENT=511, FALSE_FLAG=512, INT_LOW=768, TEXT=1024;
    public static final int SHIFT=1280, DIMENSIONS=1281, NO_AI=1282, BABY_NO_AI=1283, SEATED=1284, SHIFT_TEXT=1536;
    public static final int MAX_CHOICES=6;
    public static final int MAX_BYTES=(MAX_CHOICES+1)*PoseProfile.MAX_BYTES+5+12*MAX_CHOICES;
    private static final int PAIR=0x50485831, MULTI=0x50485832, EXTENDED=0x50485833, THIRD=0x8000;

    public record Choice(int selector,long key,PoseProfile profile) {}
    public record Encoded(int selector,long key,byte[] data) {}

    public PoseBundle {
        if(base==null || choices==null || choices.size()>MAX_CHOICES ||
                (!choices.isEmpty() && base.scaleField()>=0))
            throw new IllegalArgumentException("Invalid pose bundle");
        choices=List.copyOf(choices);
        for(int i=0;i<choices.size();i++){
            Choice c=choices.get(i);
            if(!valid(c.selector,c.key) || c.profile==null || c.profile.scaleField()>=0)
                throw new IllegalArgumentException("Invalid pose choice");
            for(int j=0;j<i;j++){
                Choice other=choices.get(j);
                if(c.selector==other.selector && c.key==other.key)
                    throw new IllegalArgumentException("Duplicate pose choice");
            }
        }
    }

    public PoseBundle(PoseProfile base,int selector,PoseProfile alternate,long equipment){
        this(base,selector==NONE && alternate==null && equipment==0 ? List.of() :
                List.of(new Choice(selector,equipment,alternate)));
    }
    public PoseBundle(PoseProfile base,int selector,PoseProfile alternate){
        this(base,selector,alternate,0);
    }

    public int selector(){return choices.isEmpty()?NONE:choices.getFirst().selector;}
    public long equipment(){return choices.isEmpty()?0:choices.getFirst().key;}
    public PoseProfile alternate(){return choices.isEmpty()?null:choices.getFirst().profile;}
    public PoseProfile select(boolean flag){return flag && !choices.isEmpty()?alternate():base;}
    public int faces(){
        int total=base.faces();
        for(Choice c:choices)total+=c.profile.faces();
        return total;
    }
    public int cost(){
        int total=base.cost();
        for(Choice c:choices)total+=c.profile.cost();
        return total;
    }

    private static boolean keyed(int selector){
        return selector==EQUIPMENT || selector==DIMENSIONS || (selector>=TEXT && selector<=TEXT+254) ||
                (selector>=SHIFT_TEXT && selector<=SHIFT_TEXT+254);
    }
    private static boolean valid(int selector,long key){
        return (selector>=0 && selector<=TEXT+254 && selector!=FALSE_FLAG+255 &&
                selector!=INT_LOW+255 || selector==SHIFT || selector==NO_AI || selector==BABY_NO_AI || selector==SEATED || keyed(selector)) && keyed(selector)==(key!=0);
    }

    private static int format(byte[] data){
        return data.length<4?0:ByteBuffer.wrap(data).getInt();
    }

    private static PoseProfile profile(byte[] bytes,boolean paired) throws IOException {
        return profile(bytes,paired,false);
    }
    private static PoseProfile profile(byte[] bytes,boolean paired,boolean seated) throws IOException {
        if(bytes==null || bytes.length==0 || bytes.length>PoseProfile.MAX_BYTES)
            throw new IOException("Invalid pose payload");
        int tag=format(bytes);
        if(tag==PAIR || tag==MULTI || tag==EXTENDED)throw new IOException("Nested pose bundle");
        PoseProfile profile=PoseProfile.read(bytes,seated);
        if(paired && profile.scaleField()>=0)throw new IOException("Scaled pose in bundle");
        return profile;
    }

    private static PoseProfile take(ByteBuffer in,int size,boolean seated) throws IOException {
        if(size<=0 || size>PoseProfile.MAX_BYTES || size>in.remaining())
            throw new IOException("Invalid pose length");
        byte[] bytes=new byte[size];
        in.get(bytes);
        return profile(bytes,true,seated);
    }

    /** PHX2 stores the third-choice flag in the high bit of the base length.
     * Each selector is followed by its optional key and, except for the last
     * choice, the payload length. All profile bytes follow the header. */
    public static PoseBundle read(byte[] wire) throws IOException {
        if(wire==null || wire.length>MAX_BYTES)throw new IOException("Invalid bundle size");
        int tag=format(wire);
        if(tag!=PAIR && tag!=MULTI && tag!=EXTENDED)return new PoseBundle(profile(wire,false),NONE,null);
        if(wire.length<8)throw new IOException("Truncated bundle header");
        ByteBuffer in=ByteBuffer.wrap(wire);
        in.position(4);
        int first=Short.toUnsignedInt(in.getShort());
        // PHX3 keeps the base length intact and stores the choice count separately.
        int count=tag==EXTENDED?Byte.toUnsignedInt(in.get()):tag==PAIR?1:((first&THIRD)==0?2:3);
        if(tag==EXTENDED && (count<4 || count>MAX_CHOICES || first>PoseProfile.MAX_BYTES))
            throw new IOException("Invalid extended bundle header");
        int size=tag==PAIR?Short.toUnsignedInt(in.getShort()):first&~THIRD;
        int[] selectors=new int[count],lengths=new int[count];
        long[] keys=new long[count];
        try{
            for(int i=0;i<count;i++){
                selectors[i]=tag==PAIR?first:Short.toUnsignedInt(in.getShort());
                if(keyed(selectors[i]))keys[i]=in.getLong();
                checkChoice(selectors[i],keys[i],selectors,keys,i);
                if(i<count-1)lengths[i]=Short.toUnsignedInt(in.getShort());
            }
        }catch(java.nio.BufferUnderflowException ex){
            throw new IOException("Truncated bundle header",ex);
        }
        PoseProfile base=take(in,size,false);
        var choices=new ArrayList<Choice>(count);
        for(int i=0;i<count;i++){
            int length=i==count-1?in.remaining():lengths[i];
            choices.add(new Choice(selectors[i],keys[i],take(in,length,selectors[i]==SEATED)));
        }
        return new PoseBundle(base,choices);
    }

    /** Extract only the base of an already validated pair with a boolean
     * selector. Never send variant payloads on the visual channel. */
    public byte[] visualBase(byte[] wire){
        if(!base.visualCandidate())return null;
        if(choices.isEmpty())return wire.length<=PoseProfile.MAX_BYTES?wire.clone():null;
        if(base.dynamics()==null || choices.size()!=1 || selector()<0 || selector()>=BABY ||
                wire.length<8 || format(wire)!=PAIR)return null;
        var in=ByteBuffer.wrap(wire);
        int size=Short.toUnsignedInt(in.getShort(6));
        if(Short.toUnsignedInt(in.getShort(4))!=selector() || size==0 || size>PoseProfile.MAX_BYTES ||
                size>=wire.length-8)return null;
        return java.util.Arrays.copyOfRange(wire,8,8+size);
    }

    private static void checkChoice(int selector,long key,int[] selectors,long[] keys,int index) throws IOException {
        if(!valid(selector,key))throw new IOException("Invalid selector or key");
        for(int i=0;i<index;i++)
            if(selectors[i]==selector && keys[i]==key)throw new IOException("Duplicate pose choice");
    }

    public static byte[] packEquipment(byte[] base,long equipment,byte[] alternate) throws IOException {
        return packMany(base,List.of(new Encoded(EQUIPMENT,equipment,alternate)));
    }

    public static byte[] pack(byte[] base,int selector,byte[] alternate) throws IOException {
        if(alternate==null && selector==NONE)return packMany(base,List.of());
        return packMany(base,List.of(new Encoded(selector,0,alternate)));
    }

    public static byte[] packMany(byte[] base,List<Encoded> alternatives) throws IOException {
        if(alternatives==null || alternatives.size()>MAX_CHOICES)throw new IOException("Invalid choice count");
        int count=alternatives.size();
        profile(base,count!=0);
        if(count==0)return base;
        int size=base.length+4+4*count+(count>=4?1:0);
        int[] selectors=new int[count];
        long[] keys=new long[count];
        for(int i=0;i<count;i++){
            Encoded c=alternatives.get(i);
            if(c==null)throw new IOException("Missing pose choice");
            checkChoice(c.selector,c.key,selectors,keys,i);
            selectors[i]=c.selector;
            keys[i]=c.key;
            profile(c.data,true);
            size+=c.data.length+(keyed(c.selector)?Long.BYTES:0);
        }
        if(size>MAX_BYTES)throw new IOException("Pose bundle exceeds budget");
        ByteBuffer out=ByteBuffer.allocate(size);
        if(count==1)out.putInt(PAIR).putShort((short)selectors[0]).putShort((short)base.length);
        else if(count>=4)out.putInt(EXTENDED).putShort((short)base.length).put((byte)count);
        else out.putInt(MULTI).putShort((short)(base.length|(count==3?THIRD:0)));
        for(int i=0;i<count;i++){
            if(count>1)out.putShort((short)selectors[i]);
            if(keyed(selectors[i]))out.putLong(keys[i]);
            if(i<count-1)out.putShort((short)alternatives.get(i).data.length);
        }
        out.put(base);
        for(var c:alternatives)out.put(c.data);
        return out.array();
    }
}
