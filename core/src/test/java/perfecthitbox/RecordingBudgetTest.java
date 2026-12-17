package perfecthitbox;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RecordingBudgetTest {
    @Test void noIdleCreditOnUncappedOrStalledFrames(){
        var budget=new RecordingBudget();
        for(int i=1;i<=12;i++)assertTrue(budget.begin(i*16_666_667L,1000,260,false)<=240_000);
        for(int i=13;i<=24;i++)assertTrue(budget.begin(i*16_666_667L,10_000_000,60,false)<=240_000);
        for(int i=25;i<=38;i++)assertTrue(budget.begin(i*27_000_000L,1000,60,false)<=240_000);
    }
    @Test void lightVsyncFramesCanArriveEverySecondRefresh(){
        var budget=new RecordingBudget();
        for(int i=1;i<=5;i++)budget.begin(i*35_000_000L,1_000_000,60,true);
        assertTrue(budget.begin(210_000_000L,1_000_000,60,true)>1_000_000);
        assertTrue(budget.begin(245_000_000L,1_000_000,60,false)<=240_000);
        assertTrue(budget.begin(280_000_000L,12_000_000,60,true)<=240_000);
        assertTrue(budget.begin(415_000_000L,1_000_000,60,true)<=240_000);
    }
    @Test void stableCappedFramesPayDebtAndLoseSpareBudgetImmediatelyOnStall(){
        var budget=new RecordingBudget();
        for(int i=1;i<5;i++)assertTrue(budget.begin(i*16_666_667L,2_000_000,60,false)<=240_000);
        long allowance=budget.begin(5*16_666_667L,2_000_000,60,false);
        assertTrue(allowance>700_000 && allowance<=2_240_000);
        assertTrue(budget.begin(6*16_666_667L,12_000_000,60,false)<=240_000);
        budget.charge(6_000_000);
        assertEquals(0,budget.begin(7*16_666_667L,2_000_000,60,false));
        budget.reset();
        assertTrue(budget.begin(8*16_666_667L,2_000_000,60,false)<=240_000);
    }
}
