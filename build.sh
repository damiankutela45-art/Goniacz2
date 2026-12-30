#!/bin/bash
set -eo pipefail
mkdir -p /tmp/jdk
curl -fL "https://api.adoptium.net/v3/binary/latest/25/ga/linux/x64/jdk/hotspot/normal/eclipse" | tar xz -C /tmp/jdk --strip-components=1
curl -fL -o /tmp/gradle.zip https://services.gradle.org/distributions/gradle-9.2.1-bin.zip
unzip -qo /tmp/gradle.zip -d /tmp
JAVA_HOME=/tmp/jdk /tmp/gradle-9.2.1/bin/gradle build
