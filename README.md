# Numeric Data Processor

Group integer records from CSV or Parquet with a Java command-line tool. Workers spill sorted partial results to disk for merging. A separate DuckDB query can check the aggregate output.

[Implementation](src/main/java/data/Main.java) · [Tests](src/test/java/data/BoundaryTest.java) · [Architecture](ARCHITECTURE.md) · [Benchmark](BENCHMARK.md) · [CI runs](https://github.com/MohitDesabathina/high-performance-data-processor/actions/workflows/ci.yml)

[Regression test](https://github.com/MohitDesabathina/high-performance-data-processor/blob/c98d8f670b565cf81c178e144824791c213ee2aa/src/test/java/data/BoundaryTest.java#L37) · The corruption case changes file contents while keeping the same byte count.

> **Project history.** Published on GitHub in December 2026. The commit history includes reconstructed milestones. [Development notes](STATUS.md) explain the dates and the scope of the tests.

## Local setup

Local command line on Windows x64, Temurin 17.0.21.1+2, Maven 3.9.11. Set JAVA_HOME or use .runtime/jdk. The verified Windows JDK archive hash is in STATUS. It is not bundled. Run setup.bat, verify.bat fast, verify.bat full and run.bat. Use setup.bat offline after supplying .runtime/m.zip and .runtime/repo with all 203 locked files. The wrapper never resolves missing artifacts online. macOS not runtime-verified. Use sh setup.sh, sh verify.sh fast, sh verify.sh full, sh run.sh with the same JDK version.
```
run.bat generate target/sample.csv 1800000
run.bat query target/sample.csv 4 8192
run.bat query target/sample.csv 4 8192 23
run.bat generate target/sample.parquet 1800000
run.bat reference target/sample.parquet 4
```
The query emits sorted key,count,sum,min,max. Input CSV has no header or quotes. Use nonnegative int keys and signed long values, up to 60 bytes per row, LF or CRLF. Parquet requires k INTEGER and v BIGINT. Arithmetic overflow fails the query. File paths must be trusted and local. Supply 1–32 workers and a power of two from 16 to 1,048,576 slots per worker. Use query with fewer slots to force spills under .runtime. The final result is held in a sorted heap map. Keep group cardinality and scratch space in mind. Input remains intact on failure, rerun with fresh scratch. Mapped files can stay locked until JVM exit.
The fixed generator uses exactly 20 bytes per row. The command run.bat fixed target/large.csv 500000000 requests 10 GB. Check space first. The largest tested workload was 1.8 million records.
Run pwsh -File bench.ps1 with JAVA_HOME set to repeat the CSV profile. The profiling command updates evidence. Run pwsh -File release.ps1 with Git and a pinned JAVA_HOME to verify clean packaging. CLI-only, no browser or themes.

## Group concentration and spill metrics
Use run.bat inspect FILE 4 8192 10 for group concentration, elapsed nanoseconds, spill bytes and top keys in JSON. HHI sums squared row fractions. Use top FILE 4 8192 10 for CSV or reconcile FILE 4 8192 for a DuckDB check. Exit codes are 0 success, 2 usage error, 3 processing error, 4 mismatch. Use arbitrary precision JSON readers for large sums. Keep inputs stable during reads. Parquet requires k INTEGER and v BIGINT. Scratch uses up to one checksummed stream per spilling worker.
