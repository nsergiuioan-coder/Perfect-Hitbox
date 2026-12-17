package phlab;

import java.net.InetSocketAddress;
import java.nio.file.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.*;

@Mod("phlab")
@GameTestHolder("phlab")
@PrefixGameTestTemplate(false)
public class CalibrateServer {
    private static final Path dir=Path.of(System.getProperty("lab.sync"));
    private static final String user=System.getProperty("lab.user");
    private static List<String> cases;
    private static ServerPlayer operator;
    private static long deadline,due,spawned;
    private static int stage,state;
    private static boolean finished;
    private static Mob mob;
    private static Vec3 center;

    public CalibrateServer(){NeoForge.EVENT_BUS.register(this);}

    @SubscribeEvent(priority=EventPriority.LOWEST) public void pace(ServerTickEvent.Post event){
        if(cases==null || finished)return;
        long now=System.nanoTime();
        if(deadline==0 || now-deadline>100000000L)deadline=now-50000000L;
        deadline+=50000000L;
        event.getServer().managedBlock(()->System.nanoTime()>=deadline);
    }

    private static void pose(){
        mob.setPos(center.x,center.y,center.z);
        mob.setDeltaMovement(Vec3.ZERO);
        mob.setYRot(180);mob.setXRot(0);
        mob.yHeadRot=mob.yBodyRot=mob.yHeadRotO=mob.yBodyRotO=180;
    }

    @GameTest(template="empty",timeoutTicks=12000)
    public static void calibrate(GameTestHelper h)throws Exception{
        if(!FMLEnvironment.dist.isDedicatedServer())throw new AssertionError("Dedicated server required");
        var level=h.getLevel();
        var server=level.getServer();
        var players=server.getPlayerList();
        var o=h.absolutePos(new BlockPos(2,30,2));
        for(int x=(o.getX()-2)>>4;x<=(o.getX()+2)>>4;x++)
            for(int z=o.getZ()>>4;z<=(o.getZ()+22)>>4;z++)level.setChunkForced(x,z,true);
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,server);
        cases=Files.readAllLines(dir.resolve("cases"));
        server.getConnection().startTcpServerListener(java.net.InetAddress.getByName("127.0.0.1"),Integer.getInteger("lab.port"));
        Files.writeString(dir.resolve("listen"),"ready");
        h.onEachTick(()->{
            if(finished)return;
            try {
                if(Files.exists(dir.resolve("abort")))throw new IllegalStateException("Client aborted");
                if(level.players().isEmpty() && operator==null)return;
                if(level.players().size()!=1 || players.getPlayerCount()!=1)throw new AssertionError("Isolated player required");
                var player=level.players().getFirst();
                var profile=player.getGameProfile();
                if(state==0){
                    if(!user.equals(profile.getName()) || player.hasPermissions(4) || server.isSingleplayerOwner(profile)
                        || !(player.connection.getRemoteAddress() instanceof InetSocketAddress endpoint)
                        || !endpoint.getAddress().isLoopbackAddress())throw new AssertionError("Unexpected peer");
                    operator=player;
                    level.setBlockAndUpdate(o.below(),Blocks.STONE.defaultBlockState());
                    player.setGameMode(GameType.CREATIVE);
                    player.connection.teleport(o.getX()+.5,o.getY(),o.getZ()+.5,0,0);
                    players.getOps().add(new ServerOpListEntry(profile,4,false));
                    players.sendPlayerPermissionLevel(player);
                    System.out.println("CAL_ADMIN assigned="+server.getProfilePermissions(profile));
                    state=1;
                }
                if(player!=operator || !players.isOp(profile) || server.getProfilePermissions(profile)!=4
                    || !player.hasPermissions(4))throw new AssertionError("Missing server permission 4");
                if(state==1){
                    if(player.tickCount<45 || !Files.exists(dir.resolve("admin")))return;
                    if(!player.connection.hasChannel(perfecthitbox.PerfectHitbox.Combat.TYPE)
                        || !player.connection.hasChannel(perfecthitbox.Transitions.Request.TYPE)
                        || !player.connection.hasChannel(perfecthitbox.Transitions.Reply.TYPE))
                        throw new AssertionError("Transition protocol not negotiated");
                    System.out.println("CAL_ADMIN server=4 client=4 transitionChannels=true");
                    state=2;
                }
                if(state==2){
                    String[] row=cases.get(stage).split(",");
                    int reach=Integer.parseInt(row[1]);
                    var range=player.getAttribute(Attributes.ENTITY_INTERACTION_RANGE);
                    range.setBaseValue(range.getBaseValue()+reach-player.entityInteractionRange());
                    if(Math.abs(player.entityInteractionRange()-reach)>.001)throw new AssertionError("Reach not applied");
                    due=h.getTick()+6;
                    state=3;
                }else if(state==3 && h.getTick()>=due){
                    String[] row=cases.get(stage).split(",");
                    int reach=Integer.parseInt(row[1]);
                    var id=ResourceLocation.parse(row[2]);
                    if(!BuiltInRegistries.ENTITY_TYPE.containsKey(id))throw new AssertionError("Missing entity "+id);
                    mob=(Mob)BuiltInRegistries.ENTITY_TYPE.get(id).create(level);
                    center=new Vec3(player.getX(),player.getEyeY()-mob.getBbHeight()*.55,player.getZ()+reach-.45);
                    mob.moveTo(center.x,center.y,center.z,180,0);
                    mob.setNoGravity(true);mob.setNoAi(true);mob.setPersistenceRequired();
                    pose();
                    if(mob.tickCount!=0 || !level.addFreshEntity(mob) || mob.tickCount!=0)
                        throw new AssertionError("Failed fresh spawn "+id);
                    spawned=h.getTick();
                    System.out.println("CAL_SPAWN "+stage+" "+cases.get(stage)+" entity="+mob.getId()+" age="+mob.tickCount+
                        " width="+mob.getBbWidth()+" height="+mob.getBbHeight()+" pos="+mob.position());
                    Files.writeString(dir.resolve("actor"+stage+".tmp"),Integer.toString(mob.getId()));
                    Files.move(dir.resolve("actor"+stage+".tmp"),dir.resolve("actor"+stage));
                    state=4;
                }else if(state==4){
                    if(mob.isRemoved() || mob.tickCount>68 || h.getTick()-spawned>80)
                        throw new AssertionError("Actor not ticking normally "+stage+" age="+mob.tickCount);
                    if(mob.tickCount<68){pose();return;}
                    if(!Files.exists(dir.resolve("seen"+stage)))throw new AssertionError("Client did not see "+stage);
                    System.out.println("CAL_DONE "+stage+" "+cases.get(stage)+" age="+mob.tickCount);
                    mob.discard();mob=null;
                    if(++stage==cases.size()){
                        state=5;due=h.getTick()+Integer.getInteger("lab.settle");
                    }else state=2;
                }else if(state==5 && h.getTick()>=due){
                    players.getOps().remove(profile);
                    players.sendPlayerPermissionLevel(player);
                    if(player.hasPermissions(4))throw new AssertionError("Unexpected retained admin");
                    Files.writeString(dir.resolve("complete"),Integer.toString(stage));
                    finished=true;
                    h.succeed();
                }
            }catch(Exception e){throw new IllegalStateException(e);}
        });
    }
}
