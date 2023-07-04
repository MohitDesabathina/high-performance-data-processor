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

    @Test void oneFilePerWorkerAndSameSizeCorruption() throws Exception {
        var data=scratch.resolve("force.csv");
        Main.generate(data,30_000);
        assertEquals(Main.baseline(data,1),Main.aggregate(data,1,16,scratch));
        try(var paths=Files.list(scratch)){
            assertEquals(1,paths.filter(p->p.toString().endsWith(".bin")).count());
        }
        var table=new Main.Table(16,scratch);
        try(table){
            for(int i=0;i<250;i++)table.add(i,i);
        }
        assertEquals(1,table.runs.size());
        var file=table.runs.get(0);
        byte[] corrupted=Files.readAllBytes(file);
        corrupted[26]^=1;
        Files.write(file,corrupted);
        var failure=assertThrows(IOException.class,()->table.merge(new TreeMap<>()));
        assertTrue(failure.getMessage().contains("checksum"));
    }

    @Test void overflowAcrossFrames() throws Exception {
        try(var table=new Main.Table(16,scratch)){
            table.add(0,Long.MAX_VALUE);
            for(int i=1;i<=11;i++)table.add(i,1);
            table.add(0,1);
            assertThrows(ArithmeticException.class,()->table.merge(new TreeMap<>()));
        }
    }

    @Test void parquetCannotSilentlyCoerce() throws Exception {
        for(String expression:List.of("1.5::DOUBLE k, 1::BIGINT v","1::INTEGER k, 2.5::DOUBLE v",
                "1::INTEGER k, NULL::BIGINT v","NULL::INTEGER k, 2::BIGINT v")){
            Path file=scratch.resolve(UUID.randomUUID()+".PARQUET");
            try(var c=Main.connection(1);var s=c.createStatement()){
                s.execute("COPY (SELECT "+expression+") TO "+Main.quote(file)+" (FORMAT PARQUET)");
            }
            assertThrows(IOException.class,()->Main.aggregate(file,1,16,scratch));
            assertThrows(IOException.class,()->Main.baseline(file,1));
        }
    }
}
