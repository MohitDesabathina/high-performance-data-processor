@echo off
cd /d "%~dp0"
if exist ".runtime\jdk\bin\java.exe" set "JAVA_HOME=%CD%\.runtime\jdk"
set "LC_NATIVE_ROOT=%~sdp0"
"%JAVA_HOME%\bin\java.exe" -Djava.io.tmpdir="%CD%\.runtime" -cp "target\classes;.runtime\repo\org\duckdb\duckdb_jdbc\1.4.3.0\duckdb_jdbc-1.4.3.0.jar" data.Main %*
exit /b %errorlevel%
