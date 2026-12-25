#!/bin/bash
# Copyright 2026 Eugeniusz-Gienek
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
# http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
# Something to play: a wide video with black bars of its own and subtitles, a tall one, a song, and some that phones have
# no decoders for
set -eu
mkdir -p "$1/videos" "$1/music" "$1/songs" "$1/clips"
# For playlists: only their names matter
for n in One Two Three Four Five; do echo "$n" > "$1/songs/Band - $n.mp4"; done
echo known > "$1/clips/Singer - Known.mkv"
sound="sine=frequency=330:beep_factor=3:duration=90"
make() {
    ffmpeg -v error -y -f lavfi -i "$1" -f lavfi -i "$sound" -c:v libx264 -preset veryfast -profile:v baseline -pix_fmt yuv420p \
        -g 25 -c:a aac -b:a 128k -shortest -movflags +faststart "$2"
}
make "testsrc2=size=1280x536:rate=25:duration=90,pad=1280:720:0:92:black" "$1/videos/Band - Wide.mp4"
make "testsrc2=size=540x960:rate=25:duration=90" "$1/videos/Band - Tall.mp4"
printf '1\n00:00:00,500 --> 00:01:20,000\nWords below the picture\n' > "$1/videos/Band - Wide.en.srt"
ffmpeg -v error -y -f lavfi -i "$sound" -c:a libmp3lame -b:a 128k "$1/music/Band - Song.mp3"
odd="testsrc2=size=1280x720:rate=25:duration=30"
ffmpeg -v error -y -f lavfi -i "$odd" -f lavfi -i "$sound" -c:v libx264 -preset veryfast -profile:v high444 -pix_fmt yuv444p -g 25 \
    -c:a flac -shortest "$1/videos/Band - 444.mkv"
ffmpeg -v error -y -f lavfi -i "$odd" -f lavfi -i "$sound" -c:v libx264 -preset veryfast -profile:v baseline -pix_fmt yuv420p -g 25 \
    -c:a dca -strict -2 -ar 48000 -ac 2 -b:a 768k -shortest "$1/videos/Band - DTS.mkv"
ffmpeg -v error -y -f lavfi -i "$odd" -f lavfi -i "$sound" -c:v mpeg2video -b:v 4M -g 12 -c:a ac3 -ar 48000 -b:a 192k -shortest "$1/videos/Band - Old.mkv"
