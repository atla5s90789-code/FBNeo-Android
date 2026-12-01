#!/bin/sh
# Build and run the frontend tests on a PC (needs g++).
set -e
cd "$(dirname "$0")"
SRC=../app/src/main/cpp
OUT=$(mktemp -d)
FLAGS="-std=c++17 -Wall -Wextra -Wno-unused-parameter -g -fsanitize=address,undefined -I$SRC"
g++ $FLAGS -shared -fPIC $SRC/testcore.cpp -o "$OUT/testcore.so"
g++ $FLAGS $SRC/host.cpp $SRC/memsearch.cpp $SRC/rewind.cpp test_host.cpp -o "$OUT/test_host" -ldl
"$OUT/test_host" "$OUT/testcore.so" "$OUT"
rm -rf "$OUT"
