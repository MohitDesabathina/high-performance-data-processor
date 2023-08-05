package data;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class CliTest {
    Path dir;
    @BeforeEach void setup() throws IOException { dir = Files.createTempDirectory(Path.of("target"), "cli-"); }

    private record Result(int code, String output, String error) {}
    private Result command(String... args) {
        var output = new ByteArrayOutputStream();
        var error = new ByteArrayOutputStream();
        int code = Cli.run(args, new PrintStream(output), new PrintStream(error));
        return new Result(code, output.toString(StandardCharsets.UTF_8).replace("\r\n", "\n"),
                error.toString(StandardCharsets.UTF_8));
    }

    @Test void usageAndFailures() throws IOException {
        assertTrue(command().output.contains("reconcile"));
        for (String cmd : List.of("unknown", "query", "fixed a", "query a 1 17", "query a 33 16",
                "query a 1 16 -1", "reference x 1 8", "inspect a 1 32 0", "top a 1 16 10001",
                "fixed a.parquet 100", "generate a -2", "inspect *.csv 1 16")) {
            Result r = command(cmd.split(" "));
            assertEquals(2, r.code, cmd);
            assertEquals("", r.output);
            assertTrue(r.error.contains("--help"));
        }
        var path = Files.writeString(dir.resolve("bad.csv"), "oops\n");
        Result bad = command("inspect", path.toString(), "1", "16");
        assertEquals(3, bad.code);
        assertEquals("", bad.output);
        assertFalse(bad.error.contains("Exception in thread"));
        assertEquals(3, command("generate", path.toString(), "10").code);
        assertEquals("oops\n", Files.readString(path));
    }

    @Test void exactStatisticsAndRanking() throws IOException {
        var path = Files.writeString(dir.resolve("group sample.csv"), "9,-1\n3,4\n7,8\n3,10\n9,4\n").toString();
        var top = command("top", path, "2", "16", "2");
        assertEquals(0, top.code, top.error);
        assertEquals("key,count,sum,min,max\n3,2,14,4,10\n9,2,3,-1,4\n", top.output);
        assertEquals("key,count,sum,min,max\n7,1,8,8,8\n", command("query", path, "2", "16", "7").output);
        assertEquals("key,count,sum,min,max\n", command("query", path, "2", "16", "0").output);
        String json = command("report", path, "1", "32", "1").output;
        assertTrue(json.contains("\"rows\":5,\"groups\":3,\"sum\":25,\"min\":-1,\"max\":10"), json);
        assertTrue(json.contains("\"largestGroupShare\":0.4,\"hhi\":0.36"), json);
        assertTrue(json.contains("\"top\":[{\"key\":3,\"count\":2,\"sum\":14,\"min\":4,\"max\":10}]"));
    }

    @Test void emptyAndWideTotals() throws IOException {
        Path empty = Files.createFile(dir.resolve("empty.csv"));
        var json = command("inspect", empty.toString(), "1", "16");
        assertEquals(0, json.code, json.error);
        assertTrue(json.output.contains("\"min\":null,\"max\":null,\"largestGroupShare\":null,\"hhi\":null"));
        Path wide = Files.writeString(dir.resolve("wide.csv"), "0,9223372036854775807\n1,1\n");
        assertTrue(command("inspect", wide.toString(), "1", "16").output.contains("\"sum\":9223372036854775808,"));
    }

    @Test void checkSpillAndReconciliation() {
        for (var suffix : List.of(".csv", ".parquet")) {
            String file = dir.resolve("data"+suffix).toString();
            assertEquals(0, command("generate",file,"200").code);
            Result inspect = command("inspect",file,"1","16");
            assertEquals(0, inspect.code, inspect.error);
            assertTrue(inspect.output.contains("\"spillFiles\":1,"), inspect.output);
            assertFalse(inspect.output.contains("\"spillBytes\":0,"));
            var check = command("reconcile",file,"1","16");
            assertEquals(0, check.code, check.error);
            assertTrue(check.output.contains("\"status\":\"MATCH\""));
            assertTrue(check.output.contains("\"differences\":0,\"firstMismatch\":null"));
        }
    }

    @Test void detectsMissingExtraAndChangedGroups() {
        var out = new ByteArrayOutputStream();
        var one = new Main.Stats(1, 4, 4, 4);
        var two = new Main.Stats(2, 8, 4, 4);
        assertEquals(4, Cli.reconcile(new TreeMap<>(Map.of(2, one, 4, two)),
                new TreeMap<>(Map.of(1, one, 4, one)), 1, 2, new PrintStream(out)));
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("\"differences\":3,\"firstMismatch\":1"));
    }
}
