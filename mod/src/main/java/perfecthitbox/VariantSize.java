package perfecthitbox;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Mob;
import perfecthitbox.mixin.SyncedFields;

/** Some registry variants change the rendered size and the physical dimensions
 * by different factors. Group them by exact dimensions on detached copies.
 * The server only reads its own box, never registry IDs from a client. */
public final class VariantSize {
    private static final int MAX_FIELDS=2, MAX_ENTRIES=32, MAX_PROBES=4;
    private final int index;
    private final Holder.Reference<?> original, replacement;
    private final long key;

    private VariantSize(int index,Holder.Reference<?> original,Holder.Reference<?> replacement,long key){
        this.index=index;
        this.original=original;
        this.replacement=replacement;
        this.key=key;
    }

    public long key(){return key;}
    public static long key(Mob mob){return pack(mob.getBbWidth(),mob.getBbHeight());}
    private static long pack(float width,float height){
        if(!(width>0 && height>0 && Float.isFinite(width+height)))return 0;
        return (long)Float.floatToIntBits(width)<<32 | Integer.toUnsignedLong(Float.floatToIntBits(height));
    }
    private static long detachedKey(Mob m){
        var dimensions=m.getDimensions(m.getPose());
        return pack(dimensions.width(),dimensions.height());
    }
    private static boolean detached(Mob m){
        return m!=null && m.level().isClientSide() && !m.isAddedToLevel() && !m.isRemoved() &&
            !m.isMultipartEntity() && !m.isPassenger() && !m.isVehicle() && m.level().getEntity(m.getId())!=m;
    }
    private static SynchedEntityData.DataItem<?>[] entries(Mob m){
        return ((SyncedFields)(Object)m.getEntityData()).perfecthitbox$items();
    }
    @SuppressWarnings("unchecked")
    private static SynchedEntityData.DataItem<Holder<?>> field(Mob m,int index,Holder.Reference<?> original){
        var items=entries(m);
        if(index>=items.length || items[index]==null || items[index].getAccessor().id()!=index ||
            items[index].getValue()!=original)return null;
        return (SynchedEntityData.DataItem<Holder<?>>)items[index];
    }

    public boolean apply(Mob m){
        if(!detached(m))return false;
        var slot=field(m,index,original);
        if(slot==null)return false;
        slot.setValue(replacement);
        return detachedKey(m)==key;
    }

    public static List<VariantSize> candidates(Mob prototype){
        if(!detached(prototype))return List.of();
        var items=entries(prototype);
        var result=new ArrayList<VariantSize>();
        var seen=new HashSet<Long>();
        long base=detachedKey(prototype);
        if(base==0)return List.of();
        seen.add(base);
        int fields=0;
        int first=SyncedFields.perfecthitbox$registry().getLastIdFor(Mob.class)+1;
        for(int i=first;i<items.length && fields<MAX_FIELDS;i++){
            if(items[i]==null || !(items[i].getValue() instanceof Holder.Reference<?> current) ||
                    !current.isBound())continue;
            fields++;
            try{
                var registry=prototype.registryAccess().registry(current.key().registryKey()).orElse(null);
                if(registry==null || registry.getHolder(current.key().location()).orElse(null)!=current)continue;
                if(!(prototype.getType().create(prototype.level()) instanceof Mob probe) ||
                    !detached(probe) || detachedKey(probe)!=base)continue;
                var slot=field(probe,i,current);
                if(slot==null)continue;
                // Never invoke spawn, refreshDimensions, data callbacks or network writes.
                var variants=registry.holders().limit(MAX_ENTRIES).iterator();
                while(variants.hasNext()){
                    var variant=variants.next();
                    if(variant==current || !variant.isBound())continue;
                    slot.setValue(variant);
                    long key=detachedKey(probe);
                    if(key!=0 && seen.add(key)){
                        result.add(new VariantSize(i,current,variant,key));
                        if(result.size()==MAX_PROBES)return result;
                    }
                }
            }catch(RuntimeException | LinkageError unsupported){
                // A custom dimension function may require a fully spawned mob.
            }
        }
        return result;
    }
}
