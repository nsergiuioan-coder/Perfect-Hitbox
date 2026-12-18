package phlab;
import net.minecraft.gametest.framework.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.gametest.*;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.minecraft.world.entity.ai.attributes.Attributes;
import java.nio.file.*;
import java.util.*;

@Mod("phlab")
@GameTestHolder("phlab")
@PrefixGameTestTemplate(false)
public class RemoteServer {
    static final Path dir=Path.of(System.getProperty("lab.sync"));
    static int stage,state,step,events;
    static long due,last;
    static Mob mob;
    static boolean finished;
    static List<String> report=new ArrayList<>();
    static List<String> cases;
    public RemoteServer(){NeoForge.EVENT_BUS.register(this);}
    @SubscribeEvent public void onAttack(AttackEntityEvent event){
        if(event.getTarget()!=mob)throw new AssertionError("Wrong target");
        events++;
        System.out.println("HIT "+stage+" "+step+" "+mob.tickCount+" "+mob.getX()+" "+mob.getZ());
        event.setCanceled(true);
    }
    static String delay(ServerPlayer player){
        try{
            var type=Class.forName("perfecthitbox.RemoteTimingServer");
            return type.getMethod("rttMillis",ServerPlayer.class).invoke(null,player)+","+type.getMethod("delay",ServerPlayer.class).invoke(null,player);
        }catch(ReflectiveOperationException ex){return "-1,-1";}
    }
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.LOWEST)
    public void pace(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event){
        if(cases==null || finished)return;
        long t=System.nanoTime();
        if(last==0 || t-last>100000000)last=t-50000000;
        last+=50000000;
        event.getServer().managedBlock(()->System.nanoTime()>=last);
    }
    @GameTest(template="empty",timeoutTicks=30000)
    public static void validate(GameTestHelper h) throws Exception {
        if(!FMLEnvironment.dist.isDedicatedServer())throw new AssertionError();
        var level=h.getLevel();
        var server=level.getServer();
        var o=h.absolutePos(new BlockPos(2,30,2));
        for(int x=(o.getX()-2)>>4;x<=(o.getX()+2)>>4;x++)
            for(int z=o.getZ()>>4;z<=(o.getZ()+22)>>4;z++)level.setChunkForced(x,z,true);
        cases=Files.readAllLines(dir.resolve("cases"));
        report.add("case,rtt,reach,kind,mode,sent,accepted,misses,probes,rttEstimate,delayTicks");
        server.getConnection().startTcpServerListener(java.net.InetAddress.getByName("127.0.0.1"),Integer.getInteger("lab.port"));
        Files.writeString(dir.resolve("listen"),"listening");
        h.onEachTick(()->{
            if(finished)return;
            try {
                if(Files.exists(dir.resolve("abort")))throw new IllegalStateException("client disconnected");
                if(level.players().isEmpty())return;
                var player=level.players().getFirst();
                if(player.hasPermissions(4))throw new AssertionError("Unexpected admin");
                // Optional fault injection confined to this local test server.
                // Remove only the independent ping sample cache. The normal
                // frame challenges, input and validation stay untouched.
                if(Boolean.getBoolean("lab.coldClock")){
                    var clocks=Class.forName("perfecthitbox.RemoteTimingServer").getDeclaredField("CLOCKS");
                    clocks.setAccessible(true);
                    ((Map<?,?>)clocks.get(null)).remove(player.connection);
                }
                String[] row=cases.get(stage).split(",");
                int rtt=Integer.parseInt(row[0]),reach=Integer.parseInt(row[1]);
                if(state==0) {
                    level.setBlockAndUpdate(o.below(),Blocks.STONE.defaultBlockState());
                    player.setGameMode(GameType.CREATIVE);
                    player.connection.teleport(o.getX()+.5,o.getY(),o.getZ()+.5,0,0);
                    state=1;
                }
                if(state==1){
                    boolean change=stage==0 || !cases.get(stage-1).split(",")[0].equals(row[0]);
                    if(change)Files.writeString(dir.resolve("rtt"),row[0]);
                    var range=player.getAttribute(Attributes.ENTITY_INTERACTION_RANGE);
                    range.setBaseValue(range.getBaseValue()+reach-player.entityInteractionRange());
                    state=2;due=h.getTick()+(change?72:5);
                }else if(state==2 && h.getTick()>=due){
                    var type=net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.get(net.minecraft.resources.ResourceLocation.parse(row[2]));
                    mob=(Mob)type.create(level);
                    double depth=reach-.45;
                    mob.moveTo(player.getX(),player.getEyeY()-mob.getBbHeight()*.55,player.getZ()+depth,180,0);
                    mob.yHeadRot=mob.yBodyRot=mob.yHeadRotO=mob.yBodyRotO=180;
                    mob.setNoGravity(true);mob.setNoAi(true);mob.setPersistenceRequired();
                    if(!level.addFreshEntity(mob))throw new AssertionError("spawn");
                    step=events=0;
                    Files.writeString(dir.resolve("case"+stage),mob.getId()+" "+reach+" "+row[3]);
                    state=3;
                }else if(state==3 || (state==4 && h.getTick()<due)){
                    step++;
                    if(step>=5 && mob.tickCount<step-3)throw new AssertionError("Target not ticking "+stage);
                    if(!row[3].equals("static")){
                        double x=Math.sin(step*Math.PI/14)*(.31+mob.getBbWidth()*.27)
                                *Double.parseDouble(System.getProperty("lab.travel","1"));
                        mob.setPos(player.getX()+x,mob.getY(),player.getZ()+reach-.45);
                        mob.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
                    }
                    if(state==3 && Files.exists(dir.resolve("done"+stage))){
                        state=4;due=h.getTick()+6+rtt/50;
                    }else if(step>200)throw new AssertionError("Timed out index "+stage);
                }else if(state==4 && h.getTick()>=due){
                    String[] result=Files.readString(dir.resolve("done"+stage)).split(",");
                    int sent=Integer.parseInt(result[0]);
                    var line=stage+","+cases.get(stage)+","+sent+","+events+","+(sent-events)+","+result[1]+","+delay(player);
                    System.out.println("PH_REMOTE "+line);
                    report.add(line);
                    mob.discard();mob=null;
                    Files.write(dir.resolve("partial.csv"),report);
                    state=1;
                    if(++stage==cases.size()) {
                        Files.write(dir.resolve("results.txt"),report);
                        finished=true;h.succeed();
                    }
                }
            }catch(Exception e){throw new IllegalStateException(e);}
        });
    }
}
