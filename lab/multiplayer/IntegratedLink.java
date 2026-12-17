package bench;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.*;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;

@Mod("bench")
public class IntegratedLink {
    private boolean started;
    private volatile boolean done;
    private final boolean probes=Boolean.getBoolean("lab.probes");
    private volatile String aim,source;
    private volatile boolean picked,nativePicked;
    private List<String> offsets;
    private volatile int id=-1, sent=-1;
    private volatile double clientReach,clientDist;
    private volatile boolean moving;
    private int index,age,elapsed,seen,serverTicks,waited;
    private Mob mob;
    private List<String> names;
    private boolean attacked,cancelled,cross,range;
    private float hp;
    private double serverDist;
    private final List<String> lines=new ArrayList<>();
    private final boolean pack=Boolean.getBoolean("pack");
    public IntegratedLink(){NeoForge.EVENT_BUS.register(this);}
    @SubscribeEvent public void client(ClientTickEvent.Post event) throws Exception {
        Minecraft mc=Minecraft.getInstance();
        if(!started && mc.screen instanceof TitleScreen title && mc.getOverlay()==null){
            started=true;
            var settings=new LevelSettings("link",GameType.SURVIVAL,false,Difficulty.NORMAL,true,new GameRules(),WorldDataConfiguration.DEFAULT);
            mc.createWorldOpenFlows().createFreshLevel("link",settings,new WorldOptions(424242L,false,false),
                regs -> regs.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).createWorldDimensions(),title);
        }
        if(done){mc.stop();return;}
        if(mc.level==null || mc.player==null || mc.getOverlay()!=null || mc.gameMode==null)return;
        if(mc.screen!=null && mc.player.tickCount>20)mc.setScreen(null);
        int target=id;
        if(target<0 || sent==target)return;
        var entity=mc.level.getEntity(target);
        if(entity==null)return;
        if(seen!=target){seen=target;waited=0;}
        waited++;
        if(waited<(moving?5:2))return;
        mc.player.setYRot(0);mc.player.setXRot(0);mc.player.setYHeadRot(0);
        mc.gameRenderer.pick(1);
        var previous=perfecthitbox.client.AttackPick.latest().map(e->e.sequence()).orElse(-1L);
        var selected=perfecthitbox.client.AttackPick.select(mc.hitResult);
        var query=perfecthitbox.client.AttackPick.latest().orElse(null);
        boolean measured=query!=null && query.sequence()!=previous;
        if(!measured && waited==(moving?5:2))System.out.println("LINK_FALLBACK "+target+" "+entity.getType()+" "+mc.hitResult.getType());
        if(!probes && (!(selected instanceof EntityHitResult hit) || hit.getEntity()!=entity))return;
        var entry=measured?query.entries().stream().filter(e->e.entity().equals(entity.getUUID())).findFirst().orElse(null):null;
        source=entry==null?"absent":entry.source().name();
        nativePicked=mc.hitResult instanceof EntityHitResult vanilla && vanilla.getEntity()==entity;
        picked=selected instanceof EntityHitResult chosen && chosen.getEntity()==entity;
        // A body trial only sends a real positive. A gap trial also sends
        // a negative proposal to exercise the integrated server's own veto.
        if(!picked && !(probes && "gap".equals(aim)))return;
        clientReach=mc.player.entityInteractionRange();
        clientDist=picked?selected.getLocation().distanceTo(mc.player.getEyePosition()):-1;
        System.out.println("LINK_PICK "+target+" "+(measured?query.entries().stream().filter(e->e.entity().equals(entity.getUUID())).map(e->e.source().name()).findFirst().orElse("fallback"):"native"));
        mc.gameMode.attack(mc.player,entity);
        sent=target;
    }
    @SubscribeEvent(priority=EventPriority.LOWEST,receiveCanceled=true)
    public void attack(AttackEntityEvent event){
        if(event.getEntity().level().isClientSide || event.getTarget()!=mob)return;
        var player=event.getEntity();
        attacked=true;cancelled=event.isCanceled();
        var pos=player.getEyePosition();
        var end=pos.add(0,0,player.entityInteractionRange());
        var box=mob.getBoundingBox();
        cross=box.contains(pos)||box.clip(pos,end).isPresent();
        range=player.canInteractWithEntity(box,1.);
        serverDist=Math.sqrt(box.distanceToSqr(pos));
    }
    @SubscribeEvent public void run(ServerTickEvent.Post event)throws Exception{
        var server=event.getServer();
        if(done || server.getPlayerList().getPlayerCount()!=1)return;
        var player=server.getPlayerList().getPlayers().getFirst();
        if(player.tickCount<25)return;
        var level=player.serverLevel();
        if(!server.isSingleplayerOwner(player.getGameProfile()))throw new AssertionError();
        if(++serverTicks==1){
            names=Files.readAllLines(Path.of("ids.txt"));
            if(probes)offsets=Files.readAllLines(Path.of("offsets.txt"));
            lines.add("index,name,mode,client,server,canceled,hpDrop,onRay,withinMargin,reach,clientDistance,serverDistance,age"+
                    (probes?",aim,picked,nativePicked,source":""));
            level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,server);
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,server);
            level.setDayTime(18000);
            player.getAbilities().invulnerable=true;player.onUpdateAbilities();
            player.teleportTo(.5,-60,.5);
            player.getAttribute(Attributes.ENTITY_INTERACTION_RANGE).setBaseValue(pack?12:3);
        }
        if(serverTicks<24)return;
        if(mob!=null){
            age++;
            if(sent==id)elapsed++;
            if((sent==id && (attacked || elapsed>=10)) || age>=28){
                boolean actual=sent==id;
                if(!attacked){
                    if(probes){
                        var eye=player.getEyePosition();
                        var end=eye.add(player.getViewVector(1).scale(player.entityInteractionRange()));
                        cross=mob.getBoundingBox().contains(eye)||mob.getBoundingBox().clip(eye,end).isPresent();
                    }
                    var box=mob.getBoundingBox();
                    range=player.canInteractWithEntity(box,1.);
                    serverDist=Math.sqrt(box.distanceToSqr(player.getEyePosition()));
                }
                lines.add(index+","+names.get(index)+","+(moving?"moving":"static")+","+actual+","+attacked+","+cancelled+","+(hp-mob.getHealth())+","+cross+","+range+","+clientReach+","+clientDist+","+serverDist+","+age+
                        (probes?","+aim+","+picked+","+nativePicked+","+source:""));
                id=-1;mob.discard();mob=null;index++;
                if(index%20==0 || index==names.size()){
                    Files.write(Path.of("link.csv"),lines);
                    System.out.println("LINK "+index+" "+lines.getLast());
                }
            }else{
                if(moving && !attacked){
                    double x=player.getX()+((index%2==0?1:-1)*.095)*(age-5);
                    double depth=2.52+mob.getBbWidth()*.5+age*.068;
                    mob.setPos(x,player.getEyeY()-mob.getBbHeight()*.55,player.getZ()+depth);
                    mob.setDeltaMovement(Vec3.ZERO);
                }
                return;
            }
        }
        if(index==names.size()){done=true;return;}
        String name=names.get(index);
        var type=BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(name));
        mob=(Mob)type.create(level);
        moving=!pack && index>=names.size()/2;
        double depth=pack?5:(moving?2.52:2.9)+mob.getBbWidth()*.5;
        double x=player.getX()+(moving?(index%2==0?-.475:.475):0);
        double height=.55;
        if(probes){
            var row=offsets.get(index).split(" ");
            aim=row[0];source="none";picked=nativePicked=false;
            x+=mob.getBbWidth()*Double.parseDouble(row[1]);
            height=Double.parseDouble(row[2]);
        }
        mob.moveTo(x,player.getEyeY()-mob.getBbHeight()*height,player.getZ()+depth,180,0);
        mob.yHeadRot=mob.yBodyRot=180;
        mob.setNoGravity(true);mob.setNoAi(true);mob.setPersistenceRequired();
        if(!level.addFreshEntity(mob))throw new AssertionError(name);
        hp=mob.getHealth();age=elapsed=0;attacked=cancelled=cross=range=false;
        clientDist=clientReach=serverDist=-1;
        id=mob.getId();
    }
}
