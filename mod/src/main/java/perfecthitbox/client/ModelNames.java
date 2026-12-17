package perfecthitbox.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.Mob;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import perfecthitbox.ModelScale;
import perfecthitbox.PoseBundle;

/** Candidate synchronized names backed by related models in the active packs. */
@EventBusSubscriber(modid="perfecthitbox",value=Dist.CLIENT)
public record ModelNames(int id,String name,boolean shifted) {
    public ModelNames(int id,String name){this(id,name,false);}
    boolean apply(Mob mob){
        return ModelScale.setName(mob,id,name) &&
            (!shifted || ModelScale.enable(mob,PoseBundle.SHIFT));
    }
    private static final int LIMIT=3;
    private static final Pattern FILE=Pattern.compile("geo/([a-z0-9_]{1,64})\\.geo\\.json");
    private static final Pattern SUFFIX=Pattern.compile("_[0-9]+$");
    private static final List<String> TEXTURES=List.of("textures/entities/","textures/entity/","textures/");
    private static volatile Map<ResourceLocation,List<String>> families=Map.of();

    private static ResourceLocation family(String namespace,String name){
        String base=SUFFIX.matcher(name).replaceFirst("");
        return base.isEmpty()?null:ResourceLocation.fromNamespaceAndPath(namespace,base);
    }

    // Enumerate only geo/ once per resource reload on the preparation worker.
    // Keep names, never the resources, packs, entities or renderers.
    @SubscribeEvent public static void register(RegisterClientReloadListenersEvent event){
        event.registerReloadListener(new SimplePreparableReloadListener<Map<ResourceLocation,List<String>>>(){
            @Override protected Map<ResourceLocation,List<String>> prepare(ResourceManager manager,ProfilerFiller profiler){
                Map<ResourceLocation,List<String>> result=new HashMap<>();
                for(var file:manager.listResources("geo",r->r.getPath().endsWith(".geo.json")).keySet()){
                    var match=FILE.matcher(file.getPath());
                    if(!match.matches())continue;
                    String name=match.group(1);
                    var key=family(file.getNamespace(),name);
                    if(key!=null)result.computeIfAbsent(key,unused->new ArrayList<>()).add(name);
                }
                result.values().removeIf(names->names.size()<2);
                result.values().forEach(names->names.sort(String::compareTo));
                return result;
            }
            @Override protected void apply(Map<ResourceLocation,List<String>> index,ResourceManager manager,ProfilerFiller profiler){
                families=index;
            }
        });
    }

    private static boolean textured(ResourceManager manager,String namespace,String name){
        for(var path:TEXTURES){
            var file=ResourceLocation.fromNamespaceAndPath(namespace,path+name+".png");
            if(manager.getResource(file).isPresent())return true;
        }
        return false;
    }

    public static List<ModelNames> candidates(Minecraft mc,Mob prototype){
        var index=families;
        if(index.isEmpty() || prototype.isMultipartEntity() || prototype.isAddedToLevel())return List.of();
        var type=BuiltInRegistries.ENTITY_TYPE.getKey(prototype.getType());
        if(type==null)return List.of();
        String namespace=type.getNamespace();
        var manager=mc.getResourceManager();
        List<ModelNames> result=new ArrayList<>(LIMIT);
        for(var entry:ModelScale.names(prototype).entrySet()){
            String current=entry.getValue();
            var key=family(namespace,current);
            if(key==null)continue;
            var siblings=index.get(key);
            if(siblings==null || !siblings.contains(current))continue;
            boolean checkTexture=textured(manager,namespace,current);
            for(String name:siblings){
                if(current.equals(name) || (checkTexture && !textured(manager,namespace,name)))continue;
                result.add(new ModelNames(entry.getKey(),name));
                if(result.size()==LIMIT)return result;
            }
        }
        return result;
    }
}
