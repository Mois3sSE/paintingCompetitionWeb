@echo off
REM Ejecuta el proyecto integrado con Java 21 en http://localhost:8082
cd /d "%~dp0"

REM Busca un JDK 21: primero el de esta computadora, luego la ruta comun de Oracle
if exist "C:\Users\duare\.jdks\jbr-21.0.11\bin\java.exe" set "JAVA_HOME=C:\Users\duare\.jdks\jbr-21.0.11"
if not exist "%JAVA_HOME%\bin\java.exe" if exist "C:\Program Files\Java\jdk-21\bin\java.exe" set "JAVA_HOME=C:\Program Files\Java\jdk-21"

if not exist "%JAVA_HOME%\bin\java.exe" (
    echo [!] No se encontro un JDK 21. Instale Java 21 o edite la ruta de JAVA_HOME en este archivo.
    pause
    exit /b 1
)

echo Usando Java en: %JAVA_HOME%
echo Iniciando servidor... cuando aparezca "Started SistemaVotacionApplication" abra http://localhost:8082
call "%~dp0mvnw.cmd" spring-boot:run
pause
