@echo off
setlocal
set "APP_HOME=%~dp0"
set "WRAPPER_JAR=%APP_HOME%gradle\wrapper\gradle-wrapper.jar"

if exist "%WRAPPER_JAR%" (
  if not "%JAVA_HOME%"=="" (
    "%JAVA_HOME%\bin\java.exe" %JAVA_OPTS% %GRADLE_OPTS% -Dorg.gradle.appname=gradlew -classpath "%WRAPPER_JAR%" org.gradle.wrapper.GradleWrapperMain %*
  ) else (
    java %JAVA_OPTS% %GRADLE_OPTS% -Dorg.gradle.appname=gradlew -classpath "%WRAPPER_JAR%" org.gradle.wrapper.GradleWrapperMain %*
  )
  exit /b %ERRORLEVEL%
)

where gradle >nul 2>nul
if %ERRORLEVEL%==0 (
  echo [CloudNest] Wrapper JAR missing; using installed Gradle.
  gradle %*
  exit /b %ERRORLEVEL%
)

echo [CloudNest] ERROR: gradle-wrapper.jar and system Gradle are both missing.
echo Open this project in Android Studio or install Gradle 8.9, then run: gradle wrapper --gradle-version 8.9
exit /b 1
