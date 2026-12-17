package perfecthitbox;

import static org.junit.jupiter.api.Assertions.*;
import static perfecthitbox.PoseSegments.*;
import java.util.Arrays;
import java.io.IOException;
import org.junit.jupiter.api.Test;

class PoseSegmentsTest {
    @Test void allBoundariesAndHighTicket()throws Exception{
        for(int n:new int[]{1,CHUNK,CHUNK+1,2*CHUNK,2*CHUNK+1,3*CHUNK,3*CHUNK+1,4*CHUNK,4*CHUNK+1,5*CHUNK,5*CHUNK+1,6*CHUNK,6*CHUNK+1,PoseBundle.MAX_BYTES}){
            byte[] source=new byte[n];
            new java.util.Random(31).nextBytes(source);
            var received=new PoseSegments(MAX_TICKET,50);
            for(int offset=0;offset<n;offset+=CHUNK){
                int end=Math.min(n,offset+CHUNK);
                var part=received.accept(header(MAX_TICKET,offset/CHUNK,end<n),51,Arrays.copyOfRange(source,offset,end));
                if(end<n)assertNull(part);
                else assertArrayEquals(source,part);
            }
            assertThrows(IOException.class,()->received.accept(header(MAX_TICKET,0,false),52,new byte[]{1}));
        }
    }
    @Test void rejectsLongFinalSegmentAndInvalidHeader(){
        var s=new PoseSegments(1,0);
        for(int i=0;i<PARTS-1;i++){
            int h=header(1,i,true);
            assertNull(assertDoesNotThrow(()->s.accept(h,50,new byte[CHUNK])));
        }
        assertThrows(IOException.class,()->s.accept(header(1,PARTS-1,false),50,new byte[CHUNK]));
        assertThrows(IllegalArgumentException.class,()->header(1,PARTS,false));
        assertThrows(IllegalArgumentException.class,()->header(MAX_TICKET+1,0,false));
    }
    @Test void rejectsCrossTicketReplayTruncationAndReordering()throws Exception{
        var chunk=new byte[CHUNK];
        for(int h:new int[]{header(2,1,false),header(1,0,true),header(1,2,false),header(1,3,false)}){
            var s=new PoseSegments(1,40);
            assertNull(s.accept(header(1,0,true),40,chunk));
            assertThrows(IOException.class,()->s.accept(h,41,chunk));
            assertThrows(IOException.class,()->s.accept(header(1,1,false),42,chunk));
        }
        assertThrows(IOException.class,()->new PoseSegments(1,0).accept(header(1,0,true),1,new byte[]{1}));
        assertThrows(IOException.class,()->new PoseSegments(1,0).accept(header(1,0,false),101,chunk));
        assertThrows(IOException.class,()->new PoseSegments(1,0).accept(header(1,0,false),1,new byte[0]));
        assertThrows(IllegalArgumentException.class,()->header(1,PARTS-1,true));
    }
}
