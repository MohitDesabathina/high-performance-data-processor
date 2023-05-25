package data;
import java.util.concurrent.TimeUnit;
import java.nio.file.*;
import org.openjdk.jmh.annotations.*;

@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations=2,time=1)
@Measurement(iterations=4,time=1)
@Fork(1)
public class ScanBench {
    Path file,scratch;
    @Setup public void prepare()throws Exception {
        scratch=Files.createTempDirectory(Path.of("target"),"bench");
        file=scratch.resolve("records.csv");Main.generate(file,1800000);
    }
    @Benchmark public Object scan()throws Exception{return Main.aggregate(file,4,8192,scratch);}
    @Benchmark public Object sql()throws Exception{return Main.baseline(file,4);}
}
