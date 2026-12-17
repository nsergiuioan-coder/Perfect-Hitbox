package perfecthitbox;

import net.neoforged.fml.common.Mod;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

@Mod("perfecthitbox")
public final class PerfectHitbox {
    // Optional negotiation marker. No client-supplied geometry, damage, or reach.
    public record Combat() implements CustomPacketPayload {
        public static final Type<Combat> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("perfecthitbox","melee_v1"));
        @Override public Type<Combat> type(){return TYPE;}
    }
    public PerfectHitbox(IEventBus bus) {
        bus.addListener(PerfectHitbox::network);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.register(PoseSync.class);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.register(Variants.class);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.register(Transitions.class);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.register(Melee.class);
        if(VisualSync.ENABLED)net.neoforged.neoforge.common.NeoForge.EVENT_BUS.register(VisualSync.class);
        Melee.profileCount();
    }
    private static void network(RegisterPayloadHandlersEvent event) {
        PoseSync.register(event.registrar("1").optional());
        FrameSync.register(event.registrar("1").optional());
        Transitions.register(event.registrar("1").optional());
        event.registrar("1").optional().playToClient(Combat.TYPE,StreamCodec.unit(new Combat()),(payload,context)->{});
    }
}
