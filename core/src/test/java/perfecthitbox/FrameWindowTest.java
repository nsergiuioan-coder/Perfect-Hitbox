package perfecthitbox;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrameWindowTest {
    private final FrameWindow window=new FrameWindow();

    private void issue(int tick){
        window.issue(tick,2L*tick,2L*tick+1);
    }
    @Test void threeDistinctFastEchoesAllowOnlyZeroDelayDuringClockWarmup(){
        for(int tick=1;tick<=3;tick++){
            long sent=tick*50_000_000L;
            window.issue(tick,2L*tick,2L*tick+1,sent);
            assertTrue(window.acknowledge(tick,2L*tick,sent+20_000_000L));
            if(tick<3)assertEquals(TrackedMotion.NO_MATCH,window.measuredDelay(tick));
        }
        assertEquals(0,window.measuredDelay(3));
        assertEquals(TrackedMotion.NO_MATCH,window.measuredDelay(4));
        assertTrue(window.acknowledge(4,7,210_000_000L));
        assertEquals(TrackedMotion.NO_MATCH,window.measuredDelay(4));
        assertFalse(window.acknowledge(4,7,210_000_001L));
        assertEquals(TrackedMotion.NO_MATCH,window.measuredDelay(4));
    }

    @Test void slowStaleAndInconsistentRepliesDoNotReplaceThePingClock(){
        for(int ms:new int[]{50,151,200}){
            var w=new FrameWindow();
            for(int i=1;i<=3;i++){
                long sent=50_000_000L*i;
                w.issue(i,2L*i,2L*i+1,sent);
                assertTrue(w.acknowledge(i+ms/50,i*2L,sent+ms*1_000_000L));
            }
            assertEquals(TrackedMotion.NO_MATCH,w.measuredDelay(3+ms/50));
        }
        for(int i=1;i<=3;i++){
            long sent=50_000_000L*i;
            window.issue(i,2L*i,2L*i+1,sent);
            assertTrue(window.acknowledge(i,2L*i,sent+(i==3?48:5)*1_000_000L));
        }
        assertEquals(TrackedMotion.NO_MATCH,window.measuredDelay(3));
    }

    @Test void visibleAgeOnlyRefinesOneTickWithinKnownHistory(){
        for(int i=1;i<=70;i++){
            issue(i);
            assertTrue(window.acknowledge(i,i*2L));
        }
        assertEquals(22,window.observedPhase(48,21));
        assertEquals(22,window.observedPhase(48,23));
        assertEquals(19,window.observedPhase(48,19));
        assertEquals(47,window.observedPhase(1,47));
        assertTrue(window.acknowledge(71,141));
        assertEquals(23,window.observedPhase(48,22));
    }

    @Test void firstEchoCanFollowSpawnByOneTickButNeverOverrideTheServerClockByTwo(){
        int[] ticks={609,610,611,611,613,613,615,616,616,618,619};
        int prev=608;
        for(int tick:ticks){
            for(int t=prev+1;t<=tick;t++)issue(t);
            assertTrue(window.acknowledge(tick,2L*tick+(tick==prev?1:0)));
            prev=tick;
        }
        assertEquals(10,window.observedPhase(608,9));
        assertEquals(10,window.observedPhase(608,11));
        assertEquals(8,window.observedPhase(608,8));
        assertEquals(9,window.observedPhase(607,9));
    }
    @Test void splitPacketsAreLimitedByTheOriginalReceiptAndTheArmTime(){
        assertTrue(FrameWindow.freshAttack(1086,1085,1085,40_000_000L,9_000_000L));
        assertFalse(FrameWindow.freshAttack(1087,1085,1085,40_000_000L,9_000_000L));
        assertFalse(FrameWindow.freshAttack(1086,1085,1083,40_000_000L,9_000_000L));
        assertFalse(FrameWindow.freshAttack(1086,1085,1085,95_000_001L,9_000_000L));
        assertFalse(FrameWindow.freshAttack(1086,1085,1085,80_000_000L,50_000_001L));
        assertFalse(FrameWindow.freshAttack(1085,1086,1085,20_000_000L,0));
        assertFalse(FrameWindow.freshAttack(1086,1085,1086,20_000_000L,0));
    }
    @Test void onlyTheCurrentConfirmedMarkerCanRepeatOnce(){
        assertFalse(window.acknowledge(0,0));
        issue(0);
        assertFalse(window.acknowledge(0,1));
        assertTrue(window.acknowledge(0,0));
        assertFalse(window.acknowledge(0,0));
        issue(1);
        assertTrue(window.acknowledge(1,1));
        assertFalse(window.acknowledge(1,1));
        assertNull(window.history(1,0));
        assertTrue(window.acknowledge(1,2));
        assertArrayEquals(new int[]{0,0,1},window.history(1,0));
        issue(2);
        assertTrue(window.acknowledge(2,4));
        assertFalse(window.acknowledge(2,3));
        assertFalse(window.acknowledge(2,2));
    }

    @Test void droppedEchoInvalidatesOnlyTheSpanningAnimationSequence(){
        for(int tick=1;tick<=6;tick++){
            issue(tick);
            assertTrue(window.acknowledge(tick,2L*tick));
            if(tick==3){
                assertTrue(window.acknowledge(3,7));
                assertFalse(window.acknowledge(3,7));
            }
        }
        assertNotNull(window.history(6,0));
        assertNull(window.walkFrames(1,5));
        assertEquals(5,window.observedPhase(1,5));
        assertArrayEquals(new int[]{4,5,6},window.walkFrames(4,2));
        assertEquals(2,window.observedPhase(4,1));
    }

    @Test void floodLimitCountsOnlyValidRepliesAndIsPerReceiptTick(){
        for(int tick=1;tick<=4;tick++)issue(tick);
        for(int i=0;i<100;i++)assertFalse(window.acknowledge(4,-1));
        assertTrue(window.acknowledge(4,2));
        assertTrue(window.acknowledge(4,6));
        assertFalse(window.acknowledge(4,8));
        assertNull(window.history(4,1));
        assertFalse(window.acknowledge(5,4));
        assertTrue(window.acknowledge(5,8));
        assertArrayEquals(new int[]{1,3,4},window.history(5,1));
    }

    @Test void acceptFourTicksAtMostAndRequireRecentConsistentHistory(){
        for(int tick=1;tick<=8;tick++){
            issue(tick);
            if(tick>4)assertTrue(window.acknowledge(tick,2L*(tick-4)));
        }
        assertArrayEquals(new int[]{1,2,3,4},window.history(8,3));
        assertNull(window.history(8,2.74));
        assertNull(window.history(8,2.74,32_000_000L));
        assertNotNull(window.history(8,2.75));
        assertNull(window.history(9,3));
        assertNull(window.history(7,3));
        assertFalse(window.acknowledge(10,10));
        for(double rtt:new double[]{-1,3.01,Double.NaN,Double.POSITIVE_INFINITY})
            assertNull(window.history(8,rtt));
    }

    @Test void aStaleDeliveryInvalidatesEvenAnOtherwisePlausibleRtt(){
        for(int tick=1;tick<=3;tick++){
            issue(tick);
            assertTrue(window.acknowledge(tick,2L*tick));
        }
        assertNotNull(window.history(4,1));
        assertNull(window.history(5,2));
        assertNull(window.history(3,1.26));
        for(int tick=4;tick<=7;tick++)issue(tick);
        assertTrue(window.acknowledge(7,8));
        assertNull(window.history(7,3));
    }

    @Test void serverMeasuredRoundTripCanCorroborateAFreshFirstEcho(){
        for(int tick=1;tick<=3;tick++){
            issue(tick);
            assertTrue(window.acknowledge(tick,2L*tick));
        }
        assertNull(window.history(3,1.26));
        assertArrayEquals(new int[]{1,2,3},window.history(3,1.258818,32_000_000L));
        assertArrayEquals(new int[]{1,2,3},window.history(3,1.26,32_000_000L));
        assertNotNull(window.history(3,1.26,23_000_000L));
        for(long nanos:new long[]{-1,0,22_999_999L,50_000_000L,Long.MAX_VALUE})
            assertNull(window.history(3,1.26,nanos));
        assertNull(window.history(3,Double.NaN,32_000_000L));
        // The next issue need not invalidate a split arm and attack.
        issue(4);
        assertNotNull(window.history(3,1.26,32_000_000L));
        issue(5);
        assertNull(window.history(3,1.26,32_000_000L));
    }

    @Test void measuredFirstEchoCanLandOneTickBeforeTheSmoothedEstimate(){
        long ms=1_000_000L;
        for(int tick=1;tick<=4;tick++)window.issue(tick,2L*tick,2L*tick+1,tick*50*ms);
        assertTrue(window.acknowledge(3,2,155*ms));
        assertTrue(window.acknowledge(4,4,201*ms));
        assertTrue(window.acknowledge(4,6,249*ms));
        assertArrayEquals(new int[]{1,2,3},window.history(4,2.48));
        assertNull(window.history(4,2.8)); // over 40 ms away
        assertNull(window.history(6,2.48)); // stale
        assertFalse(window.acknowledge(4,8,249*ms)); // quota
        assertNull(window.history(4,2.48));
    }

    @Test void oneTickReceiptStillUsesMonotonicTimeWhenServerTickRunsLong(){
        for(int tick=1;tick<=3;tick++){
            long start=tick*60_000_000L;
            window.issue(tick,2L*tick,2L*tick+1,start);
            assertTrue(window.acknowledge(tick+1,2L*tick,start+119_000_000L));
        }
        assertArrayEquals(new int[]{1,2,3},window.history(4,2.48));
        assertNull(window.history(4,2.30)); // 119 ms was later than the 115 ms estimate
    }

    @Test void freshEchoExceptionDoesNotAcceptRepeatsOrAnOlderThanEstimatedMarker(){
        for(int tick=1;tick<=5;tick++){
            long start=tick*50_000_000L;
            window.issue(tick,2L*tick,2L*tick+1,start);
            assertTrue(window.acknowledge(tick+1,2L*tick,start+98_000_000L));
        }
        assertTrue(window.acknowledge(6,11,349_000_000L));
        assertNull(window.history(6,2.4));
        window.issue(7,14,15,350_000_000L);
        assertTrue(window.acknowledge(10,14,445_000_000L));
        assertNull(window.history(10,1.7));
    }

    @Test void measuredDurationCannotReviveRepeatQuotaOrStaleHistory(){
        for(int tick=1;tick<=3;tick++){
            issue(tick);
            assertTrue(window.acknowledge(tick,2L*tick));
        }
        assertTrue(window.acknowledge(3,7));
        assertNull(window.history(3,1.26,32_000_000L));
        assertFalse(window.acknowledge(3,6));
        assertNull(window.history(3,1.26,32_000_000L));
        issue(4);
        issue(5);
        assertTrue(window.acknowledge(5,8));
        assertTrue(window.acknowledge(5,10));
        assertNull(window.history(5,1.26,32_000_000L));
        assertFalse(window.acknowledge(5,11));
        assertNull(window.history(5,1.26,32_000_000L));
        issue(6);
        issue(7);
        assertTrue(window.acknowledge(7,12));
        assertNull(window.history(7,2.26,32_000_000L));
    }

    @Test void jumpsAndMissingIssuesRequireFreshEvidence(){
        for(int tick=1;tick<=7;tick++){
            issue(tick);
            if(tick>=4 && tick<=6)assertTrue(window.acknowledge(tick,2L*(tick-3)));
        }
        assertTrue(window.acknowledge(7,14));
        assertNull(window.history(7,0));
        issue(8);
        assertTrue(window.acknowledge(8,15));
        assertTrue(window.acknowledge(8,16));
        assertArrayEquals(new int[]{7,7,8},window.history(8,0));
        issue(10);
        assertNull(window.history(10,2));
        assertFalse(window.acknowledge(10,17));
        assertTrue(window.acknowledge(10,20));
        assertNull(window.history(10,0));
    }

    @Test void cannotReissueTheLastConfirmedTickOrBorrowItsRepeat(){
        issue(6);
        assertTrue(window.acknowledge(6,12));
        window.issue(6,123,456);
        assertFalse(window.acknowledge(6,123));
        assertFalse(window.acknowledge(6,456));
        issue(7);
        assertTrue(window.acknowledge(7,14));
        assertNull(window.history(7,0));
    }

    @Test void cannotAliasTokensOrConfirmAMarkerBeforeItWasIssued(){
        assertThrows(IllegalArgumentException.class,()->window.issue(1,11,11));
        window.issue(1,Long.MIN_VALUE,Long.MAX_VALUE);
        assertThrows(IllegalArgumentException.class,()->window.issue(2,2,Long.MIN_VALUE));
        assertThrows(IllegalArgumentException.class,()->window.issue(2,Long.MAX_VALUE,3));
        assertFalse(window.acknowledge(0,Long.MIN_VALUE));
        assertTrue(window.acknowledge(1,Long.MIN_VALUE));
        assertTrue(window.acknowledge(1,Long.MAX_VALUE));
    }

    @Test void longRunsKeepOnlyEighteenEchoesAndReturnIndependentArrays(){
        for(int tick=1;tick<=40;tick++){
            issue(tick);
            assertTrue(window.acknowledge(tick,2L*tick));
            if(tick==36)assertTrue(window.acknowledge(tick,73));
        }
        assertFalse(window.acknowledge(40,48));
        int[] values=window.history(40,0);
        assertArrayEquals(new int[]{24,25,26,27,28,29,30,31,32,33,34,35,36,36,37,38,39,40},values);
        values[0]=0;
        assertEquals(24,window.history(40,0)[0]);
    }
}
