package data;

import java.io.IOException;
import java.io.PrintStream;
import java.math.BigInteger;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.ExecutionException;

import data.Main.Stats;
import java.util.Map.Entry;

final class Cli {
    private Cli() {}

    private static final String HELP = """
        Numeric data processor | CSV and Parquet
        Usage: run.bat COMMAND FILE [arguments]  (macOS: sh run.sh ...)
          generate  FILE ROWS                 Write new CSV or .parquet data
          fixed     FILE ROWS                 Write new 20-byte CSV records
          query     FILE THREADS SLOTS [KEY]  CSV aggregates, ordered by key
          reference FILE THREADS              DuckDB GROUP BY in CSV
          top       FILE THREADS SLOTS N      CSV by count descending, then key
          inspect   FILE THREADS SLOTS [N]    JSON diagnostics (alias: report)
          reconcile FILE THREADS SLOTS        JSON comparison against DuckDB

        THREADS: 1-32. SLOTS per worker: power of two from 16 to 1048576.
        N: 1-10000 (inspect default 10). ROWS: 1-500000000. KEY: 0-2147483647.
        Use trusted local files up to 10 GB. CSV: key,value without header.
        Parquet: k INTEGER, v BIGINT. Negative keys and nulls are invalid.
        Inspect reports row fractions. HHI is the sum of squared group shares.
        Scratch files remain in .runtime. All result groups must fit in memory.
        Exit: 0 success, 2 usage, 3 processing error, 4 reconciliation mismatch.
        Example: run.bat inspect target/sample.csv 4 8192 5
        """;

    private static final class Usage extends IllegalArgumentException {
        Usage(String message) { super(message); }
    }

    private static int positiveOrZero(String raw, String field, int min, int max) {
        try {
            if (raw.matches("[0-9]+")) {
                int value = Integer.parseInt(raw);
                if (value >= min && value <= max) return value;
            }
        } catch (NumberFormatException ignored) {
            // Report the supported range even for very large numeric strings.
        }
        throw new Usage(field + " must be an integer from " + min + " to " + max + ".");
    }

    private record Options(String command, Path file, int threads, int slots, Integer key, int n) {
        static Options parse(String[] args) {
            String command = args[0].equals("report") ? "inspect" : args[0];
            boolean valid = switch (command) {
                case "generate", "fixed", "reference" -> args.length == 3;
                case "query", "inspect" -> args.length == 4 || args.length == 5;
                case "top" -> args.length == 5;
                case "reconcile" -> args.length == 4;
                default -> throw new Usage("Unknown command.");
            };
            if (!valid) throw new Usage("Wrong argument count for " + command + ".");
            String path = args[1];
            if (path.isBlank() || path.startsWith("\\\\") || path.startsWith("//") ||
                    path.contains("://") || path.chars().anyMatch(c -> c < 32 || "*?[]".indexOf(c) >= 0))
                throw new Usage("Specify one local file without wildcards.");
            Path file = Path.of(path);
            if (command.equals("generate") || command.equals("fixed")) {
                if (command.equals("fixed") && Main.parquet(file))
                    throw new Usage("The fixed generator writes CSV only.");
                return new Options(command, file, 0, 0, null, positiveOrZero(args[2], "ROWS", 1, 500000000));
            }
            int threads = positiveOrZero(args[2], "THREADS", 1, 32);
            if (command.equals("reference")) return new Options(command, file, threads, 0, null, 0);
            int slots = positiveOrZero(args[3], "SLOTS", 16, 1048576);
            if (Integer.bitCount(slots) != 1) throw new Usage("SLOTS must be a power of two.");
            Integer key = null;
            int n = 10;
            if (args.length == 5) {
                if (command.equals("query")) key = positiveOrZero(args[4], "KEY", 0, Integer.MAX_VALUE);
                else n = positiveOrZero(args[4], "N", 1, 10000);
            }
            return new Options(command, file, threads, slots, key, n);
        }
    }

    static int run(String[] args) { return run(args, System.out, System.err); }

    static int run(String[] args, PrintStream out, PrintStream err) {
        try {
            if (args.length == 0 || args.length == 1 && Set.of("help", "-h", "--help").contains(args[0])) {
                out.print(HELP);
                return 0;
            }
            int code = execute(Options.parse(args), out);
            if (out.checkError()) throw new IOException("Could not write the result.");
            return code;
        } catch (Usage | InvalidPathException e) {
            err.println("Usage error: " + (e instanceof Usage ? e.getMessage() : "Invalid local path.") + " See --help.");
            return 2;
        } catch (Exception e) {
            Throwable cause = e;
            while (cause instanceof ExecutionException && cause.getCause() != null) cause = cause.getCause();
            if (cause instanceof InterruptedException) Thread.currentThread().interrupt();
            err.println("Processing error: " + describe(cause));
            return 3;
        }
    }

    private static String describe(Throwable t) {
        if (t instanceof FileAlreadyExistsException) return "Output already exists. Choose a new file.";
        if (t instanceof NoSuchFileException) return "Missing file or parent directory.";
        if (t instanceof AccessDeniedException) return "Permission denied. Check file access.";
        if (t instanceof ArithmeticException) return "Numeric overflow. Check key, value and group totals.";
        if (t instanceof InterruptedException) return "Interrupted.";
        if (t instanceof SQLException) return "DuckDB read or write failed. Check format, types and available space.";
        if ((t instanceof IOException || t instanceof IllegalArgumentException) && t.getMessage() != null)
            return t.getMessage().replaceAll("\\p{Cntrl}", " ");
        return "Could not process the file (" + t.getClass().getSimpleName() + ").";
    }

    private static int execute(Options opt, PrintStream out) throws Exception {
        Path file = opt.file;
        if (opt.command.equals("generate") || opt.command.equals("fixed")) {
            if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) throw new FileAlreadyExistsException(file.toString());
            if (opt.command.equals("fixed")) Main.fixed(file, opt.n);
            else Main.generate(file, opt.n);
            return 0;
        }
        BasicFileAttributes start = snapshot(file);
        if (opt.command.equals("reference")) {
            var reference = Main.baseline(file, opt.threads);
            unchanged(file, start);
            csv(reference.entrySet(), out);
            return 0;
        }
        var scratch = Files.createTempDirectory(Files.createDirectories(Path.of(".runtime")), "spill-");
        long begin = System.nanoTime();
        var groups = Main.aggregate(file, opt.threads, opt.slots, scratch);
        long elapsed = System.nanoTime() - begin;
        unchanged(file, start);
        switch (opt.command) {
            case "query" -> {
                if (opt.key == null) csv(groups.entrySet(), out);
                else if (groups.containsKey(opt.key)) csv(List.of(Map.entry(opt.key, groups.get(opt.key))), out);
                else csv(List.of(), out);
            }
            case "top" -> csv(top(groups, opt.n), out);
            case "inspect" -> out.println(report(groups, opt, start.size(), elapsed, scratch));
            case "reconcile" -> {
                long sqlStart = System.nanoTime();
                var reference = Main.baseline(file, opt.threads);
                long sqlElapsed = System.nanoTime() - sqlStart;
                unchanged(file, start);
                return reconcile(groups, reference, elapsed, sqlElapsed, out);
            }
            default -> throw new AssertionError("Unrecognized validated command");
        }
        return 0;
    }

    private static BasicFileAttributes snapshot(Path file) throws IOException {
        var attr = Files.readAttributes(file, BasicFileAttributes.class);
        if (!attr.isRegularFile() || attr.size() > Main.MAX)
            throw new IOException("Expected a regular file up to 10000000000 bytes.");
        return attr;
    }

    private static void unchanged(Path file, BasicFileAttributes before) throws IOException {
        var after = snapshot(file);
        if (before.size() != after.size() || !before.lastModifiedTime().equals(after.lastModifiedTime()) ||
                !Objects.equals(before.fileKey(), after.fileKey()))
            throw new IOException("Source changed during processing. Retry on a stable copy.");
    }

    private static void csv(Iterable<Entry<Integer, Stats>> entries, PrintStream out) {
        out.println("key,count,sum,min,max");
        for (var entry : entries) {
            Stats s = entry.getValue();
            out.println(entry.getKey() + "," + s.count() + "," + s.sum() + "," + s.min() + "," + s.max());
        }
    }

    // Keep at most N group references, even if cardinality is much higher.
    static List<Entry<Integer, Stats>> top(Map<Integer, Stats> groups, int n) {
        var bestFirst = Comparator.<Entry<Integer, Stats>>comparingLong(e -> e.getValue().count())
                .reversed().thenComparingInt(Entry::getKey);
        var queue = new PriorityQueue<>(n, bestFirst.reversed());
        for (var e : groups.entrySet()) {
            if (queue.size() == n && bestFirst.compare(e, queue.peek()) >= 0) continue;
            if (queue.size() == n) queue.remove();
            queue.add(e);
        }
        return queue.stream().sorted(bestFirst).toList();
    }

    private static String report(Map<Integer, Stats> groups, Options opt, long bytes, long elapsed, Path scratch)
            throws IOException {
        long rows = 0, largest = 0, min = Long.MAX_VALUE, max = Long.MIN_VALUE;
        BigInteger sum = BigInteger.ZERO;
        double squares = 0;
        for (var s : groups.values()) {
            rows = Math.addExact(rows, s.count());
            sum = sum.add(BigInteger.valueOf(s.sum()));
            min = Math.min(min, s.min());
            max = Math.max(max, s.max());
            largest = Math.max(largest, s.count());
            squares += (double)s.count() * s.count();
        }
        long spillFiles = 0, spillBytes = 0;
        try (var files = Files.newDirectoryStream(scratch, "*.bin")) {
            for (var path : files) {
                spillFiles++;
                spillBytes += Files.size(path);
            }
        }
        var details = new StringJoiner(",", "[", "]");
        for (var e : top(groups, opt.n)) {
            var s = e.getValue();
            details.add("{\"key\":" + e.getKey() + ",\"count\":" + s.count() + ",\"sum\":" + s.sum()
                    + ",\"min\":" + s.min() + ",\"max\":" + s.max() + "}");
        }
        return "{\"format\":\"" + (Main.parquet(opt.file) ? "parquet" : "csv") + "\",\"bytes\":" + bytes
                + ",\"rows\":" + rows + ",\"groups\":" + groups.size() + ",\"sum\":" + sum
                + ",\"min\":" + (rows == 0 ? "null" : min) + ",\"max\":" + (rows == 0 ? "null" : max)
                + ",\"largestGroupShare\":" + (rows == 0 ? "null" : (double)largest / rows)
                + ",\"hhi\":" + (rows == 0 ? "null" : squares / rows / rows)
                + ",\"spillFiles\":" + spillFiles + ",\"spillBytes\":" + spillBytes
                + ",\"elapsedNanos\":" + elapsed + ",\"top\":" + details + "}";
    }

    static int reconcile(SortedMap<Integer, Stats> actual, SortedMap<Integer, Stats> reference,
                         long elapsed, long sqlElapsed, PrintStream out) {
        int differences = 0;
        Integer first = null;
        for (var e : actual.entrySet()) {
            if (!e.getValue().equals(reference.get(e.getKey()))) {
                differences++;
                if (first == null) first = e.getKey();
            }
        }
        for (var key : reference.keySet()) {
            if (!actual.containsKey(key)) {
                differences++;
                if (first == null || key < first) first = key;
            }
        }
        out.println("{\"status\":\"" + (differences == 0 ? "MATCH" : "MISMATCH")
                + "\",\"groups\":" + actual.size() + ",\"referenceGroups\":" + reference.size()
                + ",\"differences\":" + differences + ",\"firstMismatch\":" + first
                + ",\"elapsedNanos\":" + elapsed + ",\"referenceNanos\":" + sqlElapsed + "}");
        return differences == 0 ? 0 : 4;
    }
}
