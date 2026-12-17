package perfecthitbox;

import java.io.IOException;
import java.util.Arrays;

/** Per-connection assembly. The caller must authorize the ticket before
 * accepting each segment, and retire it on completion, failure or expiry. */
public final class PoseSegments {
    public static final int CHUNK=30012,MAX_TICKET=0x0fffffff;
    public static final int PARTS=(PoseBundle.MAX_BYTES+CHUNK-1)/CHUNK;
    private static final int LIFETIME=100;
    private final int ticket,start;
    private int size;
    private byte[] buffer;
    private boolean closed;
    public PoseSegments(int ticket,int tick){
        if(ticket<=0 || ticket>MAX_TICKET)throw new IllegalArgumentException("Invalid ticket");
        this.ticket=ticket;
        start=tick;
    }
    public static int ticket(int header){return header>>>4;}
    public int ticket(){return ticket;}
    public boolean expired(int now){return now-start<0 || now-start>LIFETIME;}
    public static int header(int ticket,int index,boolean more){
        if(ticket<=0 || ticket>MAX_TICKET || index<0 || index>=PARTS || (index==PARTS-1 && more))
            throw new IllegalArgumentException("Invalid segment header");
        return ticket<<4 | index<<1 | (more?1:0);
    }
    public byte[] accept(int header,int now,byte[] data)throws IOException{
        int index=(header>>>1)&7;
        boolean more=(header&1)!=0;
        if(closed || expired(now) || ticket(header)!=ticket || index*CHUNK!=size ||
           data==null || data.length==0 || data.length>CHUNK ||
           (more && (data.length!=CHUNK || index==PARTS-1)) || size+data.length>PoseBundle.MAX_BYTES){
            closed=true;
            throw new IOException("Malformed or expired pose segment");
        }
        if(!more){
            closed=true;
            if(size==0)return data;
            byte[] result=Arrays.copyOf(buffer,size+data.length);
            System.arraycopy(data,0,result,size,data.length);
            return result;
        }
        if(buffer==null)buffer=new byte[(PARTS-1)*CHUNK];
        System.arraycopy(data,0,buffer,size,data.length);
        size+=data.length;
        return null;
    }
}
