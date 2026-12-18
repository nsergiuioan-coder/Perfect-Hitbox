package phlab;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import java.lang.reflect.Field;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.server.level.*;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.*;
import net.neoforged.neoforge.gametest.*;

/** Two-process TCP lab. Delay only the attack proposals; world changes are
 * scripted on the server thread. This is not a measurement of transport RTT. */
@Mod("phlab")
@GameTestHolder("phlab")
@PrefixGameTestTemplate(false)
public final class GuardRemoteServer {
    private static final String[] CASES = {
        "body","duplicate","liveMotion","wall","closer","tooFar","wrongAim",
        "wallAppears","closerAppears","reachReduced","targetTeleports","shortTeleport",
        "playerTeleports","turnAway","removed","invisible","outOfReach",
        "stopTracking","trackingRestart","oldWall","oldCloser","aimChanged",
        "expired","sidePass","afterRestart","finalBody"
    };
    private static final Path DIR = Path.of(System.getProperty("lab.sync"));
    private static final int HOLD = Integer.getInteger("lab.hold",2);
    private static final int LATENCY = Integer.getInteger("lab.latency",-1);
    private static final boolean HOLD_ECHO = Boolean.getBoolean("lab.holdEcho");
    private static final boolean LIVE = Boolean.getBoolean("lab.live");
    private record Proposal(ServerboundInteractPacket packet, ServerboundCustomPayloadPacket echo,
                            boolean sawAttackEcho, int ordinaryCount) {}
    private static final Queue<Proposal> pending = new ConcurrentLinkedQueue<>();
    private static final AtomicInteger ordinary = new AtomicInteger();
    private static final List<String> rows = new ArrayList<>();
    private static long due, received;
    private static int index, state, events, cancelled, other, starts, stops;
    private static boolean finished, observing;
    private static Mob target, blocker;
    private static BlockPos origin, wall;
    private static Field latency;
    private static double x, y, z, depth, offset;

    public GuardRemoteServer() { NeoForge.EVENT_BUS.register(this); }

    @SubscribeEvent(priority=EventPriority.LOWEST, receiveCanceled=true)
    public void attack(AttackEntityEvent event) {
        if (event.getTarget()!=target) other++;
        else if (event.isCanceled()) cancelled++;
        else events++;
    }

    @SubscribeEvent public void start(PlayerEvent.StartTracking event) {
        if (event.getTarget()==target) { starts++; observing=true; }
    }
    @SubscribeEvent public void stop(PlayerEvent.StopTracking event) {
        if (event.getTarget()==target) { stops++; observing=false; }
    }

    private static Mob cow(ServerLevel level, double dx, double dz) {
        var m = EntityType.COW.create(level);
        m.moveTo(x+dx,y-m.getBbHeight()*.55,z+dz,180,0);
        m.yHeadRot=m.yBodyRot=m.yHeadRotO=m.yBodyRotO=180;
        m.setNoGravity(true);
        m.setNoAi(true);
        m.setPersistenceRequired();
        return m;
    }
    private static void add(ServerLevel level, Mob mob) {
        if (!level.addFreshEntity(mob)) throw new IllegalStateException("Cannot spawn");
    }
    private static void block(ServerLevel level) {
        blocker=cow(level,0,1.30);
        add(level,blocker);
    }
    private static void place(double dx, double dz) {
        target.setPos(x+dx,y-target.getBbHeight()*.55,z+dz);
        target.setDeltaMovement(Vec3.ZERO);
        target.yHeadRot=target.yBodyRot=180;
    }
    private static void aim(ServerPlayer player, float yaw) {
        player.setXRot(0);
        player.setYRot(yaw);
        player.setYHeadRot(yaw);
    }
    private static void reach(ServerPlayer player, double distance) {
        var attr=player.getAttribute(Attributes.ENTITY_INTERACTION_RANGE);
        attr.setBaseValue(attr.getBaseValue()+distance-player.entityInteractionRange());
        if (Math.abs(player.entityInteractionRange()-distance)>1e-6) throw new IllegalStateException("Reach");
    }
    private static int expected(String name) {
        return switch(name) {
            case "body","liveMotion","duplicate","afterRestart","finalBody" -> 1;
            case "sidePass" -> -1; // observe policy; no forced historical acceptance
            default -> 0;
        };
    }
    private static boolean warmup(String name) {
        return switch(name) {
            case "oldWall","oldCloser","aimChanged","wallAppears","closerAppears",
                 "sidePass","expired","trackingRestart","stopTracking","shortTeleport",
                 "targetTeleports","outOfReach","turnAway","playerTeleports","reachReduced" -> true;
            default -> false;
        };
    }
    private static void setup(ServerPlayer player) throws Exception {
        var connection=player.connection.getConnection();
        if (connection.isMemoryConnection() || !connection.channel().remoteAddress().toString().contains("127.0.0.1:"))
            throw new IllegalStateException("Lab expects loopback TCP");
        if (LATENCY>=0) {
            latency=ServerCommonPacketListenerImpl.class.getDeclaredField("latency");
            latency.setAccessible(true);
        }
        // Hold real decoded TCP proposals, not synthetic replacements. Never
        // block unrelated connection traffic or invoke game logic on Netty.
        if (!LIVE) connection.channel().pipeline().addBefore("packet_handler","guard_delay",new ChannelInboundHandlerAdapter() {
            private ServerboundCustomPayloadPacket attackEcho;
            @Override public void channelRead(ChannelHandlerContext ctx,Object msg) throws Exception {
                if (msg instanceof ServerboundCustomPayloadPacket custom &&
                    custom.payload().getClass().getName().equals("perfecthitbox.FrameSync$Echo")) {
                    if ((boolean)custom.payload().getClass().getMethod("attack").invoke(custom.payload())) {
                        if (attackEcho!=null) throw new IllegalStateException("Two attack echoes before a proposal");
                        attackEcho=custom;
                        if (HOLD_ECHO) return;
                    } else ordinary.incrementAndGet();
                }
                if (msg instanceof ServerboundInteractPacket packet) {
                    pending.add(new Proposal(packet,HOLD_ECHO?attackEcho:null,attackEcho!=null,ordinary.get()));
                    attackEcho=null; // the duplicate must not get a second receipt
                } else ctx.fireChannelRead(msg);
            }
        });
        player.setGameMode(GameType.SURVIVAL);
        player.getAbilities().invulnerable=true;
        player.onUpdateAbilities();
        player.serverLevel().setBlockAndUpdate(origin.below(),Blocks.STONE.defaultBlockState());
        player.connection.teleport(x,origin.getY(),z,0,0);
        reach(player,3);
    }
    private static void spawn(ServerPlayer player, String name) {
        var level=player.serverLevel();
        if (!pending.isEmpty()) throw new IllegalStateException("Late packet from prior case");
        starts=stops=0;
        observing=false;
        reach(player,3);
        aim(player,name.equals("aimChanged") || name.equals("wrongAim")?90:0);
        y=player.getEyeY();
        depth=name.equals("tooFar")?3.72:name.equals("outOfReach")?3.32:2.70;
        offset=name.equals("liveMotion")?-.18:0;
        target=cow(level,warmup(name)?-.22:offset,depth);
        add(level,target);
        if (name.equals("wall") || name.equals("oldWall"))
            level.setBlockAndUpdate(wall,Blocks.STONE.defaultBlockState());
        if (name.equals("closer") || name.equals("oldCloser")) block(level);
    }
    private static void change(ServerPlayer player,String name,int elapsed) {
        var level=player.serverLevel();
        if (elapsed==1) {
            switch(name) {
                case "wallAppears" -> level.setBlockAndUpdate(wall,Blocks.STONE.defaultBlockState());
                case "closerAppears" -> block(level);
                case "reachReduced" -> reach(player,1.75);
                case "targetTeleports","shortTeleport" -> target.teleportTo(
                    x+(name.equals("shortTeleport")?.55:1.6),target.getY(),z+depth);
                case "playerTeleports" -> player.connection.teleport(x+.55,origin.getY(),z,0,0);
                case "removed" -> target.discard();
                case "invisible" -> target.setInvisible(true);
                case "stopTracking","trackingRestart" -> {
                    // This removes only the network tracker, not the entity.
                    level.getChunkSource().removeEntity(target);
                    if (observing || stops!=1 || level.getEntity(target.getId())!=target)
                        throw new IllegalStateException("Tracker interruption not observed");
                }
                case "oldWall" -> level.setBlockAndUpdate(wall,Blocks.AIR.defaultBlockState());
                case "oldCloser" -> blocker.discard();
            }
        }
        switch(name) {
            case "oldWall","oldCloser","aimChanged","wallAppears","closerAppears",
                 "sidePass","expired","trackingRestart" -> place(.56*Math.min(1,elapsed/(double)HOLD),depth);
            case "liveMotion" -> place(offset+.24*elapsed/HOLD,depth);
            case "outOfReach" -> place(0,depth+.46*elapsed/HOLD);
        }
        if (elapsed==2 && name.equals("trackingRestart")) {
            level.getChunkSource().addEntity(target);
            if (!observing || starts!=2) throw new IllegalStateException("No tracking restart");
        }
        aim(player,name.equals("wrongAim") || name.equals("turnAway")?90:0);
    }
    private static Object field(Object object,String key) throws Exception {
        var f=object.getClass().getDeclaredField(key);
        f.setAccessible(true);
        return f.get(object);
    }

    // Mirror the current gate without invoking FrameSync.consume(). The
    // window's history() returns a copy and does not advance the receipt.
    private record Snapshot(boolean armed, int[] history) {}
    private static Snapshot snapshot(ServerPlayer player,double delay) throws Exception {
        var f=Class.forName("perfecthitbox.FrameSync").getDeclaredField("SESSIONS");
        f.setAccessible(true);
        var sync=((Map<?,?>)f.get(null)).get(player);
        if (sync==null) return new Snapshot(false,null);
        int now=player.getServer().getTickCount();
        boolean armed=(boolean)field(sync,"armed") && (int)field(sync,"armedAt")==now;
        var window=field(sync,"window");
        int receipt=now;
        boolean atReceipt=true;
        try { receipt=(int)field(sync,"receivedAt"); }
        catch (NoSuchFieldException alpha2) { atReceipt=false; }
        int[] history;
        try {
            long nanos=now-receipt<=1?(long)field(sync,"sameTickNanos"):-1;
            history=(int[])window.getClass().getMethod("history",int.class,double.class,long.class)
                    .invoke(window,receipt,delay,nanos);
        } catch (NoSuchFieldException | NoSuchMethodException earlierVersion) {
            history=(int[])window.getClass().getMethod("history",int.class,double.class).invoke(window,receipt,delay);
        }
        if (atReceipt && history!=null) {
            int age=now-history[history.length-1];
            if (age>5 || age>Math.ceil(delay)+2) history=null;
        }
        return new Snapshot(armed,history);
    }

    private static void release(ServerPlayer player,String name,int elapsed) throws Exception {
        var level=player.serverLevel();
        int count=name.equals("duplicate")?2:1;
        if (pending.size()!=count) throw new IllegalStateException("Unexpected packet count");
        int wanted=expected(name);
        boolean tracked=observing;
        int beforeStarts=starts, beforeStops=stops;
        double dx=target.getX()-player.getX(), dz=target.getZ()-player.getZ();
        double actualReach=player.entityInteractionRange();
        float hp=target.getHealth();
        Proposal first=pending.element();
        if (HOLD_ECHO && first.echo()==null) throw new IllegalStateException("Missing held attack receipt");
        int passed=ordinary.get()-first.ordinaryCount();
        // On the server thread NeoForge enqueueWork runs synchronously. No
        // tick or other packet is dispatched between receipt and attack.
        if (first.echo()!=null) first.echo().handle(player.connection);
        Snapshot snap=new Snapshot(false,null);
        int samples=0;
        double rttMs=-1,delay=Integer.MIN_VALUE,shift=0;
        try {
            var timing=Class.forName("perfecthitbox.RemoteTimingServer");
            samples=(int)timing.getMethod("samples",ServerPlayer.class).invoke(null,player);
            rttMs=(double)timing.getMethod("rttMillis",ServerPlayer.class).invoke(null,player);
            delay=(double)timing.getMethod("delay",ServerPlayer.class).invoke(null,player);
            perfecthitbox.Vec point=null;
            try {
                var estimate=perfecthitbox.Melee.class.getDeclaredMethod("estimate",ServerPlayer.class,Mob.class,double.class,int[].class);
                estimate.setAccessible(true);
                snap=snapshot(player,delay);
                if (!first.sawAttackEcho()) throw new IllegalStateException("Client did not send its attack echo");
                if (delay>=0 && snap.armed() && snap.history()!=null)
                    point=positionOf(estimate.invoke(null,player,target,delay,snap.history()));
            } catch (NoSuchMethodException legacy) {
                var estimate=perfecthitbox.Melee.class.getDeclaredMethod("estimate",ServerPlayer.class,Mob.class,double.class);
                estimate.setAccessible(true);
                if (delay>=0) point=positionOf(estimate.invoke(null,player,target,delay));
            }
            if (point!=null) shift=target.position().distanceTo(new Vec3(point.x(),point.y(),point.z()));
        } catch (ClassNotFoundException oldVersion) { /* 0.5.20 baseline */ }
        events=cancelled=other=0;
        for (int i=0;i<count;i++) {
            var proposal=pending.remove();
            if (i>0 && proposal.sawAttackEcho()) throw new IllegalStateException("Receipt duplicated");
            var packet=proposal.packet();
            if (!name.equals("removed") && packet.getTarget(level)!=target)
                throw new IllegalStateException("Unexpected target");
            if (i>0) target.invulnerableTime=0;
            packet.handle(player.connection);
        }
        float drop=hp-target.getHealth();
        boolean pass=wanted<0 || (events==wanted && cancelled==0 && other==0 && (drop>0)==(wanted==1));
        String row=name+","+wanted+","+count+","+events+","+cancelled+","+other+","+drop+","+
            elapsed+","+player.connection.latency()+","+tracked+","+beforeStarts+","+beforeStops+","+
            dx+","+dz+","+actualReach+","+player.getYRot()+","+pass+","+samples+","+rttMs+","+delay+","+shift+","+
            first.sawAttackEcho()+","+(first.echo()!=null)+","+passed+","+snap.armed()+","+
            (snap.history()==null?0:snap.history().length)+","+(snap.armed() && snap.history()!=null);
        rows.add(row);
        Files.write(DIR.resolve("remote.csv"),rows);
        System.out.println("GUARD_RX "+row);
        if (name.equals("stopTracking")) level.getChunkSource().addEntity(target);
        if (!target.isRemoved()) target.discard();
        if (blocker!=null && !blocker.isRemoved()) blocker.discard();
        blocker=null;
        level.setBlockAndUpdate(wall,Blocks.AIR.defaultBlockState());
        if (name.equals("playerTeleports")) player.connection.teleport(x,origin.getY(),z,0,0);
        aim(player,0);
    }

    // Independent live path. No packet interception, synthetic listener
    // latency or packet delay. A test-only mixin brackets handleInteract.
    private static final String[] LIVE_CASES = {"positive","wall","closer","turnAway",
        "invisible","reachReduced","shortTeleport","duplicate","repeatPositive"};
    private static final int MAX_TRIES=5;
    private static volatile Thread testThread;
    private static ServerPlayer shooter;
    private static int attempt, requestId, handled, firstTick, firstEvents, sampleCount, frameCount;
    private static float startHp, endHp;
    private static boolean eligible, liveHit, correctedHit, sameTick, consumed;
    private static double shift, remainingShift, delayTicks, rtt, startDx, estimatedDx;

    private static perfecthitbox.Vec positionOf(Object value) throws Exception {
        if(value==null || value instanceof perfecthitbox.Vec)return (perfecthitbox.Vec)value;
        return (perfecthitbox.Vec)value.getClass().getMethod("position").invoke(value);
    }

    private static Vec3 estimateAt(ServerPlayer player,double delay,int[] history) throws Exception {
        var estimate=perfecthitbox.Melee.class.getDeclaredMethod("estimate",ServerPlayer.class,Mob.class,
            double.class,int[].class);
        estimate.setAccessible(true);
        var point=positionOf(estimate.invoke(null,player,target,delay,history));
        return point==null?null:new Vec3(point.x(),point.y(),point.z());
    }

    // Counterfactual before the challenge. Never invokes allow(), consume()
    // or an attack handler. Both queries see exactly the same world and ray.
    private static boolean correctedTarget(ServerPlayer player,double delay,int[] history) throws Exception {
        var timing=Class.forName("perfecthitbox.Melee$Timing");
        var ctor=timing.getDeclaredConstructor(double.class,Class.forName("perfecthitbox.Melee$Phase"),int[].class);
        ctor.setAccessible(true);
        var nearest=perfecthitbox.Melee.class.getDeclaredMethod("nearest",ServerPlayer.class,timing,Entity.class);
        nearest.setAccessible(true);
        var selection=(perfecthitbox.Melee.Selection)nearest.invoke(null,player,ctor.newInstance(delay,null,history),target);
        return selection!=null && selection.entity()==target;
    }

    private static void beforeFirst(String name) throws Exception {
        firstTick=shooter.getServer().getTickCount();
        sameTick=true;
        startHp=target.getHealth();
        startDx=target.getX()-shooter.getX();
        var timing=Class.forName("perfecthitbox.RemoteTimingServer");
        sampleCount=(int)timing.getMethod("samples",ServerPlayer.class).invoke(null,shooter);
        rtt=(double)timing.getMethod("rttMillis",ServerPlayer.class).invoke(null,shooter);
        delayTicks=(double)timing.getMethod("delay",ServerPlayer.class).invoke(null,shooter);
        var snap=snapshot(shooter,delayTicks);
        frameCount=snap.history()==null?0:snap.history().length;
        eligible=delayTicks>=0 && snap.armed() && frameCount>0;
        Vec3 point=eligible?estimateAt(shooter,delayTicks,snap.history()):null;
        shift=point==null?0:point.distanceTo(target.position());
        estimatedDx=point==null?startDx:point.x-shooter.getX();
        var live=perfecthitbox.Melee.nearest(shooter);
        liveHit=live!=null && live.entity()==target;
        correctedHit=point!=null && correctedTarget(shooter,delayTicks,snap.history());
        var level=shooter.serverLevel();
        // Change just one state after the precondition and immediately
        // before the original handler, never the received ray or receipt.
        switch(name) {
            case "wall" -> level.setBlockAndUpdate(wall,Blocks.STONE.defaultBlockState());
            case "closer" -> block(level);
            case "turnAway" -> aim(shooter,90);
            case "invisible" -> target.setInvisible(true);
            case "reachReduced" -> reach(shooter,1.75);
            case "shortTeleport" -> target.teleportTo(target.getX()+.25,target.getY(),target.getZ());
        }
        Vec3 after=eligible?estimateAt(shooter,delayTicks,snap.history()):null;
        remainingShift=after==null?0:after.distanceTo(target.position());
        events=cancelled=other=0;
    }

    public static void livePacket(ServerboundInteractPacket packet,boolean before) {
        if (!LIVE || Thread.currentThread()!=testThread || state!=3 || finished) return;
        if (packet.getTarget(shooter.serverLevel())!=target)
            throw new IllegalStateException("Live proposal does not match the scenario");
        try {
            if (before) {
                if (handled==0) beforeFirst(LIVE_CASES[index]);
                else {
                    sameTick &= firstTick==shooter.getServer().getTickCount();
                    target.invulnerableTime=0;
                }
            } else {
                if (handled==0) {
                    firstEvents=events;
                    consumed=eligible && !snapshot(shooter,delayTicks).armed();
                }
                endHp=target.getHealth();
                handled++;
            }
        } catch (Exception ex) { throw new IllegalStateException("Live packet diagnostic",ex); }
    }

    private static void liveTick(GameTestHelper h,ServerPlayer player,long now) throws Exception {
        String name=LIVE_CASES[index];
        int count=name.equals("duplicate")?2:1;
        var level=player.serverLevel();
        switch(state) {
            case 0 -> {
                testThread=Thread.currentThread();
                shooter=player;
                setup(player);
                state=1;
                due=now+35;
            }
            case 1 -> {
                if (now<due) return;
                reach(player,3);
                aim(player,0);
                starts=stops=handled=0;
                observing=false;
                y=player.getEyeY();
                target=cow(level,-.24,2.7);
                add(level,target);
                state=2;
                due=now+15;
            }
            case 2 -> {
                // Move on the server, never inject a coordinate or timestamp
                // into a receipt. The client sees the usual tracker packets.
                long remaining=due-now;
                aim(player,0);
                if (remaining<=6 && remaining>=0) {
                    double step=remaining>=2?.048:remaining==1?.21:.34;
                    target.move(MoverType.SELF,new Vec3(step,0,0));
                    target.setDeltaMovement(Vec3.ZERO);
                    target.yHeadRot=target.yBodyRot=180;
                }
                if (remaining>0) return;
                if (!observing || Math.abs(target.getX()-player.getX()-.55)>.001)
                    throw new IllegalStateException("Invalid slide or missing tracker");
                Path temp=DIR.resolve("send.tmp");
                Files.writeString(temp,target.getId()+" "+count+" "+name);
                state=3;
                due=now+80;
                Files.move(temp,DIR.resolve("request"+requestId++),StandardCopyOption.ATOMIC_MOVE);
            }
            case 3 -> {
                if (now>due) throw new IllegalStateException("No live proposal: "+name);
                if (handled<count) return;
                if (handled!=count) throw new IllegalStateException("Unexpected packet count");
                int wanted=switch(name) {
                    case "positive","repeatPositive","duplicate" -> 1;
                    default -> 0;
                };
                boolean reset=name.equals("shortTeleport");
                boolean witnessed=eligible && !liveHit && correctedHit && shift>.1 && sameTick;
                boolean stateOk=reset?remainingShift==0:remainingShift>.1;
                float drop=startHp-endHp;
                boolean unsafe=events>wanted || cancelled!=0 || other!=0 || (wanted==0 && drop!=0);
                boolean pass=witnessed && stateOk && !unsafe && events==wanted &&
                    firstEvents==wanted && ((drop>0)==(wanted==1)) && (wanted==0 || consumed);
                // Missing preconditions are coverage gaps. Never retry a
                // witnessed failure or conceal a hit on a negative control.
                boolean retry=!witnessed && !unsafe && attempt+1<MAX_TRIES;
                String row=name+","+wanted+","+handled+","+events+","+cancelled+","+other+","+drop+
                    ","+firstTick+","+sameTick+","+sampleCount+","+rtt+","+delayTicks+","+frameCount+
                    ","+eligible+","+startDx+","+estimatedDx+","+shift+","+remainingShift+","+
                    liveHit+","+correctedHit+","+consumed+","+witnessed+","+(attempt+1)+","+retry+","+pass;
                rows.add(row);
                Files.write(DIR.resolve("remote.csv"),rows);
                System.out.println("GUARD_LIVE "+row);
                target.discard();
                if (blocker!=null) blocker.discard();
                blocker=null;
                level.setBlockAndUpdate(wall,Blocks.AIR.defaultBlockState());
                aim(player,0);
                state=1;
                due=now+4;
                if (retry) attempt++;
                else {
                    attempt=0;
                    if (++index==LIVE_CASES.length) {
                        finished=true;
                        Files.writeString(DIR.resolve("complete"),Integer.toString(index));
                        h.succeed();
                    }
                }
            }
        }
    }

    @GameTest(template="empty",timeoutTicks=2800)
    public static void validate(GameTestHelper h) throws Exception {
        if (!FMLEnvironment.dist.isDedicatedServer()) throw new AssertionError();
        var level=h.getLevel();
        var server=level.getServer();
        origin=h.absolutePos(new BlockPos(2,30,2));
        wall=origin.offset(0,1,1);
        x=origin.getX()+.5;
        z=origin.getZ()+.5;
        rows.add(LIVE?
            "scenario,expected,packets,attacks,canceled,other,hpDrop,firstTick,sameTick,samples,rttMs,delayTicks,historyLength,frameEligible,liveDx,estimatedDx,estimatedShift,shiftAfterChange,liveHit,correctedHit,consumed,witnessed,attempt,retry,pass":
            "scenario,expected,packets,attacks,canceled,other,hpDrop,heldTicks,listenerMs,observing,starts,stops,dx,dz,reach,yaw,pass,samples,rttMs,delayTicks,estimatedShift,sawEcho,heldEcho,ordinaryForwarded,armed,historyLength,frameEligible");
        server.getConnection().startTcpServerListener(java.net.InetAddress.getByName("127.0.0.1"),Integer.getInteger("lab.port"));
        Files.writeString(DIR.resolve("listen"),"ready");
        h.onEachTick(()->{
            if (finished) return;
            try {
                Thread.sleep(45); // pace GameTestServer to approx. one client tick
                if (Files.exists(DIR.resolve("abort"))) throw new IllegalStateException("Client exited");
                if (level.players().isEmpty()) return;
                var player=level.players().getFirst();
                long now=h.getTick();
                if (LIVE) { liveTick(h,player,now); return; }
                String name=CASES[index];
                if (latency!=null) latency.setInt(player.connection,LATENCY);
                switch(state) {
                    case 0 -> { setup(player); state=1; due=now+35; }
                    case 1 -> {
                        if (now<due) return;
                        spawn(player,name);
                        state=2;
                        due=now+10;
                    }
                    case 2 -> {
                        aim(player,name.equals("aimChanged") || name.equals("wrongAim")?90:0);
                        // Keep the tracker fresh before any transition that
                        // would otherwise only exercise a stale-history veto.
                        if (warmup(name)) place(-.022*Math.max(0,due-now),depth);
                        if (name.equals("afterRestart") && now==due-7) {
                            // Positive control: this request is sent only AFTER
                            // the new tracking epoch has had time to settle.
                            level.getChunkSource().removeEntity(target);
                            level.getChunkSource().addEntity(target);
                            if (starts!=2 || stops!=1 || !observing) throw new IllegalStateException("Restart");
                        }
                        if (now<due || !observing) return;
                        Path temp=DIR.resolve("send.tmp");
                        Files.writeString(temp,target.getId()+" "+(name.equals("duplicate")?2:1)+" "+name);
                        Files.move(temp,DIR.resolve("request"+index),StandardCopyOption.ATOMIC_MOVE);
                        state=3;
                        due=now+100;
                    }
                    case 3 -> {
                        aim(player,name.equals("aimChanged") || name.equals("wrongAim")?90:0);
                        if (now>due) throw new IllegalStateException("No TCP proposal: "+name);
                        if (pending.size()<(name.equals("duplicate")?2:1)) return;
                        state=4;
                        received=now;
                    }
                    case 4 -> {
                        int elapsed=(int)(now-received);
                        change(player,name,elapsed);
                        if (elapsed<(name.equals("expired")?HOLD+9:HOLD)) return;
                        release(player,name,elapsed);
                        state=1;
                        due=now+5;
                        if (++index==CASES.length) {
                            finished=true;
                            Files.writeString(DIR.resolve("complete"),Integer.toString(index));
                            h.succeed();
                        }
                    }
                }
            } catch (Exception ex) { throw new IllegalStateException(ex); }
        });
    }
}
