package perfecthitbox;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Mob;
import perfecthitbox.mixin.SyncedFields;

/** Read the actual declared field only. Do not construct an untyped accessor
 * from a received index, consume dirty flags or initialize entity data. */
public final class ModelScale {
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
}
