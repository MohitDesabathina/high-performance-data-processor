> **Historical development log.** Checkpoints, pending tasks and artifact paths refer to the local builds described below. Files mentioned here may be absent from this checkout. See the [README](README.md) for usage instructions and notes on reconstructed dates.

# IMPLEMENTING | Java 17 CLI with comparative checks. Next provision local runtime and dependencies.
Temurin 17.0.21.1+2 verified SHA256 eafba0944f777abdc74d5aad16049c9b5a1275b6ce99e2939ba9f7f3e6f08c87 under .runtime/jdk. Bootstrap Maven verify 29.278s exit 0 before tests. Next compare SQL and Java.
Maven verify -Dfull=true exit 1 4 passed 1 error evidence/full.log. Correction 1 use separate malformed fixtures because Windows locks mapped input against truncation. Added JFR and fixed 20-byte CSV generation. Next verify.
Maven verify -Dfull=true exit 0 5/5 9.246s evidence/full2.log. Next probe and online setup.
Setup.java failed on JDK 17 because ExecutorService does not implement AutoCloseable. Replaced try-with-resources with explicit shutdown. Next rerun missing, modified and fresh online setup.
Corrected cache-test.ps1 rejected both negative fixtures. Clean online .runtime/online-66943/online.log setup.bat exit 0 21.605s 203 entries. bench.ps1 exit 0 JMH and JFR 580 samples. Added concurrent Parquet grouping, verify.bat full exit 0 5/5, data.ParquetComparison and probe.ps1 exit 0. OSV 61 jars 1 flag. Next clean release.
 
## VERIFYING | independent audit pending
Fast 4 tests enabled passed. Full 5 passed. Real CLI outputs matched on 4096 groups for both formats across restart. Verified ZIP contents. No GUI, Mac runtime pending.
Windows Lite via pwsh -NoProfile -File release.ps1 in .release/c7a3849/Test é. Live STATUS updated after packaging. See FAANG-REVIEW-DRAFT.md for limitations.
setup .\setup.bat offline exit=0 seconds=17.7617694
fast .\verify.bat fast exit=0 seconds=11.0562842
full .\verify.bat full exit=0 seconds=11.3074511
launcher powershell -NoProfile -ExecutionPolicy Bypass -File probe.ps1 -Capture target exit=0 seconds=8.4976064
Both ZIPs SHA-256 26C6B4C4E76DBFC0C89268D6E0DA81994E0F4C3A060C8D9DCA66571D33DE849E
Unchanged source manifest SHA-256 A3BEEBB0CC935A2F8C60582C0C11197C1759C770F0841D54655BA2D925CD6833
The original ZIPs and TRANSFER.sha256 predate these changes.
