@echo off
REM Compile Kotlin only (fast feedback after preflight). Use for atomic batches (<=3 files).
setlocal
set "JAVA_HOME=O:\dev\tools\android\jdk-17.0.20.1+1"
set "ANDROID_HOME=O:\dev\tools\android\sdk"
set "ANDROID_SDK_ROOT=%ANDROID_HOME%"
set "GRADLE_USER_HOME=O:\dev\tools\gradle-home"
set "TMP=O:\dev\tools\tmp"
set "TEMP=O:\dev\tools\tmp"
set "PATH=%JAVA_HOME%\bin;%PATH%"
set "PYTHONUTF8=1"
set "PYTHONIOENCODING=utf-8"
set "GRADLE_OPTS=-Dfile.encoding=UTF-8 -Dsun.stdout.encoding=UTF-8 -Dsun.stderr.encoding=UTF-8"
set "JAVA_TOOL_OPTIONS=-Dfile.encoding=UTF-8 -Dsun.stdout.encoding=UTF-8 -Dsun.stderr.encoding=UTF-8"
cd /d O:\dev\enroute-android
> build-compile-log.txt echo === preflight ===
set "PY_CMD=python"
where python >nul 2>nul
if errorlevel 1 (
  where py >nul 2>nul
  if errorlevel 1 (
    >> build-compile-log.txt echo [preflight] FAILED: python not found
    >> build-compile-log.txt echo EXIT=2
    endlocal
    exit /b 2
  )
  set "PY_CMD=py -3"
)
%PY_CMD% -X utf8 tools\release\preflight.py >> build-compile-log.txt 2>&1
if errorlevel 1 (
  >> build-compile-log.txt echo [preflight] FAILED - Gradle not started
  >> build-compile-log.txt echo EXIT=2
  endlocal
  exit /b 2
)
>> build-compile-log.txt echo === compileDebugKotlin only ===
call O:\dev\tools\android\gradle-8.11.1\bin\gradle.bat :app:compileDebugKotlin --no-daemon --console=plain >> build-compile-log.txt 2>&1
echo EXIT=%ERRORLEVEL% >> build-compile-log.txt
endlocal
