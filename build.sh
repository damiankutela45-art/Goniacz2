#!/bin/bash
set -eo pipefail
# wersja pod Minecraft 1.21.11
sed -i "s/paper-api:[^']*/paper-api:1.21.11-R0.1-SNAPSHOT/" build.gradle
sed -i "s/^api-version:.*/api-version: '1.21.11'/" src/main/resources/plugin.yml
grep -q "options.release" build.gradle || echo "tasks.withType(JavaCompile).configureEach { options.release = 21 }" >> build.gradle
mkdir -p /tmp/jdk
curl -fL "https://api.adoptium.net/v3/binary/latest/25/ga/linux/x64/jdk/hotspot/normal/eclipse" | tar xz -C /tmp/jdk --strip-components=1
curl -fL -o /tmp/gradle.zip https://services.gradle.org/distributions/gradle-9.2.1-bin.zip
unzip -qo /tmp/gradle.zip -d /tmp
JAVA_HOME=/tmp/jdk /tmp/gradle-9.2.1/bin/gradle clean build
