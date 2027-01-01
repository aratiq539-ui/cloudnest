#!/bin/sh
# CloudNest wrapper bootstrap.
# Prefer the official Gradle wrapper when its JAR is present; otherwise use
# the Gradle executable installed by Android Studio, Termux, or CI.
set -eu
APP_HOME=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
WRAPPER_JAR="$APP_HOME/gradle/wrapper/gradle-wrapper.jar"

if [ -s "$WRAPPER_JAR" ]; then
  if [ -n "${JAVA_HOME:-}" ]; then
    JAVA_CMD="$JAVA_HOME/bin/java"
  else
    JAVA_CMD=java
  fi
  exec "$JAVA_CMD" ${JAVA_OPTS:-} ${GRADLE_OPTS:-} \
    -Dorg.gradle.appname=gradlew \
    -classpath "$WRAPPER_JAR" \
    org.gradle.wrapper.GradleWrapperMain "$@"
fi

if command -v gradle >/dev/null 2>&1; then
  echo "[CloudNest] Wrapper JAR missing; using installed Gradle."
  exec gradle "$@"
fi

echo "[CloudNest] ERROR: gradle-wrapper.jar and system Gradle are both missing." >&2
echo "Open this project in Android Studio or install Gradle 8.9, then run: gradle wrapper --gradle-version 8.9" >&2
exit 1
