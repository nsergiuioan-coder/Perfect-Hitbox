package perfecthitbox;

import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UniformScaleTest {
    private static Surface mesh(double scale){
        return new Surface(new double[]{-scale,0,scale, 0,2*scale,0, scale,0,-2*scale, 0,-scale,scale},
            new int[]{0,1,2, 0,2,3});
    }

    private static UniformScale.Sample sample(double scale){
        return new UniformScale.Sample(mesh(scale),Map.of(7,20.,21,scale));
    }

    @Test void acceptsTwoSizesAndFloatRendererRoundoff(){
        var third=sample(4.5);
        third.mesh().xyz()[5]+=0.000002;
        assertEquals(21,UniformScale.infer(sample(3),sample(3),third));
        assertEquals(21,UniformScale.infer(third,sample(3),sample(3)));
        assertEquals(21,UniformScale.infer(sample(1./64),sample(1),sample(64)));
    }

    @Test void appliesAVisualScaleOnlyOnce(){
        double s=3.049318;
        assertEquals(1.,UniformScale.residual(s,(float)(.5*s),(float)(.7*s),.5,.7));
        assertEquals(1.,UniformScale.residual(.25,.125,.25,.5,1));
        assertEquals(s,UniformScale.residual(s,.5,.7,.5,.7));
        assertEquals(s,UniformScale.residual(s,.5*s,.7,.5,.7));
        assertTrue(Double.isNaN(UniformScale.residual(0,.5,.7,.5,.7)));
    }

    @Test void needsMultipleIndependentObservationsAndEnoughVariation(){
        assertEquals(-1,UniformScale.infer(sample(1),sample(2)));
        assertEquals(-1,UniformScale.infer(sample(1),sample(1),sample(1)));
        assertEquals(-1,UniformScale.infer(sample(1),sample(1.001),sample(.999)));
        assertEquals(-1,UniformScale.infer(sample(1),sample(2),new UniformScale.Sample(mesh(3),Map.of(7,20.))));
    }

    @Test void rejectsMultipleEquallyPredictiveFields(){
        var a=new UniformScale.Sample(mesh(1),Map.of(2,1.,3,.5));
        var b=new UniformScale.Sample(mesh(2),Map.of(2,2.,3,1.));
        var c=new UniformScale.Sample(mesh(3),Map.of(2,3.,3,1.5));
        assertEquals(-1,UniformScale.infer(a,b,c));
        var d=new UniformScale.Sample(mesh(4),Map.of(2,4.,3,1.5));
        assertEquals(2,UniformScale.infer(a,b,c,d));
    }

    @Test void rejectsLocalChangesEvenWhenBoundsAndMostVerticesStillAgree(){
        var third=sample(3);
        third.mesh().xyz()[11]-=.01;
        assertEquals(-1,UniformScale.infer(sample(1),sample(2),third));
        var shifted=sample(3);
        for(int i=1;i<shifted.mesh().xyz().length;i+=3)shifted.mesh().xyz()[i]+=.1;
        assertEquals(-1,UniformScale.infer(sample(1),sample(2),shifted));
        var wrongValue=new UniformScale.Sample(mesh(3),Map.of(21,3.2));
        assertEquals(-1,UniformScale.infer(sample(1),sample(2),wrongValue));
    }

    @Test void rejectsDifferentTopologyInvalidCornersAndEmptyOrCollinearMeshes(){
        var reordered=sample(3);
        reordered.mesh().indices()[5]=1;
        assertEquals(-1,UniformScale.infer(sample(1),sample(2),reordered));
        var invalid=sample(3);
        invalid.mesh().xyz()[11]=Double.NaN;
        assertEquals(-1,UniformScale.infer(sample(1),sample(2),invalid));
        for(int[] indices:new int[][]{{},{0,1},{0,1,2},{0,1,3}}){
            var samples=new UniformScale.Sample[3];
            for(int i=0;i<3;i++){
                double s=i+1;
                var line=new Surface(new double[]{0,0,0, s,0,0, 2*s,0,0},indices);
                samples[i]=new UniformScale.Sample(line,Map.of(2,s));
            }
            assertEquals(-1,UniformScale.infer(samples));
        }
    }

    @Test void candidateMustStayWithinBoundsForEverySample(){
        for(double v:new double[]{0,-1,.015,65,Double.NaN,Double.POSITIVE_INFINITY}){
            var third=new UniformScale.Sample(mesh(Double.isFinite(v)?v:3),Map.of(21,v));
            assertEquals(-1,UniformScale.infer(sample(1),sample(2),third));
        }
    }
}
