package perfecthitbox;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AngularStorageTest {
    @Test void shareEqualRowsWithoutMergingDistinctTablesOrChangingInput(){
        var rows=new short[9][];
        for(int i=0;i<rows.length;i++)rows[i]=new short[]{0,1,2};
        rows[5][2]=1;
        var samples=new short[][]{{1,2,3},{1,2,3}};
        var result=new MotionCurves(0,0,1,2,samples,rows,3,4095,false,null);
        assertSame(result.slots[0],result.slots[8]);
        assertNotSame(result.slots[0],result.slots[5]);
        assertNotSame(rows[0],rows[8]);
        assertEquals(2*3+2*3,result.cost());
        for(int i=0;i<rows.length;i++)assertArrayEquals(rows[i],result.slots[i]);
    }
}
