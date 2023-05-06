package data;
import java.nio.file.*;
import java.util.*;
public class ParquetComparison {
    public static void main(String[] args)throws Exception{
        var root=Files.createTempDirectory(Path.of("target"),"parquet");
        var file=root.resolve("input.parquet");
        Main.generate(file,1800000);
        var rows=new ArrayList<String>();rows.add("implementation,elapsed_ns");
        var reference=Main.baseline(file,4);
        for(int i=0;i<12;i++){
            boolean sql=i%4==0||i%4==3;
            long t=System.nanoTime();
            var actual=sql?Main.baseline(file,4):Main.aggregate(file,4,8192,root);
            long elapsed=System.nanoTime()-t;
            if(!actual.equals(reference))throw new AssertionError();
            rows.add((sql?"sql":"java")+","+elapsed);
        }
        Files.write(Path.of("evidence","parquet.csv"),rows);
    }
}
