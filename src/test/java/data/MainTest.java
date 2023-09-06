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
    @Test void spill()throws Exception{
        var file=root.resolve("in.csv"); Main.generate(file,10003);
        assertEquals(Main.aggregate(file,1,8192,root),Main.aggregate(file,1,1024,root));
        var t=new Main.Table(16,root);
        for(int i=0;i<15;i++)t.add(i,i);
        assertFalse(t.runs.isEmpty());
        Files.writeString(t.runs.get(0),"damage");
        assertThrows(java.io.IOException.class,()->t.merge(new TreeMap<>()));
    }
    @Test void parquet()throws Exception{
        var f=root.resolve("sample.parquet");Main.generate(f,100003);
        assertEquals(Main.baseline(f,2),Main.aggregate(f,2,8192,root));
    }
    @Test @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named="full",matches="true")
    void windows()throws Exception{
        var csv=root.resolve("many.csv");var pq=root.resolve("many.parquet");
        Main.generate(csv,1800000);Main.generate(pq,1800000);
        assertTrue(Files.size(csv)>Main.WINDOW*2L);
        var sql=Main.baseline(csv,4);
        assertEquals(sql,Main.aggregate(csv,4,8192,root));
        assertEquals(sql,Main.aggregate(pq,4,8192,root));
        assertEquals(sql,Main.baseline(pq,4));
    }
}
