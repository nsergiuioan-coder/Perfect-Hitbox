package perfecthitbox;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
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

    private static SynchedEntityData.DataItem<Integer> intItem(SynchedEntityData.DataItem<?>[] items,int selector){
        if(selector<PoseBundle.INT_LOW || selector>PoseBundle.INT_LOW+254)return null;
        return field(items,selector-PoseBundle.INT_LOW,EntityDataSerializers.INT,Integer.class);
    }

    // Restrict model keys to simple ASCII resource basenames. Never use a
    // synchronized string as a complete path, namespace or cache filename.
    private static boolean canonical(String value){
        if(value==null || value.isEmpty() || value.length()>64)return false;
        for(int i=0;i<value.length();i++){
            char c=value.charAt(i);
            if(c!='_' && (c<'a' || c>'z') && (c<'0' || c>'9'))return false;
        }
        return true;
    }
    public static Map<Integer,String> names(Mob mob){
        var items=entries(mob);
        Map<Integer,String> names=new LinkedHashMap<>();
        for(int i=first();i<items.length && i<=254;i++){
            var item=field(items,i,EntityDataSerializers.STRING,String.class);
            if(item!=null && canonical(item.getValue()))names.put(i,item.getValue());
        }
        return names;
    }
    public static boolean setName(Mob mob,int id,String value){
        if(!canonical(value) || !detached(mob) || mob.isMultipartEntity())return false;
        var item=field(entries(mob),id,EntityDataSerializers.STRING,String.class);
        if(item==null || !canonical(item.getValue()))return false;
        item.setValue(value);
        return true;
    }
    public static long nameKey(Mob mob,int id){
        var item=field(entries(mob),id,EntityDataSerializers.STRING,String.class);
        return item==null?0:nameKey(item.getValue());
    }
    public static long nameKey(String value){
        if(!canonical(value))return 0;
        long hash=0xcbf29ce484222325L;
        for(int i=0;i<value.length();i++)hash=(hash^value.charAt(i))*0x100000001b3L;
        return hash==0?1:hash;
    }

    /** The shared crouch bit belongs to Entity, outside the mod data range.
     * Use the accessor instead of assuming a registry index or touching any
     * other shared flags. No client-reported bit participates in selection. */
    public static boolean matchShift(Mob mob,int selector,long key){
        if(!mob.isShiftKeyDown())return false;
        if(selector==PoseBundle.SHIFT)return key==0;
        int id=selector-PoseBundle.SHIFT_TEXT;
        return id>=0 && id<=254 && key!=0 && nameKey(mob,id)==key;
    }

    public static boolean canShift(Mob mob){
        return detached(mob) && !mob.isMultipartEntity() && !mob.isShiftKeyDown();
    }

    /** Server selection reads only the current authoritative state. */
    public static boolean flag(Mob mob,int selector){
        if(selector==PoseBundle.NONE)return false;
        if(selector==PoseBundle.BABY)return mob.isBaby();
        if(selector==PoseBundle.NO_AI)return mob.isNoAi();
        if(selector==PoseBundle.BABY_NO_AI)return mob.isBaby() && mob.isNoAi();
        if(selector>=PoseBundle.INT_LOW){
            var item=intItem(entries(mob),selector);
            return item!=null && (item.getValue()&255)==1;
        }
        if(selector>=PoseBundle.FALSE_FLAG){
            var item=booleanItem(entries(mob),selector-PoseBundle.FALSE_FLAG);
            return item!=null && !item.getValue();
        }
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

    /** Preserve boolean priority. All field types share one probe budget.
     * Only probe numeric flags whose original value is exactly zero. */
    public static int[] states(Mob mob){
        if(!prototype(mob))return new int[0];
        var items=entries(mob);
        int[] found=new int[MAX_FLAGS+2];
        int n=0;
        if(canSetBaby(mob))found[n++]=PoseBundle.BABY;
        if(!mob.isMultipartEntity() && !mob.isNoAi())found[n++]=PoseBundle.NO_AI;
        int limit=n+MAX_FLAGS;
        for(int i=first();i<items.length && i<=254 && n<limit;i++){
            var item=booleanItem(items,i);
            if(item!=null)found[n++]=item.getValue()?PoseBundle.FALSE_FLAG+i:i;
        }
        for(int i=first();i<items.length && i<=254 && n<limit;i++){
            int selector=PoseBundle.BYTE_FLAG+i;
            var item=byteItem(items,selector);
            if(item!=null && item.getValue()==0)found[n++]=selector;
        }
        if(!mob.isMultipartEntity())for(int i=first();i<items.length && i<=254 && n<limit;i++){
            int selector=PoseBundle.INT_LOW+i;
            var item=intItem(items,selector);
            if(item!=null && item.getValue()==0)found[n++]=selector;
        }
        return Arrays.copyOf(found,n);
    }

    private static boolean probeInt(Mob mob,int selector,int value){
        if(!detached(mob) || mob.isMultipartEntity())return false;
        var item=intItem(entries(mob),selector);
        if(item==null || item.getValue()!=0)return false;
        item.setValue(value);
        return true;
    }
    /** A second fresh prototype checks whether higher bits change the shape. */
    public static boolean confirmInt(Mob mob,int selector){
        return probeInt(mob,selector,257);
    }

    /** One throwaway client prototype per probe. Multipart entities only
     * permit direct flag writes with no callbacks or dimension refresh. */
    public static boolean enable(Mob mob,int selector){
        if(selector==PoseBundle.BABY_NO_AI)
            return enable(mob,PoseBundle.BABY) && enable(mob,PoseBundle.NO_AI) && mob.isBaby();
        if(selector==PoseBundle.NO_AI){
            // Some renderers suppress shaking or other animation with AI
            // disabled. Use the shared mob flag only on a detached copy.
            if(!detached(mob) || mob.isMultipartEntity() || mob.isNoAi())return false;
            mob.setNoAi(true);
            return mob.isNoAi();
        }
        if(selector==PoseBundle.SHIFT){
            if(!canShift(mob))return false;
            mob.setShiftKeyDown(true);
            return mob.isShiftKeyDown();
        }
        if(selector>=PoseBundle.INT_LOW)return probeInt(mob,selector,1);
        if(selector==PoseBundle.NONE || !prototype(mob))return false;
        if(selector==PoseBundle.BABY){
            if(!canSetBaby(mob))return false;
            mob.setBaby(true);
            return mob.isBaby();
        }
        if(selector>=PoseBundle.FALSE_FLAG){
            var item=booleanItem(entries(mob),selector-PoseBundle.FALSE_FLAG);
            if(item==null || !item.getValue())return false;
            item.setValue(false);
            return true;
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
