package wenjian.reader;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static wenjian.reader.Publication.*;
import static wenjian.reader.Publication.Route.*;

class PublicationTest {
    @Test void namingIsNotEnough() {
        assertEquals(UNAVAILABLE,route(false,true,true,false,false));
        assertEquals(CREATE_NOTE,route(false,true,true,true,false));
        assertEquals(BIND,route(false,true,true,false,true));
        assertEquals(BIND,route(false,true,true,true,true));
        assertEquals(UNAVAILABLE,route(false,false,true,false,true));
    }
    @Test void physicalCopiesDoNotRetarget() {
        for(boolean held:new boolean[]{true,false})for(boolean op:new boolean[]{true,false})
            for(boolean journal:new boolean[]{true,false})for(boolean named:new boolean[]{true,false})
                assertEquals(OPEN,route(true,held,named,journal,op));
    }
    @Test void onlyAnOpenHandheldUnsealedPageCanChange() {
        assertFalse(mayWrite(false,true,false,2,2,"改写"));
        assertFalse(mayWrite(true,false,false,2,2,"改写"));
        assertFalse(mayWrite(true,true,true,2,2,"改写"));
        assertFalse(mayWrite(true,true,false,2,3,"改写"));
        assertFalse(mayWrite(true,true,false,13,13,"改写"));
        assertFalse(mayWrite(true,true,false,0,0,"改写"));
        assertTrue(mayWrite(true,true,false,12,12,"林".repeat(128)));
        assertFalse(mayWrite(true,true,false,12,12,"林".repeat(129)));
        assertFalse(mayWrite(true,true,false,12,12,"§k"));
    }
}
