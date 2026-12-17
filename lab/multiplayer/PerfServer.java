package phlab;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.*;

@Mod("phlab")
@GameTestHolder("phlab")
@PrefixGameTestTemplate(false)
public class PerfServer {
    private static final Path dir=Path.of(System.getProperty("lab.sync"));
    private static final String[] scenes=System.getProperty("lab.scenes").split(",");
    private static final long PERIOD=50_000_000L;
    private static long pre,wake,deadline,post;
    private static boolean throttle,finished,record;
    private static final long[][] ticks=new long[5000][4];
    private static int stage,state,step,accepted,wrong,n,due;
    private static final List<Mob> actors=new ArrayList<>();
    private static final List<Vec3> positions=new ArrayList<>();
    private static BlockPos o;
    private static boolean boss;
    private static double px,py,pz;
    private static int reach;
    public PerfServer(){NeoForge.EVENT_BUS.register(this);}

    // GameTestServer.waitUntilNextTick normally just drains tasks. Pace at the
    // end of tick instead, leaving packet handling outside the timed tick body.
    @SubscribeEvent(priority=EventPriority.HIGHEST) public void before(ServerTickEvent.Pre e){
        pre=System.nanoTime();
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public void after(ServerTickEvent.Post e){
        if(!throttle || finished)return;
        long now=System.nanoTime();
        if(record && post!=0 && wake!=0){
            long[] v=ticks[n++];
            v[0]=now-post;    // post-to-post wall time
            v[1]=now-wake;    // includes task queue, excludes only our actual wait
            v[2]=now-pre;     // vanilla tick event span, excludes queued attacks
            v[3]=accepted;
        }
        post=now;
        if(deadline==0)deadline=now;
        deadline=Math.max(deadline+PERIOD,now);
        while(now<deadline){
            LockSupport.parkNanos(deadline-now);
            if(Thread.currentThread().isInterrupted())throw new IllegalStateException("interrupted");
            now=System.nanoTime();
        }
        wake=now;
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public void attack(AttackEntityEvent event){
        if(actors.isEmpty() || event.getTarget()!=actors.getFirst())wrong++;
        else accepted++;
        // Keep the focus alive with identical state and no knockback for both arms.
        event.setCanceled(true);
    }

    private static void signal(String name,String value)throws Exception{
        Files.writeString(dir.resolve(name+".tmp"),value);
        Files.move(dir.resolve(name+".tmp"),dir.resolve(name));
    }
    private static EntityType<? extends Mob> kind(int i){
        if(Boolean.getBoolean("lab.guardians"))return EntityType.GUARDIAN;
        return switch(i%4){
            case 0->EntityType.COW;
            case 1->EntityType.PIG;
            case 2->EntityType.SHEEP;
            default->EntityType.CHICKEN;
        };
    }
    private static void configure(Mob mob,Vec3 pos,float yaw){
        mob.setNoGravity(true);mob.setNoAi(true);mob.setPersistenceRequired();
        mob.moveTo(pos.x,pos.y,pos.z,yaw,0);
        mob.yHeadRot=mob.yBodyRot=mob.yHeadRotO=mob.yBodyRotO=yaw;
        mob.setDeltaMovement(Vec3.ZERO);
        positions.add(pos);actors.add(mob);
    }
    private static void spawn(ServerLevel level,ServerPlayer player,int count){
        int width=count==32?8:count==100?10:20;
        for(int i=0;i<count;i++){
            Mob mob=kind(i).create(level);
            mob.setUUID(new UUID(899+stage,i+1));
            Vec3 pos=i==0?new Vec3(px,player.getEyeY()-mob.getBbHeight()*.55,pz+6)
                :new Vec3(px+((i-1)%width-(width-1)*.5)*1.75,py+.5,pz+18+((i-1)/width)*1.75);
            configure(mob,pos,180);
            if(!level.addFreshEntity(mob))throw new AssertionError("spawn "+i);
        }
    }

    // Only packaged when the isolated boss profile is requested.
    private static class Boss {
        static void start(ServerLevel level){
            var core=new io.github.manasmods.tensura.entity.magic.misc.PrimedCharybdisCoreEntity(level,px,py-6,pz-36);
            core.setFuse(3);
            level.addFreshEntity(core);
        }
        static void find(ServerLevel level){
            for(var entity:level.getAllEntities())
                if(entity instanceof io.github.manasmods.tensura.entity.monster.CharybdisEntity mob){
                    configure(mob,new Vec3(px,py-5,pz-36),0);
                    break;
                }
        }
    }

    private static void move(){
        step++;
        for(int i=0;i<actors.size();i++){
            var mob=actors.get(i);
            if(mob.isRemoved() || (step>10 && mob.tickCount<step-5))
                throw new AssertionError("actor not ticking "+i+" tick "+mob.tickCount+" step "+step);
            Vec3 pos=positions.get(i);
            double offset=Math.sin(step*Math.PI/14+i*.7)*(i==0?.12:.22);
            mob.setPos(pos.x+offset,pos.y,pos.z);
            mob.setDeltaMovement(Vec3.ZERO);
            if(boss){mob.setYRot(0);mob.yBodyRot=0;mob.setYHeadRot(0);}
        }
    }

    @GameTest(template="empty",timeoutTicks=8500)
    public static void run(GameTestHelper h)throws Exception{
        if(!FMLEnvironment.dist.isDedicatedServer())throw new AssertionError();
        var level=h.getLevel();
        var server=level.getServer();
        server.getPlayerList().setViewDistance(6);
        server.getPlayerList().setSimulationDistance(6);
        o=h.absolutePos(new BlockPos(2,50,2));
        px=o.getX()+.5;py=o.getY();pz=o.getZ()+.5;
        boss=scenes[0].equals("boss");
        reach=Integer.getInteger("lab.reach");
        int xSpan=boss?34:20,zMin=boss?-68:-3,zMax=boss?4:47;
        for(int x=(o.getX()-xSpan)>>4;x<=(o.getX()+xSpan)>>4;x++)
            for(int z=(o.getZ()+zMin)>>4;z<=(o.getZ()+zMax)>>4;z++){
                level.setChunkForced(x,z,true);
                level.getChunk(x,z);
            }
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,server);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,server);
        level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(false,server);
        level.setDayTime(6000);
        throttle=true;
        server.getConnection().startTcpServerListener(java.net.InetAddress.getByName("127.0.0.1"),Integer.getInteger("lab.port"));
        signal("listen","ready");
        h.onEachTick(()->{
            if(finished)return;
            try {
                if(Files.exists(dir.resolve("abort")))throw new IllegalStateException("client aborted");
                if(level.players().isEmpty())return;
                var player=level.players().getFirst();
                if(player.hasPermissions(4))throw new AssertionError("unexpected admin");
                if(state==0){
                    level.setBlockAndUpdate(o.below(),Blocks.STONE.defaultBlockState());
                    player.setGameMode(GameType.CREATIVE);
                    player.connection.teleport(px,py,pz,boss?180:0,0);
                    due=(int)h.getTick()+20;state=1;
                }else if(state==1 && h.getTick()>=due){
                    var range=player.getAttribute(Attributes.ENTITY_INTERACTION_RANGE);
                    range.setBaseValue(range.getBaseValue()+reach-player.entityInteractionRange());
                    if(Math.abs(player.entityInteractionRange()-reach)>.001)throw new AssertionError("server reach");
                    if(boss)Boss.start(level);
                    else spawn(level,player,Integer.parseInt(scenes[stage]));
                    step=0;
                    state=2;
                }else if(state==2){
                    if(boss && actors.isEmpty())Boss.find(level);
                    if(actors.isEmpty())return;
                    StringBuilder ids=new StringBuilder();
                    for(var a:actors)ids.append(a.getId()).append('\n');
                    signal("actors"+stage,ids.toString());
                    state=3;
                }else if(state>=3){
                    move();
                    if(state==3 && Files.exists(dir.resolve("ready"+stage))){
                        n=accepted=wrong=0;
                        signal("go"+stage,"go");
                        state=4;
                    }else if(state==4){
                        record=true;state=5;
                    }else if(state==5 && Files.exists(dir.resolve("done"+stage))){
                        record=false;
                        due=(int)h.getTick()+6;state=6;
                    }else if(state==6 && h.getTick()>=due){
                        StringBuilder data=new StringBuilder("interval_ns,active_ns,tick_ns,accepted\n");
                        for(int i=0;i<n;i++)data.append(ticks[i][0]).append(',').append(ticks[i][1]).append(',')
                            .append(ticks[i][2]).append(',').append(ticks[i][3]).append('\n');
                        signal("ticks"+stage+".csv",data.toString());
                        signal("events"+stage,accepted+","+wrong);
                        System.out.println("PERF_SERVER "+scenes[stage]+" ticks="+n+" accepted="+accepted+" wrong="+wrong);
                        for(var a:actors)a.discard();
                        actors.clear();positions.clear();
                        if(++stage==scenes.length){
                            signal("complete","done");finished=true;h.succeed();
                        }else{
                            due=(int)h.getTick()+6;state=1;
                        }
                    }
                }
            }catch(Exception e){throw new IllegalStateException(e);}
        });
    }
}
