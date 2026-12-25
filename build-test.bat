@echo off
REM Build unit tests + debug APK. Static preflight runs first; Gradle never starts if it fails.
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
del /q build-done.txt 2>nul
> build-log.txt echo === preflight ===
set "PY_CMD=python"
where python >nul 2>nul
if errorlevel 1 (
  where py >nul 2>nul
  if errorlevel 1 (
    >> build-log.txt echo [preflight] FAILED: python not found
    >> build-log.txt echo EXIT=2
    > build-done.txt echo DONE
    endlocal
    exit /b 2
  )
  set "PY_CMD=py -3"
)
%PY_CMD% -X utf8 tools\release\preflight.py >> build-log.txt 2>&1
if errorlevel 1 (
  >> build-log.txt echo [preflight] FAILED - Gradle not started
  >> build-log.txt echo EXIT=2
  > build-done.txt echo DONE
  endlocal
  exit /b 2
)
>> build-log.txt echo === gradle test + assembleDebug ===
call O:\dev\tools\android\gradle-8.11.1\bin\gradle.bat :app:testDebugUnitTest :app:assembleDebug --no-daemon --console=plain >> build-log.txt 2>&1
echo EXIT=%ERRORLEVEL% >> build-log.txt
echo DONE > build-done.txt
endlocal
