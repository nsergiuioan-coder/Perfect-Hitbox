package perfecthitbox.client;

import net.minecraft.client.Minecraft;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import perfecthitbox.client.mixin.EquipmentAccess;

/** Probe equipment on a disposable client prototype. Never finalize a spawn:
 * that hook can add passengers and other entities to the level. */
final class EquipmentProbe {
    private EquipmentProbe(){}
    private static final EquipmentSlot[] SLOTS=EquipmentSlot.values();
    private static final ClassValue<Boolean> CUSTOM=new ClassValue<>(){
        @Override protected Boolean computeValue(Class<?> type){
            try{
                // Only Entity's own generator is known to belong to this copy.
                if(type.getMethod("getRandom").getDeclaringClass()!=Entity.class)return false;
                for(Class<?> c=type;c!=null && c!=Mob.class;c=c.getSuperclass()){
                    try{
                        c.getDeclaredMethod("populateDefaultEquipmentSlots",RandomSource.class,DifficultyInstance.class);
                        return true;
                    }catch(NoSuchMethodException inherited){
                        // A shared superclass can supply the equipment.
                    }
                }
            }catch(NoSuchMethodException | RuntimeException | LinkageError unavailable){
                return false;
            }
            return false;
        }
    };

    static boolean candidate(Mob prototype){
        try{
            var mc=Minecraft.getInstance();
            return prototype!=null && mc.isSameThread() && mc.level!=null && prototype.level()==mc.level &&
                !prototype.isAddedToLevel() && !prototype.isRemoved() && !prototype.isMultipartEntity() &&
                !prototype.isPassenger() && !prototype.isVehicle() && !prototype.isBaby() &&
                prototype instanceof EquipmentAccess && CUSTOM.get(prototype.getClass());
        }catch(RuntimeException | LinkageError unavailable){return false;}
    }

    /** Use a fresh copy per seed. A failed copy may be partially equipped and
     * must be discarded by the caller. */
    static boolean apply(Mob m,int seed){
        if(!candidate(m))return false;
        try{
            var level=m.level();
            var difficulty=level.getCurrentDifficultyAt(m.blockPosition());
            // Some implementations ignore the argument and use this.random.
            var random=m.getRandom();
            if(random==level.getRandom())return false;
            random.setSeed(seed);
            ((EquipmentAccess)m).perfecthitbox$populateEquipment(random,difficulty);
            if(!candidate(m))return false;
            for(var slot:SLOTS)if(!m.getItemBySlot(slot).isEmpty())return true;
        }catch(RuntimeException | LinkageError unsupported){
            // Server-only overrides can fail on a detached client entity.
        }
        return false;
    }
}
