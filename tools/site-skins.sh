#!/bin/zsh
# Copies the skins the website shows to docs/skins. Run after changing a skin. The VCR gets one small tape instead of two big ones.
set -e; cd "${0:h}/.."; rm -rf docs/skins; mkdir -p docs/skins; S=app/src/main/assets/skins
cp -R $S/standard $S/village $S/vcr docs/skins/; cp -R "examples/Space Arcade" docs/skins/arcade
rm docs/skins/vcr/*.mp4; ffmpeg -v error -i $S/vcr/fireworks.mp4 -an -c:v h264_videotoolbox -allow_sw 1 -g 1 -b:v 1200k -pix_fmt yuv420p -movflags +faststart docs/skins/vcr/fireworks.mp4
sed -i '' 's/"videos": \[[^]]*\]/"videos": ["fireworks.mp4"]/' docs/skins/vcr/skin.json
du -sh docs/skins/*
