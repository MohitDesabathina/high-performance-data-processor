#!/bin/sh
set -eu
cd "$(dirname "$0")"
if [ -x .runtime/jdk/bin/java ]; then JAVA_HOME="$PWD/.runtime/jdk"; fi
exec "$JAVA_HOME/bin/java" -Djava.io.tmpdir="$PWD/.runtime" -cp "target/classes:.runtime/repo/org/duckdb/duckdb_jdbc/1.4.3.0/duckdb_jdbc-1.4.3.0.jar" data.Main "$@"
