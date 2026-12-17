package perfecthitbox;

/** One server estimate of the pose seen by a remote player tracking a mob.
 * The estimate is independent of when and how often the scene was queried. */
public record RemoteAnimation(int elapsed,int firstUpdate) {
    private static final int FIRST_SAMPLE_AGE=1, MAX_DELAY_TICKS=3;

    /**
     * Both ages come from the server mob. StartTracking follows the spawn
     * bundle, so a newly paired player sees a fresh clock even for old mobs.
     * The server's round trip estimate covers spawn delivery and attack return.
     * No additional movement interpolation delay applies to animation time.
     */
    public static RemoteAnimation phase(int trackedAge,int currentAge,double delayTicks) {
        int delay=Double.isFinite(delayTicks)
                ? (int)Math.round(Math.clamp(delayTicks,0,MAX_DELAY_TICKS)) : 0;
        int age=trackedAge>=0 && currentAge>=trackedAge ? currentAge-trackedAge : 0;
        int elapsed=Math.max(0,age-FIRST_SAMPLE_AGE-delay);
        // PoseRecorder starts at client tick one. Relative renderers are
        // approximated as continuously visible from pairing, one step per tick.
        return new RemoteAnimation(elapsed,1);
    }
}
