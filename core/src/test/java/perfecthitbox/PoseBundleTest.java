package perfecthitbox;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import perfecthitbox.PoseBundle.Encoded;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PoseBundleTest {
    @Test void equipmentRequiresAnExplicitNonemptyKey() throws Exception {
        var wire=PoseBundle.packEquipment(plain(),Long.MIN_VALUE,animated());
        var bundle=PoseBundle.read(wire);
        assertEquals(Long.MIN_VALUE,bundle.equipment());
        assertEquals(PoseBundle.EQUIPMENT,bundle.selector());
        assertTrue(bundle.select(true).moving());
        assertThrows(IOException.class,()->PoseBundle.packEquipment(plain(),0,animated()));
        ByteBuffer.wrap(wire).putLong(8,0);
        assertThrows(IOException.class,()->PoseBundle.read(wire));
        for(int size=8;size<=16;size++){
            byte[] truncated=Arrays.copyOf(wire,size);
            assertThrows(IOException.class,()->PoseBundle.read(truncated));
        }
    }
    private static byte[] plain() throws IOException {
        var frames=new Surface[PoseProfile.FRAMES];
        Arrays.fill(frames,new Surface(new double[]{0,0,0, 1,0,0, 0,1,0},new int[]{0,1,2}));
        return PoseProfile.encode(frames,1,1);
    }

    private static byte[] animated() throws IOException {
        short[][][] frames=new short[PoseProfile.FRAMES][MotionCurves.TICKS][];
        for(var angle:frames)for(int t=0;t<angle.length;t++){
            double z=t/100.;
            var surface=new Surface(new double[]{0,0,z, 1,0,z, 0,1,z, 1,1,z},new int[]{0,1,2, 1,3,2});
            angle[t]=MotionCurves.quantize(surface,1,1);
        }
        return MotionCurves.encode(frames,true,12,0);
    }

    private static byte[] wire(byte[] base,int selector,byte[] alternate){
        return ByteBuffer.allocate(8+base.length+alternate.length).putInt(0x50485831)
            .putShort((short)selector).putShort((short)base.length).put(base).put(alternate).array();
    }

    @Test void plainAndScaledCacheEntriesRemainCompatible() throws IOException {
        for(byte[] bytes:new byte[][]{plain(),PoseProfile.scaled(plain(),31)}){
            assertArrayEquals(bytes,PoseBundle.pack(bytes,PoseBundle.NONE,null));
            var bundle=PoseBundle.read(bytes);
            assertEquals(PoseBundle.NONE,bundle.selector());
            assertNull(bundle.alternate());
            assertSame(bundle.base(),bundle.select(false));
            assertSame(bundle.base(),bundle.select(true));
            assertEquals(PoseProfile.read(bytes).scaleField(),bundle.base().scaleField());
            assertEquals(bundle.base().cost(),bundle.cost());
            assertEquals(1,bundle.faces());
        }
    }

    @Test void selectionPreservesMotionAndChargesBothProfiles() throws IOException {
        byte[] base=plain(),alt=animated();
        for(int selector:new int[]{0,17,254,PoseBundle.BABY,256,273,510}){
            byte[] packed=PoseBundle.pack(base,selector,alt);
            assertArrayEquals(wire(base,selector,alt),packed);
            var bundle=PoseBundle.read(packed);
            assertEquals(selector,bundle.selector());
            assertEquals(3,bundle.faces());
            assertEquals(PoseProfile.read(base).cost()+PoseProfile.read(alt).cost(),bundle.cost());
            assertSame(bundle.base(),bundle.select(false));
            assertSame(bundle.alternate(),bundle.select(true));
            assertTrue(bundle.alternate().moving());
            var ray=new Ray(new Vec(.2,.2,1),new Vec(0,0,-1),2);
            assertEquals(.80,bundle.select(true).distance(ray,1,1,0,0,0,20,1),.001);
            assertEquals(1,bundle.select(false).distance(ray,1,1,0,0,0,20,1),.001);
        }
    }

    @Test void byteFlagsNeverAliasLegacyBooleanOrBabySelectors() throws IOException {
        byte[] base=plain();
        assertEquals(255,PoseBundle.BABY);
        assertEquals(256,PoseBundle.BYTE_FLAG);
        assertEquals(510,PoseBundle.LAST_BYTE_FLAG);
        for(int id:new int[]{0,17,254}){
            var legacy=PoseBundle.read(wire(base,id,base));
            int selector=PoseBundle.BYTE_FLAG+id;
            var paired=PoseBundle.read(PoseBundle.pack(base,selector,base));
            assertEquals(id,legacy.selector());
            assertEquals(id,paired.selector()-PoseBundle.BYTE_FLAG);
            assertTrue(paired.selector()>PoseBundle.BABY);
        }
    }

    @Test void rejectsInvalidSelectorsLengthsAndTruncation() throws IOException {
        byte[] base=plain(),valid=wire(base,0,base);
        for(int selector:new int[]{PoseBundle.NONE,-2,511,767,1023,1279,1285,1535,1791,65535}){
            assertThrows(IOException.class,()->PoseBundle.pack(base,selector,base));
            assertThrows(IOException.class,()->PoseBundle.read(wire(base,selector,base)));
        }
        assertThrows(IOException.class,()->PoseBundle.pack(base,0,null));
        for(int length:new int[]{0,4,7,8,8+base.length,9+base.length})
            assertThrows(IOException.class,()->PoseBundle.read(Arrays.copyOf(valid,length)));
        for(int length:new int[]{0,base.length*2,30001,65535}){
            var corrupt=ByteBuffer.wrap(valid.clone()).putShort(6,(short)length).array();
            assertThrows(IOException.class,()->PoseBundle.read(corrupt));
        }
        assertThrows(IOException.class,()->PoseBundle.read(new byte[PoseBundle.MAX_BYTES+1]));
    }

    @Test void neitherChildCanBeNestedScaledInvalidOrOversized() throws IOException {
        byte[] base=plain();
        for(byte[] invalid:new byte[][]{wire(base,0,base),PoseProfile.scaled(base,4),
                new byte[8],Arrays.copyOf(base,PoseProfile.MAX_BYTES+1)}){
            assertThrows(IOException.class,()->PoseBundle.pack(invalid,0,base));
            assertThrows(IOException.class,()->PoseBundle.pack(base,0,invalid));
            assertThrows(IOException.class,()->PoseBundle.read(wire(invalid,0,base)));
            assertThrows(IOException.class,()->PoseBundle.read(wire(base,0,invalid)));
        }
        assertThrows(IOException.class,()->PoseBundle.pack(new byte[3],PoseBundle.NONE,null));
    }

    @Test void newSelectorsAndLegacyConstructorsRoundTrip() throws IOException {
        byte[] base=plain(),alt=animated();
        assertArrayEquals(base,PoseBundle.packMany(base,List.of()));
        for(int selector:new int[]{512,766,768,1022,1280,1282,1283,PoseBundle.SEATED}){
            var pair=PoseBundle.read(PoseBundle.pack(base,selector,alt));
            assertEquals(selector,pair.selector());
            assertEquals(0,pair.equipment());
            assertEquals(pair,new PoseBundle(pair.base(),selector,pair.alternate()));
        }
        for(int selector:new int[]{PoseBundle.EQUIPMENT,1024,1278,1281,1536,1790}){
            var pair=PoseBundle.read(PoseBundle.packMany(base,List.of(new Encoded(selector,-9,alt))));
            assertEquals(selector,pair.selector());
            assertEquals(-9,pair.equipment());
            assertEquals(pair,new PoseBundle(pair.base(),selector,pair.alternate(),-9));
            assertThrows(IOException.class,()->PoseBundle.pack(base,selector,alt));
        }
    }

    @Test void preservesOrderAndCountsEveryChoiceWithoutCopyingOnLookup() throws IOException {
        byte[] base=plain(),alt=animated();
        var choices=List.of(new Encoded(PoseBundle.EQUIPMENT,33,alt),
                new Encoded(PoseBundle.TEXT+5,7,base),new Encoded(PoseBundle.TEXT+5,8,alt),
                new Encoded(PoseBundle.SHIFT_TEXT+5,7,base),new Encoded(PoseBundle.SHIFT_TEXT+5,8,alt),
                new Encoded(PoseBundle.SHIFT,0,base));
        for(int count=2;count<=PoseBundle.MAX_CHOICES;count++){
            byte[] wire=PoseBundle.packMany(base,choices.subList(0,count));
            var bundle=PoseBundle.read(wire);
            assertEquals(count,bundle.choices().size());
            assertSame(bundle.choices(),bundle.choices());
            assertThrows(UnsupportedOperationException.class,()->bundle.choices().clear());
            assertSame(bundle.base(),bundle.select(false));
            assertSame(bundle.choices().getFirst().profile(),bundle.select(true));
            assertSame(bundle.select(true),bundle.alternate());
            assertEquals(PoseBundle.EQUIPMENT,bundle.selector());
            assertEquals(33,bundle.equipment());
            int faces=bundle.base().faces(),cost=bundle.base().cost();
            for(int i=0;i<count;i++){
                var choice=bundle.choices().get(i);
                var expected=choices.get(i);
                assertEquals(expected.selector(),choice.selector());
                assertEquals(expected.key(),choice.key());
                var profile=PoseProfile.read(expected.data());
                assertEquals(profile.moving(),choice.profile().moving());
                faces+=profile.faces();
                cost+=profile.cost();
            }
            assertEquals(faces,bundle.faces());
            assertEquals(cost,bundle.cost());
        }
    }

    @Test void rejectsExcessDuplicateAndInvalidChoices() throws IOException {
        byte[] base=plain();
        var first=new Encoded(PoseBundle.FALSE_FLAG+1,0,base);
        var second=new Encoded(PoseBundle.INT_LOW+1,0,base);
        var third=new Encoded(PoseBundle.BABY,0,base);
        var fourth=new Encoded(PoseBundle.EQUIPMENT,1,base);
        var ext=PoseBundle.packMany(base,List.of(first,second,third,fourth));
        for(int n:new int[]{0,3,7,255}){
            var invalid=ext.clone();
            invalid[6]=(byte)n;
            assertThrows(IOException.class,()->PoseBundle.read(invalid));
        }
        var excess=java.util.stream.IntStream.range(0,7).mapToObj(i->new Encoded(i,0,base)).toList();
        assertThrows(IOException.class,()->PoseBundle.packMany(base,excess));
        assertThrows(IOException.class,()->PoseBundle.packMany(base,List.of(first,second,first)));
        assertThrows(IOException.class,()->PoseBundle.packMany(base,List.of(fourth,fourth)));
        assertThrows(IOException.class,()->PoseBundle.packMany(base,List.of(first,new Encoded(3,77,base))));
        assertThrows(IOException.class,()->PoseBundle.packMany(base,List.of(first,new Encoded(1024,0,base))));
        byte[] scaled=PoseProfile.scaled(base,3);
        assertThrows(IOException.class,()->PoseBundle.packMany(base,List.of(first,new Encoded(3,0,scaled))));
        byte[] multi=PoseBundle.packMany(base,List.of(first,second,third));
        assertEquals(16+4*base.length,multi.length);
        assertEquals(210077,PoseBundle.MAX_BYTES);
        assertThrows(IOException.class,()->PoseBundle.pack(multi,1,base));
        assertThrows(IOException.class,()->PoseBundle.read(wire(base,1,multi)));
        var duplicate=ByteBuffer.wrap(multi.clone()).putShort(14,(short)first.selector()).array();
        assertThrows(IOException.class,()->PoseBundle.read(duplicate));
        for(int length:new int[]{0,30001,65535}){
            var corrupt=ByteBuffer.wrap(multi.clone()).putShort(12,(short)length).array();
            assertThrows(IOException.class,()->PoseBundle.read(corrupt));
        }
        var keyed=PoseBundle.packMany(base,List.of(fourth,second));
        for(int length=4;length<20;length++){
            var truncated=Arrays.copyOf(keyed,length);
            assertThrows(IOException.class,()->PoseBundle.read(truncated));
        }
        ByteBuffer.wrap(keyed).putLong(8,0);
        assertThrows(IOException.class,()->PoseBundle.read(keyed));
    }
}
