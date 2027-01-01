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
mkdir -p "$1/duets/A folder" "$1/pictures"
for n in "Violet - Paradise (feat. Mara)" "Mara - Until Silence" "Mara & Dora - Walking With the Angels of a Rather Long Title" "Salt & Pepper - The Boxer" \
         "Violet - Mother Earth" "noname"; do echo "$n" > "$1/duets/$n.mp4"; done
cp -r "$1/duets" "$1/singles"
mkdir "$1/own"; for n in "Violet - At Home (Official Video)" "Violet - In the Garden"; do echo "$n" > "$1/own/$n.mp4"; done
mkdir "$1/sizes"; for n in Big Odd Small Unusual Disc; do echo "$n" > "$1/sizes/Violet - $n.mkv"; done
mkdir "$1/saved"; for n in "Band - Before" "Zoo - Last"; do echo "$n" > "$1/saved/$n.mp4"; done
# As many as a real collection has
mkdir "$1/many"; for i in $(seq 1 100); do for n in "Ünïcode Bänd $((i % 37)) - Sóng number $i (Official Video)" "Band $((i % 23)) - Another $i (feat. Singer $((i % 11)))" \
    "The Łong Name $((i % 41)) & Friend $((i % 7)) - Walking $i" "Zespół $((i % 19)) - Pieśń $i [4K]" "AC-DC $((i % 5)) - Live at $i"; do echo x > "$1/many/$n.mp4"; done; done
# For the videos' pictures
i=0; for c in 205080:e07030 104030:90d060 502010:f0d080 101018:7080f0 601040:f080a0 104050:60e0e0; do
    ffmpeg -v error -y -f lavfi -i "gradients=size=1280x720:c0=0x${c%:*}:c1=0x${c#*:}:x0=0:y0=0:x1=1280:y1=720:duration=1:rate=1" -frames:v 1 "$1/pictures/$i.jpg"; i=$((i + 1))
done
# Ten seconds quiet, ten loud, ten in between, and so on: that's what the slider has to look like
sound="sine=frequency=330:beep_factor=3:duration=90,volume='if(lt(mod(t,30),10),0.1,if(lt(mod(t,30),20),1,0.4))':eval=frame"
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
# Music from 0:12 to 0:42, and silence around it
ffmpeg -v error -y -f lavfi -i "testsrc2=size=640x360:rate=25:duration=60" -f lavfi -i "sine=frequency=330:beep_factor=3:duration=60,volume='if(between(t,12,42),0.8,0.0005)':eval=frame" \
    -c:v libx264 -preset ultrafast -profile:v baseline -pix_fmt yuv420p -g 25 -c:a aac -b:a 96k -shortest "$1/videos/Band - Talk.mkv"
# A film: 40 minutes, the first and the third ten are quiet
ffmpeg -v error -y -f lavfi -i "testsrc2=size=192x108:rate=5:duration=2400" -f lavfi -i "sine=frequency=330:duration=2400,volume='if(lt(mod(t,1200),600),0.1,1)':eval=frame" \
    -c:v libx264 -preset ultrafast -profile:v baseline -pix_fmt yuv420p -g 25 -c:a aac -b:a 64k -shortest "$1/videos/Band - Film.mkv"
