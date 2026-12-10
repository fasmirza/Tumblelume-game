#!/bin/bash
# Renders all art into app/src/main/res/drawable-nodpi. Optional argument: only sprites whose name contains it.
set -e
cd "$(dirname "$0")"; T=$(mktemp -d); mkdir -p out
clang++ -std=c++17 -O3 -ffast-math -fblocks render.cpp -o "$T/render"
"$T/render" "$@"
D=../../app/src/main/res/drawable-nodpi; mkdir -p $D
for f in out/*.pam; do n=$(basename $f .pam); q=90; case $n in bg_*) q=80;; esac; cwebp -quiet -q $q -alpha_q 95 -m 6 $f -o $D/$n.webp; done
rm -rf out "$T"
