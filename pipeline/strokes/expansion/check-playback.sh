#!/bin/sh
# Run from the dictionary repository root after publishing the local animator.
set -eu
repo=app/local-maven/engineering/carr/shenzhen-hanzi-animator
stdlib=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib/2.4.10" -name 'kotlin-stdlib-2.4.10.jar' -print -quit)
java -cp "$repo-core-jvm/0.1.0/shenzhen-hanzi-animator-core-jvm-0.1.0.jar:$repo-codec-jvm/0.1.0/shenzhen-hanzi-animator-codec-jvm-0.1.0.jar:$stdlib" \
   pipeline/strokes/expansion/CheckPlayback.java "$1" "$2"
