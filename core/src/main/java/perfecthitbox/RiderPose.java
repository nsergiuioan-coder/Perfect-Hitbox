package perfecthitbox;

/** Matches the body frame used for seated riders of living mounts. */
public final class RiderPose {
    private RiderPose(){}
    // Beyond 50 degrees the renderer turns the torso by one fifth of the
    // clamped difference. The head can reach 85 * 0.8 = 68 degrees.
    public static final int MAX_YAW=68;
    public static int yaw(int index){return (index%3-1)*MAX_YAW;}
    public static float body(float head,float mountBody){
        float delta=(head-mountBody)%360f;
        if(delta>=180)delta-=360;
        if(delta< -180)delta+=360;
        delta=Math.max(-85,Math.min(85,delta));
        float body=head-delta;
        if(delta*delta>2500)body+=delta*.2f;
        return body;
    }
}
