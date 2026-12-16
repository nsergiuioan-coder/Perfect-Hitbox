package perfecthitbox;

import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;

/** Read the action tag without invoking any gameplay code. */
public final class AttackAction implements ServerboundInteractPacket.Handler {
    public boolean attack;
    @Override public void onAttack(){attack=true;}
    @Override public void onInteraction(InteractionHand hand){}
    @Override public void onInteraction(InteractionHand hand,Vec3 position){}
}
