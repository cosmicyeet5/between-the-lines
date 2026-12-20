#!/bin/sh
# Between The Lines - Mac/Linux wrapper. Usage: ./run.sh <command> [options]
cd "$(dirname "$0")" || exit 1
if [ "$1" = "rebuild" ]; then ./mvnw -q -B package && echo "Rebuilt target/btl.jar"; exit $?; fi
if [ ! -f target/btl.jar ]; then
  echo "Building target/btl.jar for the first time..."
  ./mvnw -q -B package || exit 1
fi
exec java -Dfile.encoding=UTF-8 -jar target/btl.jar "$@"
