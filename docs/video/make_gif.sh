#!/bin/sh
# Makes docs/video/beam-demo.gif from beam-demo.mp4, for the README (GitHub plays GIFs inline, not MP4s).
# Usage: sh make_gif.sh [width] [fps] [output]
set -eu
cd "$(dirname "$0")"
WIDTH="${1:-720}"
FPS="${2:-10}"
OUT="${3:-beam-demo.gif}"
ffmpeg -v error -y -i beam-demo.mp4 \
  -vf "fps=${FPS},scale=${WIDTH}:-1:flags=lanczos,split[a][b];[a]palettegen=max_colors=128:stats_mode=diff[p];[b][p]paletteuse=dither=bayer:bayer_scale=4:diff_mode=rectangle" \
  -loop 0 "$OUT"
ls -la "$OUT"
