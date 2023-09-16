$ErrorActionPreference='Stop'
$cp=@('target/classes')+@(Get-Content artifacts.lock|Where-Object {$_ -match '/(duckdb_jdbc|jmh-core|jopt-simple|commons-math3)/.*jar$'}|ForEach-Object {'.runtime/'+$_.Substring(65)})
$path=$cp -join [IO.Path]::PathSeparator
& "$env:JAVA_HOME/bin/java.exe" "-Djava.io.tmpdir=$pwd/.runtime" -cp $path data.Measure
if($LASTEXITCODE){exit $LASTEXITCODE}
& "$env:JAVA_HOME/bin/java.exe" "-Djava.io.tmpdir=$pwd/.runtime" -cp $path org.openjdk.jmh.Main data.ScanBench -rf csv -rff evidence/jmh.csv *> evidence/bench.log
$code=$LASTEXITCODE
Get-Content evidence/bench.log -Tail 7
exit $code
