#!/bin/sh
set -eu
mkdir -p tests/device/assets
for size in 320x180 180x320; do
  ffmpeg -y -hide_banner -loglevel error -f lavfi -i testsrc2=size=$size:rate=15 -t 30 -an -c:v libvpx -b:v 64k tests/device/assets/$size.webm
done
