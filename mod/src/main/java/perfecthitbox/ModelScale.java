package perfecthitbox;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.network.syncher.EntityDataSerializer;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import perfecthitbox.mixin.SyncedFields;

/** Read the actual declared field only. Do not construct an untyped accessor
 * from a received index, consume dirty flags or initialize entity data. */
public final class ModelScale {
    private static final int MAX_FLAGS=12;
    private ModelScale(){}
    private static int first(){
        return SyncedFields.perfecthitbox$registry().getLastIdFor(Mob.class)+1;
    }
    private static SynchedEntityData.DataItem<?>[] entries(Mob mob){
        return ((SyncedFields)(Object)mob.getEntityData()).perfecthitbox$items();
    }
    private static double read(SynchedEntityData.DataItem<?>[] values,int id){
        if(id<first() || id>254 || id>=values.length)return Double.NaN;
        var item=values[id];
        if(item==null || item.getAccessor().id()!=id ||
            item.getAccessor().serializer()!=EntityDataSerializers.FLOAT ||
            !(item.getValue() instanceof Float value) || !(value>=1.0/64 && value<=64))return Double.NaN;
        return value;
    }
    public static double value(Mob mob,int id){
        return id<0?1:read(entries(mob),id);
    }
    public static boolean canVary(Mob mob){
        var items=entries(mob);
        for(int i=first();i<items.length;i++){
            if(items[i]!=null && items[i].getAccessor().serializer()==EntityDataSerializers.FLOAT)return true;
        }
        return false;
    }
    public static Map<Integer,Double> candidates(Mob mob){
        var items=entries(mob);
        Map<Integer,Double> result=new HashMap<>();
        for(int i=first();i<items.length;i++){
            double value=read(items,i);
            if(Double.isFinite(value))result.put(i,value);
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private static <T> SynchedEntityData.DataItem<T> field(SynchedEntityData.DataItem<?>[] items,int id,
            EntityDataSerializer<T> serializer,Class<T> type){
        if(id<first() || id>254 || id>=items.length)return null;
        var item=items[id];
        if(item==null || item.getAccessor().id()!=id ||
           item.getAccessor().serializer()!=serializer || !type.isInstance(item.getValue()))return null;
        return (SynchedEntityData.DataItem<T>)item;
    }

    private static SynchedEntityData.DataItem<Boolean> booleanItem(SynchedEntityData.DataItem<?>[] items,int id){
        return field(items,id,EntityDataSerializers.BOOLEAN,Boolean.class);
    }

    private static SynchedEntityData.DataItem<Byte> byteItem(SynchedEntityData.DataItem<?>[] items,int selector){
        if(selector<PoseBundle.BYTE_FLAG || selector>PoseBundle.LAST_BYTE_FLAG)return null;
        return field(items,selector-PoseBundle.BYTE_FLAG,EntityDataSerializers.BYTE,Byte.class);
    }

    /** Server selection reads only the current authoritative state. */
    public static boolean flag(Mob mob,int selector){
        if(selector==PoseBundle.NONE)return false;
        if(selector==PoseBundle.BABY)return mob.isBaby();
        if(selector>=PoseBundle.BYTE_FLAG){
            var item=byteItem(entries(mob),selector);
            return item!=null && (item.getValue()&1)!=0;
        }
        var item=booleanItem(entries(mob),selector);
        return item!=null && item.getValue();
    }

    private static boolean detached(Entity e){
        return e.level()!=null && e.level().isClientSide() && !e.isAddedToLevel() &&
            !e.isRemoved() && !e.isPassenger() && !e.isVehicle() && e.level().getEntity(e.getId())!=e;
    }
    private static boolean prototype(Mob mob){
        if(!detached(mob))return false;
        if(!mob.isMultipartEntity())return true;
        var parts=mob.getParts();
        if(parts==null || parts.length==0)return false;
        for(var part:parts){
            if(part==null || part.getParent()!=mob || part.level()!=mob.level() || !detached(part))return false;
        }
        return true;
    }
    private static boolean canSetBaby(Mob mob){
        if(mob.isMultipartEntity() || mob.isBaby())return false;
        try{
            return mob.getClass().getMethod("setBaby",boolean.class).getDeclaringClass()!=Mob.class;
        }catch(NoSuchMethodException | SecurityException | LinkageError ignored){return false;}
    }

    /** Preserve existing boolean priority and share the same probe budget
     * with byte fields. Never reinterpret a nonzero byte on a prototype. */
    public static int[] states(Mob mob){
        if(!prototype(mob))return new int[0];
        var items=entries(mob);
        int[] found=new int[MAX_FLAGS+1];
        int n=0;
        if(canSetBaby(mob))found[n++]=PoseBundle.BABY;
        int limit=n+MAX_FLAGS;
        for(int i=first();i<items.length && i<=254 && n<limit;i++){
            var item=booleanItem(items,i);
            if(item!=null && !item.getValue())found[n++]=i;
        }
        for(int i=first();i<items.length && i<=254 && n<limit;i++){
            int selector=PoseBundle.BYTE_FLAG+i;
            var item=byteItem(items,selector);
            if(item!=null && item.getValue()==0)found[n++]=selector;
        }
        return Arrays.copyOf(found,n);
    }

    /** One throwaway client prototype per probe. Multipart entities only
     * permit direct flag writes with no callbacks or dimension refresh. */
    public static boolean enable(Mob mob,int selector){
        if(selector==PoseBundle.NONE || !prototype(mob))return false;
        if(selector==PoseBundle.BABY){
            if(!canSetBaby(mob))return false;
            mob.setBaby(true);
            return mob.isBaby();
        }
        if(selector>=PoseBundle.BYTE_FLAG){
            var item=byteItem(entries(mob),selector);
            if(item==null || item.getValue()!=0)return false;
            item.setValue((byte)1);
            return true;
        }
        var item=booleanItem(entries(mob),selector);
        if(item==null || item.getValue())return false;
        item.setValue(true);
        return true;
    }
}
