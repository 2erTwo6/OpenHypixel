#!/usr/bin/env bash
# Build the plugin when needed, install it plus the maps into run/, and start Paper 1.8.8 on Java 8.
# OpenHypixel is the only plugin installed; it targets Java 8, the native runtime of Paper 1.8.8.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
RUN="$ROOT/run"

java_major() {
  "$1" -version 2>&1 | awk -F'[\".]' '/version/ { if ($2 == "1") print $3; else print $2; exit }'
}

find_java() {
  local c
  if [ -n "${OPENHYPIXEL_JAVA:-}" ] && [ -x "$OPENHYPIXEL_JAVA" ] && [ "$(java_major "$OPENHYPIXEL_JAVA")" = "8" ] 2>/dev/null; then
    echo "$OPENHYPIXEL_JAVA"; return 0
  fi
  for c in "$ROOT"/.tools/jdk*/bin/java; do
    [ -x "$c" ] || continue
    if [ "$(java_major "$c")" = "8" ] 2>/dev/null; then echo "$c"; return 0; fi
  done
  if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ] && [ "$(java_major "$JAVA_HOME/bin/java")" = "8" ] 2>/dev/null; then
    echo "$JAVA_HOME/bin/java"; return 0
  fi
  if command -v java >/dev/null 2>&1; then
    c="$(command -v java)"
    if [ "$(java_major "$c")" = "8" ] 2>/dev/null; then echo "$c"; return 0; fi
  fi
  for c in /usr/lib/jvm/*8*/bin/java /usr/lib/jvm/java-8-*/bin/java; do
    [ -x "$c" ] || continue
    if [ "$(java_major "$c")" = "8" ] 2>/dev/null; then echo "$c"; return 0; fi
  done
  if [ "$(uname -s)" = "Darwin" ] && [ -x /usr/libexec/java_home ]; then
    c="$(/usr/libexec/java_home -v 1.8 2>/dev/null || true)"
    if [ -n "$c" ] && [ -x "$c/bin/java" ] && [ "$(java_major "$c/bin/java")" = "8" ] 2>/dev/null; then echo "$c/bin/java"; return 0; fi
  fi
  return 1
}

JAVA_BIN="$(find_java || true)"
if [ -z "$JAVA_BIN" ]; then
  echo "Java 8 was not found."
  echo "OpenHypixel and Paper 1.8.8 run on Java 8. Install a Java 8 JDK (https://adoptium.net),"
  echo "put it under .tools/jdk8, or set OPENHYPIXEL_JAVA to the path of a Java 8 java binary."
  exit 1
fi

SERVER_JAR="paper-1.8.8-445.jar"
[ -f "$RUN/$SERVER_JAR" ] || SERVER_JAR="spigot-1.8.8.jar"
if [ ! -f "$RUN/$SERVER_JAR" ]; then
  SPIGOT="$(ls "$HOME"/.gradle/caches/modules-2/files-2.1/org.spigotmc/spigot/1.8.8-R0.1-SNAPSHOT/*/spigot-1.8.8-R0.1-SNAPSHOT.jar 2>/dev/null | head -1 || true)"
  if [ -n "$SPIGOT" ]; then
    cp "$SPIGOT" "$RUN/spigot-1.8.8.jar"
    SERVER_JAR="spigot-1.8.8.jar"
  else
    echo "Server jar not found. Put paper-1.8.8-445.jar (or spigot-1.8.8.jar) into $RUN."
    exit 1
  fi
fi

# Reuse the existing jar when it is newer than every source/build file.
JAR="$ROOT/build/libs/OpenHypixel.jar"
NEED_BUILD=0
if [ ! -f "$JAR" ]; then
  NEED_BUILD=1
elif [ -n "$(find "$ROOT/src/main" "$ROOT/build.gradle" "$ROOT/settings.gradle" -newer "$JAR" -print -quit 2>/dev/null)" ]; then
  NEED_BUILD=1
fi
if [ "$NEED_BUILD" = "1" ]; then
  echo "Building plugin..."
  cd "$ROOT"
  if command -v gradle >/dev/null 2>&1; then
    gradle build --no-daemon -q
  elif [ -x ./gradlew ]; then
    ./gradlew build --no-daemon -q
  else
    echo "Gradle was not found. Install Gradle 9+ or use ./gradlew with a JDK 17+." >&2
    exit 1
  fi
else
  echo "Reusing existing build/libs/OpenHypixel.jar (up to date)."
fi
mkdir -p "$RUN/plugins/OpenHypixel/maps"
cp "$JAR" "$RUN/plugins/OpenHypixel.jar"
# bundled maps (maps/) and any you imported yourself (import/ready/)
for m in "$ROOT"/maps/*/ "$ROOT"/import/ready/*/; do
  [ -d "$m" ] || continue
  name="$(basename "$m")"
  [ -d "$RUN/plugins/OpenHypixel/maps/$name" ] || cp -r "$m" "$RUN/plugins/OpenHypixel/maps/$name"
done
# first start: default server settings (offline mode, RCON with a random password, allow-flight for the anticheat modes)
if [ ! -f "$RUN/server.properties" ]; then
  if [ ! -f "$ROOT/server-defaults/server.properties" ]; then echo "server-defaults/server.properties is missing." >&2; exit 1; fi
  pw="$(LC_ALL=C tr -dc 'a-z0-9' </dev/urandom | head -c 20)"
  sed "s/CHANGE_ME/$pw/" "$ROOT/server-defaults/server.properties" > "$RUN/server.properties"
fi
[ -f "$RUN/spigot.yml" ] || cp "$ROOT/server-defaults/spigot.yml" "$RUN/spigot.yml"
if ! grep -q "eula=true" "$RUN/eula.txt" 2>/dev/null; then
  echo "Minecraft servers need you to accept the Minecraft EULA: https://aka.ms/MinecraftEULA"
  read -r -p "Do you accept it? (y/n) " eula
  if [ "$eula" != "y" ] && [ "$eula" != "Y" ]; then echo "The server can't start without accepting the EULA."; exit 1; fi
  echo "eula=true" > "$RUN/eula.txt"
fi
cd "$RUN" && exec "$JAVA_BIN" -Xms2G -Xmx4G -XX:+UseG1GC \
  ${OPENHYPIXEL_JVM_OPTS:-} -jar "$SERVER_JAR" nogui
