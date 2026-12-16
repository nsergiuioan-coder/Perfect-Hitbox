package perfecthitbox.client;

import java.util.Optional;
import java.util.UUID;
import perfecthitbox.*;

public final class AttackSmoke {
    static final Vec O=new Vec(0,0,0);
    static final Ray R=new Ray(O,new Vec(0,0,1),16);
    static final UUID ID=new UUID(1,2);
    static AttackPick.Entry sample(double t,double wall) {
        return AttackPick.fresh(ID,new Preload.Placed(O,(o,r,w)->Optional.of(new Hit(3,t))),R,wall);
    }
    static void expect(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args) {
        expect(sample(16,17).hit().distance()==16);
        expect(sample(16,16).hit()==null);
        expect(sample(Math.nextUp(16.0),20).hit()==null);
        expect(sample(-1,20).source()==AttackPick.Source.INVALID);
        expect(sample(Double.NaN,20).source()==AttackPick.Source.INVALID);
        var miss=AttackPick.fresh(ID,new Preload.Placed(O,(o,r,w)->Optional.empty()),R,20);
        expect(miss.hit()==null && miss.source()==AttackPick.Source.CLICK);
        var guard=new Preload.Frame(new org.joml.Matrix4f().translation(-8,0,0));
        var origin=new Vec(8,0,0);
        guard.aim(origin,R);
        guard.add(Preload.bake(new float[]{-1,-1,0,1,-1,0,1,1,0,-1,1,0},false),
            new org.joml.Matrix4f().translation(8,0,3),0);
        var moved=new Ray(origin,R.unitDirection(),16);
        expect(!guard.covers(origin,moved));
        System.out.println("OK click bounds, wall, invalid response, filtered pose");
    }
}
