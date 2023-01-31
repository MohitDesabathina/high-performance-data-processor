# Numeric group-by
ASCII CSV has two integer columns and no header. Split only at complete rows. Independent worker tables spill sorted aggregates into a fresh work directory. Parquet uses DuckDB JDBC for decoding. The same Java aggregation handles both sources. Use separate DuckDB SQL group-by as an independent result check. Limit arbitrary inputs to local trusted files.
