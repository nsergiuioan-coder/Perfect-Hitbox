import java.io.*;
import java.nio.file.*;
import java.util.*;
import perfecthitbox.*;

/** Diagnostic only. Replay measured rays against a profile, never edit the cache.
 * Discard a simulation if it cannot reproduce the actual server mask. */
public class ReplayGrid {
    static final Map<String,PoseBundle> profiles=new HashMap<>();
    static int diff(String a,String b){
        int n=0;
        for(int i=0;i<121;i++)if(a.charAt(i)!=b.charAt(i))n++;
        return n;
    }
    static String mask(PoseProfile p,Ray[] rays,double w,double h,double yaw,double head,double pitch,
                       int age,int step,int id){
        var m=new StringBuilder(121);
        for(var r:rays)m.append(p.distance(r,w,h,yaw,head,pitch,Math.max(0,age),step,id)<=r.reach()?'1':'0');
        return m.toString();
    }
    public static void main(String[] args)throws Exception{
        var lines=new BufferedReader(new InputStreamReader(System.in));
        System.out.println("index,id,pose,replay_delta,observed,previous,next,sparse,neutral_head,neutral_pitch,alternate,larger,smaller");
        for(String line;(line=lines.readLine())!=null;){
            var t=line.split("\\t");
            if(!profiles.containsKey(t[3]))profiles.put(t[3],PoseBundle.read(Files.readAllBytes(Path.of(args[0],t[3]))));
            var bundle=profiles.get(t[3]);
            boolean alt=bundle.selector()==PoseBundle.EQUIPMENT
                ? bundle.equipment()==Long.parseLong(t[4]) : Boolean.parseBoolean(t[4]);
            var p=bundle.select(alt);
            int id=Integer.parseInt(t[5]),age=Integer.parseInt(t[6])-1;
            double w=(float)Double.parseDouble(t[7]),h=(float)Double.parseDouble(t[8]);
            double yaw=Double.parseDouble(t[9]),head=Double.parseDouble(t[10])-yaw,pitch=Double.parseDouble(t[11]);
            double reach=Double.parseDouble(t[12]);
            var rays=new Ray[121];
            for(int j=0;j<121;j++)rays[j]=new Ray(new Vec((j%11-5)*.136*w,(j/11+.47)*.106*h,5),new Vec(0,0,-1),reach);
            var baseline=mask(p,rays,w,h,yaw,head,pitch,age,1,id);
            int delta=diff(t[13],baseline);
            var client=t[14];
            System.out.printf("%s,%s,%s,%d,%d",t[0],t[1],t[2],delta,diff(client,t[13]));
            if(delta==0){
                int step=Integer.parseInt(t[15]);
                for(String m:new String[]{
                    mask(p,rays,w,h,yaw,head,pitch,age-1,1,id),
                    mask(p,rays,w,h,yaw,head,pitch,age+1,1,id),
                    mask(p,rays,w,h,yaw,head,pitch,age+1,step,id),
                    mask(p,rays,w,h,yaw,0,pitch,age,1,id),
                    mask(p,rays,w,h,yaw,head,0,age,1,id),
                    bundle.alternate()==null?baseline:mask(bundle.select(!alt),rays,w,h,yaw,head,pitch,age,1,id),
                    mask(p,rays,w*1.01,h*1.01,yaw,head,pitch,age,1,id),
                    mask(p,rays,w*.99,h*.99,yaw,head,pitch,age,1,id)
                })System.out.print(","+diff(client,m));
            }
            System.out.println();
        }
    }
}
