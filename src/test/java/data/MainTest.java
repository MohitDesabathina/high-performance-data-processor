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
    
    
    
    
}
