package data;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ExecutionException;

import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class BoundaryTest {
    private Path scratch;

    @BeforeEach void start() throws IOException {
        scratch=Files.createTempDirectory(Path.of("target"),"boundaries");
    }

    private Path csv(String contents) throws IOException {
        return Files.writeString(Files.createTempFile(scratch,"rows",".csv"),contents);
    }

    @Test void signedLimitsAndFraming() throws Exception {
        var valid=csv("2147483647,-9223372036854775808\r\n1,9223372036854775807\n2,"+"0".repeat(57)+"1");
        var map=Main.aggregate(valid,2,16,scratch);
        assertEquals(Long.MIN_VALUE,map.get(Integer.MAX_VALUE).sum());
        assertEquals(Long.MAX_VALUE,map.get(1).sum());
        assertEquals(1,map.get(2).sum());
        for(String row:List.of("1,1\r","1,1\r0,2","1,\r\n","1,1\n\n","2147483648,1",
                "1,-9223372036854775809","1,9223372036854775808","1,"+"0".repeat(59))){
            var malformed=csv("2,3\n"+row);
            var thrown=assertThrows(ExecutionException.class,()->Main.aggregate(malformed,1,16,scratch));
            assertInstanceOf(IOException.class,thrown.getCause());
            assertTrue(thrown.getCause().getMessage().contains("byte"));
        }
    }

    

    

    
}
