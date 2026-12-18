package phlab;
import net.minecraft.gametest.framework.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.neoforged.neoforge.gametest.*;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import java.nio.file.*;
import java.util.*;
import perfecthitbox.Melee;

@Mod("phlab")
@GameTestHolder("phlab")
@PrefixGameTestTemplate(false)
public class ServerLab {
    static int cancelled,applied;
    public ServerLab() { net.neoforged.neoforge.common.NeoForge.EVENT_BUS.register(this); }
    @net.neoforged.bus.api.SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.LOWEST,receiveCanceled=true)
    public void attack(net.neoforged.neoforge.event.entity.player.AttackEntityEvent e) {
        if(!e.isCanceled())applied++;
        System.out.println("PH_ATTACK "+e.getTarget().getId()+" cancelled="+e.isCanceled());
    }
    @net.neoforged.bus.api.SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.LOWEST,receiveCanceled=true)
    public void incoming(net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent e) {
        if(e.isCanceled())cancelled++;
        System.out.println("PH_INCOMING "+e.getEntity().getId()+" cancelled="+e.isCanceled()+" "+e.getOriginalAmount()+" -> "+e.getAmount());
    }
    @net.neoforged.bus.api.SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.LOWEST)
    public void damage(net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Pre e) {
        System.out.println("PH_DAMAGE "+e.getEntity().getId()+" "+e.getOriginalDamage()+" -> "+e.getNewDamage());
    }
    @GameTest(template="empty",timeoutTicks=800)
    public static void validate(GameTestHelper h) {
        if(!FMLEnvironment.dist.isDedicatedServer() || Melee.profileCount()!=160) throw new AssertionError("Wrong side");
        var level=h.getLevel();
        var profile=new com.mojang.authlib.GameProfile(UUID.randomUUID(),"PH_lab");
        var cookie=net.minecraft.server.network.CommonListenerCookie.createInitial(profile,false);
        var player=new ServerPlayer(level.getServer(),level,profile,cookie.clientInformation()) {
            @Override public void attack(Entity target) {
                System.out.println("PH_APPLY "+target.getId()+" "+getAttackStrengthScale(.5f)+" "+getAttributeValue(Attributes.ATTACK_DAMAGE));
                super.attack(target);
            }
        };
        var connection=new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        new io.netty.channel.embedded.EmbeddedChannel(connection);
        player.connection=new net.minecraft.server.network.ServerGamePacketListenerImpl(level.getServer(),connection,player,cookie) {
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet) {}
        };
        var o=h.absolutePos(new BlockPos(2,30,2));
        List<String> masks;
        try { masks=Files.readAllLines(Path.of("rays.txt")); }
        catch(Exception e){throw new RuntimeException(e);}
        List<String> rows=new ArrayList<>();
        rows.add("id,pose,tp,tn,fp,fn,box_tp,box_tn,box_fp,box_fn,aim,selected,attacked,damage,query_ns,total_mask");
        for(int i=0;i<2*masks.size();i++) {
            int index=i;
            h.runAfterDelay(3+i,()->{
                double x=o.getX()+.5, y=o.getY(), z=o.getZ()+.5;
                String[] input=masks.get(index/2).split(" ");
                var type=BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(input[0]));
                Mob mob=(Mob)type.create(level);
                mob.moveTo(x,y,z,0,0);
                mob.setNoGravity(true);mob.setNoAi(true);
                if(!level.addFreshEntity(mob))throw new AssertionError(input[0]);
                var range=player.getAttribute(Attributes.ENTITY_INTERACTION_RANGE);
                player.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(15);
                for(int nPose=0;nPose<(index%2==0?7:1);nPose++) {
                    if(nPose==6) {
                        mob.discard();
                        mob=(Mob)type.create(level);
                        mob.moveTo(x,y,z,0,0);
                        mob.setNoGravity(true);mob.setNoAi(true);
                        if(!level.addFreshEntity(mob))throw new AssertionError(input[0]);
                    }
                    if(!mob.isAlive())throw new AssertionError("Dead during pose grid "+input[0]);
                    int pose=nPose%6;
                    mob.tickCount=(pose+1)*7;
                    int yaw=new int[]{0,35,70,-25,115,-127}[pose],pitch=new int[]{0,5,10,-8,18,-20}[pose];
                    mob.moveTo(x,y,z,yaw,pitch);
                    mob.yBodyRot=yaw;
                    mob.yHeadRot=yaw+new int[]{0,17,34,-12,-32,41}[pose];
                    long ns=0;
                    StringBuilder bits=new StringBuilder();
                    double w=mob.getBbWidth(),height=mob.getBbHeight();
                    double reach=12+4*(pose%3);
                    range.setBaseValue(range.getBaseValue()+reach-player.entityInteractionRange());
                    String mask=input[pose+1];
                    int[] counts=new int[8];
                    int aim=-1;
                    double closest=999;
                    for(int j=0;j<121;j++) {
                        double u=(j%11-5)*.136, v=(j/11+.47)*.106;
                        player.moveTo(x+u*w,y+v*height-player.getEyeHeight(),z+5,180,0);
                        player.setYRot(180);player.setXRot(0);
                        boolean expected=mask.charAt(j)=='1';
                        double score=u*u+(v-.55)*(v-.55);
                        if(expected==(index%2==0) && score<closest){aim=j;closest=score;}
                        if(index%2==1)continue;
                        long start=System.nanoTime();
                        var candidate=Melee.nearest(player);
                        ns+=System.nanoTime()-start;
                        boolean hit=candidate!=null && candidate.entity()==mob;
                        bits.append(hit?'1':'0');
                        var eye=player.getEyePosition(1);
                        boolean box=mob.getBoundingBox().clip(eye,eye.add(0,0,-reach)).isPresent();
                        counts[expected?(hit?0:3):(hit?2:1)]++;
                        counts[4+(expected?(box?0:3):(box?2:1))]++;
                    }
                    String row=input[0]+","+pose;
                    if(index%2==0)for(int n:counts)row+=","+n;
                    else row+=",,,,,,,,";
                    if(nPose==0 && index%2==0)continue;
                    if(pose==0 && aim>=0){
                        double u=(aim%11-5)*.136,v=(aim/11+.47)*.106;
                        player.moveTo(x+u*w,y+v*height-player.getEyeHeight(),z+5,180,0);
                        player.setYRot(180);player.setXRot(0);
                        var candidate=Melee.nearest(player);
                        boolean selected=candidate!=null && candidate.entity()==mob;
                        float hp=mob.getHealth();
                        cancelled=applied=0;
                        player.connection.handleInteract(ServerboundInteractPacket.createAttackPacket(mob,false));
                        row+=","+(index%2==0?"body":"gap")+","+selected+","+applied+","+(hp-mob.getHealth());
                    } else row+=",,,,";
                    rows.add(row+","+ns+","+bits);
                }
                mob.discard();
                if(index+1==2*masks.size()){
                    try{
                        Files.write(Path.of("grid.csv"),rows);
                        var all=new ArrayList<Mob>();
                        for(String key:masks){
                            Mob m=(Mob)BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(key.split(" ")[0])).create(level);
                            int slot=all.size();
                            m.setNoGravity(true);m.setNoAi(true);
                            m.moveTo(x+(slot%13-6)*1.8,y,z-4-(slot/13)*2,0,0);
                            if(!level.addFreshEntity(m))throw new AssertionError("Crowd spawn");
                            all.add(m);
                        }
                        var times=new ArrayList<String>();
                        times.add("sample,query_ns");
                        range.setBaseValue(range.getBaseValue()+16-player.entityInteractionRange());
                        player.moveTo(x,y+1-player.getEyeHeight(),z,180,0);
                        for(int j=-300;j<1200;j++){
                            player.setYRot((float)(180+Math.sin(j*.1)*23));
                            for(Mob m:all){
                                m.tickCount++;
                                m.yBodyRot=j%180;
                                m.yHeadRot=m.yBodyRot+j%41;
                                m.setXRot(j%24);
                            }
                            long start=System.nanoTime();
                            var hit=Melee.nearest(player);
                            long ns=System.nanoTime()-start;
                            if(j>=0)times.add(j+","+ns);
                        }
                        Files.write(Path.of("server-timing.csv"),times);
                        all.forEach(Entity::discard);
                    }
                    catch(Exception e){throw new RuntimeException(e);}
                    h.succeed();
                }
            });
        }
    }
}
