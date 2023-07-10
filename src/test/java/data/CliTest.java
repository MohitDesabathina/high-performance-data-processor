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

    

    

    

    
}
