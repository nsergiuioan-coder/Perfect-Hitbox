package phlab;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.*;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.tick.*;
import net.neoforged.neoforge.gametest.*;
import perfecthitbox.Melee;
import perfecthitbox.Variants;

class SyncGrid {
    static final int settle=Integer.getInteger("lab.settle",0);
    static final boolean continuous=Boolean.getBoolean("lab.continuous");
    // Keep the target behind the viewer until the controlled capture starts.
    static final float waitingYaw=continuous?0f:180f;
    static final Gson JSON=new GsonBuilder().serializeNulls().create();
    static final Path dir=Path.of(System.getProperty("lab.sync"));
    static final int[] YAW={0,35,70,-25,115,-127}, HEAD={0,17,34,-12,-32,41}, PITCH={0,5,10,-8,18,-20};
    static final Vec3 direction=Vec3.directionFromRotation(0,180).normalize();

    static void send(String file,Object object)throws Exception{
        Files.writeString(dir.resolve(file+".tmp"),JSON.toJson(object));
        Files.move(dir.resolve(file+".tmp"),dir.resolve(file));
    }
    static String id(Mob m){return BuiltInRegistries.ENTITY_TYPE.getKey(m.getType()).toString();}
    static String problem(Throwable t){
        if(t instanceof java.lang.reflect.InvocationTargetException e && e.getCause()!=null)t=e.getCause();
        return t.toString();
    }
    static Map<String,Object> snapshot(Mob m){
        var r=new LinkedHashMap<String,Object>();
        r.put("id",id(m));r.put("uuid",m.getUUID().toString());r.put("entity",m.getId());r.put("tick",m.tickCount);
        r.put("x",m.getX());r.put("y",m.getY());r.put("z",m.getZ());
        r.put("width",m.getBbWidth());r.put("height",m.getBbHeight());r.put("scale",m.getScale());
        r.put("yaw",m.getYRot());r.put("body",m.yBodyRot);r.put("head",m.yHeadRot);r.put("pitch",m.getXRot());
        r.put("pose",m.getPose().name());r.put("baby",m.isBaby());r.put("alive",m.isAlive());
        r.put("multipart",m.isMultipartEntity());r.put("pickable",m.isPickable());r.put("attackable",m.isAttackable());
        r.put("variant",Variants.identity(m));
        r.put("isPassenger",m.isPassenger());r.put("leftHanded",m.isLeftHanded());
        var vehicle=m.getVehicle();
        if(vehicle!=null){
            var mount=new LinkedHashMap<String,Object>();
            mount.put("type",BuiltInRegistries.ENTITY_TYPE.getKey(vehicle.getType()).toString());
            mount.put("id",vehicle.getId());
            mount.put("shouldRiderSit",vehicle.shouldRiderSit());
            if(vehicle instanceof LivingEntity living){
                mount.put("body",living.yBodyRot);
                mount.put("bodyOld",living.yBodyRotO);
            }
            r.put("vehicle",mount);
        }else r.put("vehicle",null);
        if(!m.level().isClientSide()){
            try{
                var cls=Class.forName("perfecthitbox.EquipmentKey");
                r.put("equipmentKey",cls.getMethod("of",Mob.class).invoke(null,m));
            }catch(ReflectiveOperationException | LinkageError unavailable){}
        }
        var values=new LinkedHashMap<String,Object>();
        try{
            var f=SynchedEntityData.class.getDeclaredField("itemsById");
            f.setAccessible(true);
            for(var item:(SynchedEntityData.DataItem<?>[])f.get(m.getEntityData())){
                if(item==null)continue;
                Object v=item.getValue();
                String key=String.valueOf(item.getAccessor().id());
                if(v instanceof Number n)values.put(key,Double.isFinite(n.doubleValue())?n:n.toString());
                else if(v instanceof Boolean || v instanceof String)values.put(key,v);
                else if(v instanceof Enum<?> a)values.put(key,a.name());
                else if(v instanceof ResourceLocation)values.put(key,v.toString());
            }
        }catch(Exception e){r.put("syncError",problem(e));}
        r.put("synced",values);
        return r;
    }
    static void pose(Mob mob,double x,double y,double z,int i){
        poseAt(mob,x,y,z,i,7*(i+1));
    }
    static void poseAt(Mob mob,double x,double y,double z,int i,int tick){
        mob.tickCount=tick;
        mob.moveTo(x,y,z,YAW[i],PITCH[i]);
        mob.yBodyRotO=mob.yBodyRot=YAW[i];
        mob.yHeadRotO=mob.yHeadRot=YAW[i]+HEAD[i];
        mob.setDeltaMovement(Vec3.ZERO);
    }
    static Vec3 eye(Player player,double x,double y,double z,double w,double h,int j){
        double u=(j%11-5)*.136, v=(j/11+.47)*.106;
        player.moveTo(x+u*w,y+v*h-player.getEyeHeight(),z+5,180,0);
        player.setYRot(180);player.setXRot(0);player.setYHeadRot(180);
        Vec3 eye=player.getEyePosition(1);
        if(eye.distanceToSqr(x+u*w,y+v*h,z+5)>1e-12)throw new IllegalStateException("eye offset");
        return eye;
    }
}

@Mod("phlab")
@GameTestHolder("phlab")
@PrefixGameTestTemplate(false)
public class SyncedServer extends SyncGrid {
    static int stage,state;
    static long due,last;
    static Mob actor;
    static List<String> types;
    static Map<String,Object> row;
    static boolean finished;
    static double x,y,z;
    public SyncedServer(){NeoForge.EVENT_BUS.register(this);}
    @SubscribeEvent public void hold(EntityTickEvent.Pre e){
        if(actor!=null && e.getEntity()==actor && actor.tickCount>=settle)e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public void pace(ServerTickEvent.Post e){
        if(types==null || finished)return;
        long now=System.nanoTime();
        if(last==0 || now-last>100000000)last=now-50000000;
        last+=50000000;
        e.getServer().managedBlock(()->System.nanoTime()>=last);
    }

    // Lab fixture only. Apply selected gear and, for restart comparisons, the explicit age class.
    private static void equipment(ServerLevel level)throws Exception{
        Path request=dir.resolve("equipment"+stage);
        if(!Files.exists(request))return;
        if(!"COMMAND".equals(row.get("finalize")))throw new IllegalStateException("Equipment requires successful spawn finalization");
        Path age=dir.resolve("baby"+stage);
        if(Files.isRegularFile(age)){
            boolean baby=switch(Files.readString(age)){
                case "0" -> false;
                case "1" -> true;
                default -> throw new IllegalArgumentException("Invalid age class");
            };
            if(actor.isBaby()!=baby)actor.setBaby(baby);
            if(actor.isBaby()!=baby)throw new IllegalStateException("Age class changed");
            row.put("replayedBaby",baby);
        }
        var source=TagParser.parseTag(Files.readString(request));
        var gear=new EnumMap<EquipmentSlot,ItemStack>(EquipmentSlot.class);
        slots(level,source,gear,"HandItems",EquipmentSlot.MAINHAND,EquipmentSlot.OFFHAND);
        slots(level,source,gear,"ArmorItems",EquipmentSlot.FEET,EquipmentSlot.LEGS,EquipmentSlot.CHEST,EquipmentSlot.HEAD);
        if(gear.isEmpty())throw new IllegalArgumentException("Expected HandItems or ArmorItems");
        var selected=new CompoundTag();
        for(String key:List.of("HandItems","ArmorItems"))if(source.contains(key))selected.put(key,source.get(key).copy());
        if(source.contains("LeftHanded")){
            if(!source.contains("LeftHanded",Tag.TAG_BYTE))throw new IllegalArgumentException("Expected byte for LeftHanded");
            actor.setLeftHanded(source.getBoolean("LeftHanded"));
            if(actor.isLeftHanded()!=source.getBoolean("LeftHanded"))throw new IllegalStateException("Hand mismatch");
            selected.putBoolean("LeftHanded",actor.isLeftHanded());
        }
        row.put("equipmentReplay",selected.toString());
        gear.forEach((slot,stack)->actor.setItemSlot(slot,stack.copy()));
        for(var item:gear.entrySet()){
            if(!ItemStack.matches(actor.getItemBySlot(item.getKey()),item.getValue()))
                throw new IllegalStateException("Equipment not applied: "+item.getKey());
        }
        actor.refreshDimensions();
        row.put("equipped",snapshot(actor));
    }

    private static void slots(ServerLevel level,CompoundTag source,Map<EquipmentSlot,ItemStack> gear,String key,EquipmentSlot... slots){
        if(!source.contains(key))return;
        var items=source.getList(key,Tag.TAG_COMPOUND);
        if(items.size()!=slots.length)throw new IllegalArgumentException("Invalid "+key+" length");
        for(int i=0;i<slots.length;i++){
            var tag=items.getCompound(i);
            gear.put(slots[i],tag.isEmpty()?ItemStack.EMPTY:ItemStack.parse(level.registryAccess(),tag)
                .orElseThrow(()->new IllegalArgumentException("Invalid item: "+tag)));
        }
    }

    private static void create(ServerLevel level)throws Exception{
        String type=types.get(stage);
        ResourceLocation key=ResourceLocation.parse(type);
        if(!BuiltInRegistries.ENTITY_TYPE.containsKey(key))throw new IllegalArgumentException("Unregistered "+type);
        var factory=BuiltInRegistries.ENTITY_TYPE.get(key);
        long seed=Long.getLong("lab.seed")+stage;
        actor=(Mob)factory.create(level);
        actor.moveTo(x,y,z,0,0);
        actor.getRandom().setSeed(seed);
        row.put("seed",seed);row.put("created",snapshot(actor));
        row.put("finalize","disabled");
        if(Boolean.getBoolean("lab.finalize")){
            try{
                EventHooks.finalizeMobSpawn(actor,level,level.getCurrentDifficultyAt(actor.blockPosition()),MobSpawnType.COMMAND,null);
                row.put("finalize","COMMAND");
            }catch(RuntimeException|LinkageError|StackOverflowError failure){
                row.put("finalize","fallback: "+problem(failure));
                actor.discard();
                actor=(Mob)factory.create(level);
                actor.getRandom().setSeed(seed);
            }
        }
        actor.moveTo(x,y,z,0,0);
        actor.yHeadRot=actor.yBodyRot=actor.yHeadRotO=actor.yBodyRotO=0;
        actor.setNoGravity(true);actor.setNoAi(true);actor.setPersistenceRequired();
        actor.setDeltaMovement(Vec3.ZERO);
        actor.refreshDimensions();
        row.put("finalized",snapshot(actor));
        equipment(level);
        if(!level.tryAddFreshEntityWithPassengers(actor) || !actor.isAddedToLevel())throw new IllegalStateException("spawn denied");
        row.put("spawn",snapshot(actor));
        try{
            var tag=new CompoundTag();
            actor.saveWithoutId(tag);
            row.put("spawnNbt",tag.toString());
        }catch(Exception|LinkageError|StackOverflowError failure){row.put("nbtError",problem(failure));}
        row.put("complexSpawn",actor instanceof net.neoforged.neoforge.entity.IEntityWithComplexSpawn);
        send("actor"+stage,row.get("spawn"));
    }

    // Lab only. Run the same server selection twice on the same actor,
    // suppressing only the optional second pose for the control ray.
    @SuppressWarnings("unchecked")
    private static void control(ServerPlayer player,List<Map<String,Object>> rows)throws Exception{
        var field=perfecthitbox.PoseSync.class.getDeclaredField("poses");
        field.setAccessible(true);
        var poses=(Map<ResourceLocation,Object>)field.get(null);
        var id=BuiltInRegistries.ENTITY_TYPE.getKey(actor.getType());
        var full=poses.get(id);
        if(full==null)return;
        var cls=full.getClass();
        int selector=(int)cls.getMethod("selector").invoke(full);
        if(selector<0)return;
        var type=perfecthitbox.PoseProfile.class;
        var plain=cls.getConstructor(type,int.class,type).newInstance(cls.getMethod("base").invoke(full),-1,null);
        var range=player.getAttribute(Attributes.ENTITY_INTERACTION_RANGE);
        poses.put(id,plain);
        try{
            for(int i=0;i<6;i++){
                pose(actor,x,y,z,i);
                double w=actor.getBbWidth(),h=actor.getBbHeight(),reach=12+4*(i%3);
                range.setBaseValue(range.getBaseValue()+reach-player.entityInteractionRange());
                StringBuilder mask=new StringBuilder();
                int blocked=0;
                for(int j=0;j<121;j++){
                    eye(player,x,y,z,w,h,j);
                    var target=Melee.nearest(player);
                    boolean hit=target!=null && Melee.root(target.entity())==actor;
                    if(target!=null && !hit)blocked++;
                    mask.append(hit?'1':'0');
                }
                rows.get(i).put("baseMask",mask.toString());
                rows.get(i).put("baseOther",blocked);
            }
        }finally{poses.put(id,full);}
    }

    private static void grid(ServerPlayer player)throws Exception{
        if(!Boolean.getBoolean("lab.solo")){measureGrid(player);return;}
        // Shape-only lab control. Preserve attachments, actor state and
        // geometry. Restore other actors before the next game tick.
        var hidden=new ArrayList<Mob>();
        var ids=new ArrayList<String>();
        try{
            for(var entity:player.serverLevel().getAllEntities()){
                if(entity instanceof Mob other && other!=actor && !other.isInvisible()){
                    hidden.add(other);
                    ids.add(BuiltInRegistries.ENTITY_TYPE.getKey(other.getType()).toString());
                    other.setInvisible(true);
                }
            }
            row.put("hiddenDuringGrid",ids);
            measureGrid(player);
        }finally{
            for(Mob other:hidden)other.setInvisible(false);
        }
    }

    private static void measureGrid(ServerPlayer player)throws Exception{
        var range=player.getAttribute(Attributes.ENTITY_INTERACTION_RANGE);
        double initial=range.getBaseValue();
        var rows=new ArrayList<Map<String,Object>>();
        row.put("poses",rows);
        Vec3 home=player.position();
        try{
            for(int i=0;i<6;i++){
                pose(actor,x,y,z,i);
                double w=actor.getBbWidth(),h=actor.getBbHeight(),reach=12+4*(i%3);
                range.setBaseValue(range.getBaseValue()+reach-player.entityInteractionRange());
                if(Math.abs(player.entityInteractionRange()-reach)>1e-6)throw new IllegalStateException("reach");
                var record=new LinkedHashMap<String,Object>();
                rows.add(record);
                record.put("before",snapshot(actor));record.put("reach",reach);record.put("pose",i);
                StringBuilder mask=new StringBuilder(),box=new StringBuilder();
                int blocked=0;
                for(int j=0;j<121;j++){
                    var eye=eye(player,x,y,z,w,h,j);
                    if(j==0 || j==120)record.put("eye"+j,List.of(eye.x,eye.y,eye.z));
                    var nearest=Melee.nearest(player);
                    boolean hit=nearest!=null && Melee.root(nearest.entity())==actor;
                    if(nearest!=null&&!hit)blocked++;
                    mask.append(hit?'1':'0');
                    box.append(actor.getBoundingBox().clip(eye,eye.add(direction.scale(reach))).isPresent()?'1':'0');
                }
                record.put("mask",mask.toString());record.put("box",box.toString());record.put("other",blocked);
                if(Boolean.getBoolean("lab.expand")){
                    // Cast the inverse-scaled ray about the center of the native box.
                    // No change to mob state, reach in world units or product code.
                    var center=actor.getBoundingBox().getCenter();
                    for(int percent:new int[]{0,2,5,10}){
                        double factor=1+percent/100., distance=reach/factor;
                        range.setBaseValue(range.getBaseValue()+distance-player.entityInteractionRange());
                        if(Math.abs(player.entityInteractionRange()-distance)>1e-6)throw new IllegalStateException("scaled reach");
                        StringBuilder bigger=new StringBuilder(),plain=new StringBuilder();
                        for(int j=0;j<121;j++){
                            var ray=eye(player,x,y,z,w,h,j).subtract(center).scale(1/factor).add(center);
                            player.moveTo(ray.x,ray.y-player.getEyeHeight(),ray.z,180,0);
                            var chosen=Melee.nearest(player);
                            bigger.append(chosen!=null && Melee.root(chosen.entity())==actor?'1':'0');
                            plain.append(actor.getBoundingBox().clip(ray,ray.add(direction.scale(distance))).isPresent()?'1':'0');
                        }
                        record.put("expand"+percent,bigger.toString());record.put("native"+percent,plain.toString());
                    }
                }
                record.put("after",snapshot(actor));
            }
            if(Boolean.getBoolean("lab.control"))control(player,rows);
        }finally{
            player.moveTo(home.x,home.y,home.z,waitingYaw,0);
            range.setBaseValue(initial);
        }
    }

    private static void complete(GameTestHelper h)throws Exception{
        if(actor!=null){
            try{
                row.put("end",snapshot(actor));
                for(Entity e:actor.getSelfAndPassengers().toList())e.discard();
            }finally{actor.discard();actor=null;}
        }
        send("server"+stage+".json",row);
        if(++stage==types.size()){
            send("complete",stage);
            finished=true;h.succeed();
        }else{state=1;due=h.getTick()+2;}
    }

    @GameTest(template="empty",timeoutTicks=30000)
    public static void validate(GameTestHelper h)throws Exception{
        if(!FMLEnvironment.dist.isDedicatedServer())throw new AssertionError();
        var level=h.getLevel();
        var server=level.getServer();
        var anchor=h.absolutePos(new BlockPos(2,45,2));
        var origin=Boolean.getBoolean("lab.nearOrigin")?new BlockPos(0,anchor.getY(),0):anchor;
        x=origin.getX()+.5;y=origin.getY();z=origin.getZ()+.5;
        send("origin",List.of(x,y,z));
        for(int cx=(origin.getX()-24)>>4;cx<=(origin.getX()+24)>>4;cx++)
            for(int cz=(origin.getZ()-26)>>4;cz<=(origin.getZ()+22)>>4;cz++)
                level.setChunkForced(cx,cz,true);
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,server);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,server);
        types=Files.readAllLines(dir.resolve("ids"));
        server.getConnection().startTcpServerListener(java.net.InetAddress.getByName("127.0.0.1"),Integer.getInteger("lab.port"));
        send("listen",true);
        h.onEachTick(()->{
            if(finished)return;
            try{
                if(Files.exists(dir.resolve("abort")))throw new IllegalStateException("Client exited");
                if(level.players().isEmpty())return;
                ServerPlayer player=level.players().getFirst();
                if(state==-1){
                    boolean ready=true;
                    for(String file:Files.readAllLines(dir.resolve("missing"))){
                        if(!Files.isRegularFile(Path.of("config/perfecthitbox",System.getProperty("lab.generation","poses-v14"),file)))ready=false;
                    }
                    if(!ready && h.getTick()<due)return;
                    server.getPlayerList().getOps().remove(player.getGameProfile());
                    server.getPlayerList().sendPlayerPermissionLevel(player);
                    if(!ready || player.hasPermissions(4))throw new AssertionError("Profile import failed");
                    System.out.println("SYNC_IMPORT completed and permissions reset");
                    state=1;due=h.getTick()+20;
                    return;
                }
                if(player.hasPermissions(4))throw new AssertionError("Unexpected admin");
                if(state==0){
                    level.setBlockAndUpdate(origin.offset(0,-1,12),Blocks.STONE.defaultBlockState());
                    player.setGameMode(GameType.CREATIVE);
                    player.connection.teleport(x,y,z+12,waitingYaw,0);
                    state=1;due=h.getTick()+40;
                    if(Boolean.getBoolean("lab.import")){
                        if(!"DevPlayer".equals(player.getGameProfile().getName()) ||
                            !(player.connection.getRemoteAddress() instanceof java.net.InetSocketAddress endpoint) ||
                            !endpoint.getAddress().isLoopbackAddress() || server.isSingleplayerOwner(player.getGameProfile()))
                            throw new AssertionError("Unexpected peer");
                        server.getPlayerList().getOps().add(new net.minecraft.server.players.ServerOpListEntry(player.getGameProfile(),4,false));
                        server.getPlayerList().sendPlayerPermissionLevel(player);
                        state=-1;due=h.getTick()+2400;
                    }
                }else if(state==1 && h.getTick()>=due){
                    row=new LinkedHashMap<>();row.put("id",types.get(stage));row.put("index",stage);
                    System.out.println("SYNC_CASE "+stage+" "+types.get(stage));
                    try{create(level);state=2;due=h.getTick()+80;}
                    catch(Exception|AssertionError|LinkageError|StackOverflowError e){row.put("error",problem(e));complete(h);}
                }else if(state==2 && Files.exists(dir.resolve("seen"+stage)) && actor.tickCount>=settle){
                    try{
                        if(actor.isRemoved() || !actor.isAlive())throw new IllegalStateException("removed during settle");
                        row.put("beforeRender",snapshot(actor));
                        grid(player);
                        send("grid"+stage,row.get("poses"));
                        state=3;due=h.getTick()+400;
                    }catch(Exception|AssertionError|LinkageError|StackOverflowError e){row.put("error",problem(e));complete(h);}
                }else if(state==3 && Files.exists(dir.resolve("client"+stage+".json"))){
                    row.put("afterRender",snapshot(actor));
                    complete(h);
                }else if(state>1 && h.getTick()>=due){
                    row.put("error",state==2?"no matching client entity":"render timeout");complete(h);
                }
            }catch(Exception e){throw new IllegalStateException(e);}
        });
    }
}
