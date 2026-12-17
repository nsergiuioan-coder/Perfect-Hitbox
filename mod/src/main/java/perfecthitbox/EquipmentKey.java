package perfecthitbox;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;

/** Stable across registry remapping. The fingerprint is a cache selector,
 * never an authority token. No NBT, custom names or inventory data. */
public final class EquipmentKey {
    private static final EquipmentSlot[] SLOTS=EquipmentSlot.values();
    private EquipmentKey(){}
    private static long step(long hash,int c){return (hash^c)*0x100000001b3L;}
    private static long mix(long hash,String s){
        for(int i=0;i<s.length();i++)hash=step(hash,s.charAt(i));
        return step(hash,0);
    }
    public static long of(Mob mob){
        long hash=0xcbf29ce484222325L;
        boolean any=false;
        for(var slot:SLOTS){
            var stack=mob.getItemBySlot(slot);
            if(stack.isEmpty())continue;
            var id=BuiltInRegistries.ITEM.getKey(stack.getItem());
            if(id==null)return 0;
            hash=mix(mix(step(hash,slot.ordinal()+1),id.getNamespace()),id.getPath());
            any=true;
        }
        if(!any)return 0;
        hash=step(step(hash,mob.isBaby()?1:0),mob.isLeftHanded()?1:0);
        return hash==0?1:hash;
    }
}
