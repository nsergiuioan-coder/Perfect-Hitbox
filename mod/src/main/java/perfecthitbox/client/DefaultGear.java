package perfecthitbox.client;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import perfecthitbox.EquipmentKey;

/** Retain registry items only. Do not retain the entity or copy components. */
final class DefaultGear {
    private static final EquipmentSlot[] SLOTS=EquipmentSlot.values();
    private final Item[] items=new Item[SLOTS.length];
    final long key;
    DefaultGear(Mob source){
        for(var slot:SLOTS){
            var stack=source.getItemBySlot(slot);
            if(!stack.isEmpty())items[slot.ordinal()]=stack.getItem();
        }
        key=EquipmentKey.of(source);
        if(key==0)throw new IllegalArgumentException("Unregistered equipment");
    }
    boolean apply(Mob m){
        if(!m.level().isClientSide() || m.isAddedToLevel() || m.isMultipartEntity() ||
                m.isRemoved() || m.isPassenger() || m.isVehicle() || m.level().getEntity(m.getId())==m)return false;
        for(var slot:SLOTS){
            var item=items[slot.ordinal()];
            if(item!=null)m.setItemSlot(slot,new ItemStack(item));
        }
        return key==EquipmentKey.of(m);
    }
}
