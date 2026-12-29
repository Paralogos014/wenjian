package wenjian;

import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import wenjian.reader.Shelf;
import static org.junit.jupiter.api.Assertions.*;

class LegacyPolicyTest {
    @Test void policyAppliesToOldCopiesEvenWhenSidecarIsInvalid(@TempDir Path root)throws Exception{
        var pdf=new Shelf.Ref("public.v2.PDF","digest",1);
        assertFalse(ReadingDesk.managed(root,pdf));
        Files.writeString(root.resolve("public.v2.json"),"{");
        assertTrue(ReadingDesk.managed(root,pdf));
        assertFalse(ReadingDesk.managed(root,new Shelf.Ref("public.v2.txt","digest",1)));
    }
}
