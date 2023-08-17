package data;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class MainTest {
    Path root;
    @BeforeEach void start()throws Exception{root=Files.createTempDirectory(Path.of("target"),"inputs");}
    @Test void aggregate()throws Exception{
        var file=root.resolve("input.csv");
        Files.writeString(file,"0,7\r\n4,-2\n0,8");
        var result=Main.aggregate(file,3,16,root);
        assertEquals(new Main.Stats(2,15,7,8),result.get(0));
        assertEquals(-2,result.get(4).sum());
    }
    @Test void errors()throws Exception{
        var file=root.resolve("input.csv");
        for(String row:List.of("1,","x,3","2,3,4","1,9223372036854775807\n1,1","12, 8","-1,2","1,+4")){
            var malformed=Files.createTempFile(root,"bad",".csv");Files.writeString(malformed,row);
            assertThrows(java.util.concurrent.ExecutionException.class,()->Main.aggregate(malformed,2,32,root));
        }
        Files.createFile(file);
        assertThrows(FileAlreadyExistsException.class,()->Main.generate(file,200));
        assertThrows(IllegalArgumentException.class,()->Main.aggregate(file,0,32,root));
    }
    
    
    
}
