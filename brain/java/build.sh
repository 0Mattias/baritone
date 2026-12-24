#!/bin/sh
# Compiles the fork's own classes for a bot on foot with Joint.java. They need one class of Minecraft, Vec3, and get a stand-in.
#   java/build.sh FORK GSON.jar OUT
set -e
unset JAVA_TOOL_OPTIONS
here=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$3"
javac -nowarn -proc:none -d "$3" -cp "$2" $(find "$here/stub" -name '*.java') "$1"/src/main/java/baritone/process/swarm/*.java "$here/Joint.java"
