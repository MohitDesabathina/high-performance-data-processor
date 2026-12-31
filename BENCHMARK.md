# Numeric group-by

The [CI workflow](.github/workflows/ci.yml) measures the following operation on a shared GitHub runner.

**Aggregate one generated CSV file** · 100 samples from `evidence/hot.csv`.

Open a successful [workflow run](https://github.com/MohitDesabathina/high-performance-data-processor/actions/workflows/ci.yml) to see p50, p95 and p99 in milliseconds. The summary sorts nanoseconds and takes one-based rank `ceil(n × p / 100)`. The measurement step also prints the numeric samples in its log. Timing varies with runner load. The check validates the sample count and format, without a latency threshold.

## Historical workstation results

The original raw files are unavailable in this checkout. The figures below describe a separate run and cannot be verified from the new CI timings.

Core i5-12500T, Windows x64, Temurin 17.0.21.1+2, 4 workers, 8,192 slots each, 1,800,000 generated rows and 4,096 keys. Local shared machine, warm filesystem likely.
- data.Measure checks 100 CSV scans after 5 warm-ups against DuckDB. Nearest ranks 50, 95 and 99 in evidence/hot.csv (nanoseconds) give 50.134, 72.9243 and 147.7099 ms. File open through merge, no generation or printing.
- JMH 1.37 single fork, two warm-ups, four one-second measurement iterations. CSV scan averaged 65.392 ms, SQL 1,320.829 ms. Both 99.9% error estimates exceed their means. SQL pays connection and parser setup on each invocation. These samples do not establish a general ranking. Reruns write `evidence/jmh.csv`.
- data.ParquetComparison alternates two implementations. For each of six samples per path it opens a connection and checks the complete result. Nearest-rank p50/p95/p99 in ms are 46.3862/51.5764/51.5764 for DuckDB SQL and 97.883/143.0286/143.0286 for Java aggregation after JDBC decoding. DuckDB was faster in all six reported pairs. Six samples are too few to characterize tails. Reruns write `evidence/parquet.csv`. Invoke data.ParquetComparison on the same classpath as data.Measure.
- CSV flame graph (`evidence/flame.svg`) from 50 more scans, JFR ExecutionSample every 5 ms. 569 of 580 samples include Main.window. Width represents inclusive sample counts. The local recording is generated under `target/measure*/cpu.jfr`. CSV measurements predate the final change to Parquet worker dispatch. CSV code was unchanged.

## Reproduce the measurements

The results above summarize an earlier workstation run. Its CSV files, SVG and recording are absent from this checkout. New runs replace files in `evidence`. Use a clean output directory or preserve older samples first.

After `setup.bat` and `verify.bat fast`, set `JAVA_HOME` to the JDK 17 directory. In PowerShell from the repository root, run the following commands.

```powershell
New-Item -ItemType Directory -Force evidence | Out-Null
pwsh -File bench.ps1
```

`bench.ps1` runs the CSV harness and JMH. For the separate Parquet comparison, use the same locked classpath.

```powershell
$cp = @('target/classes') + @(Get-Content artifacts.lock |
    Where-Object { $_ -match '/(duckdb_jdbc|jmh-core|jopt-simple|commons-math3)/.*jar$' } |
    ForEach-Object { '.runtime/' + $_.Substring(65) })
& "$env:JAVA_HOME/bin/java.exe" -cp ($cp -join [IO.Path]::PathSeparator) data.ParquetComparison
```

The Parquet harness generates its input and computes a reference before timing. Within each group of four runs it uses SQL, Java, Java and SQL. The p95 and p99 both select the maximum of six observations per implementation.
