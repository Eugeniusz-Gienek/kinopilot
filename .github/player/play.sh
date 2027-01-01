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
# Runs the tests on the phone that's connected, and prints the pictures it took, small enough for the log
set -u
app=io.github.eugeniusz_gienek.kinopilot
adb shell settings put global hide_error_dialogs 1
adb shell settings put secure immersive_mode_confirmations confirmed
adb install -r -t app/build/outputs/apk/debug/app-debug.apk || exit 1
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1
adb logcat -G 16M; adb logcat -c
adb shell am instrument -w -r -e class "${TESTS:-org.xbmc.kore.player.PlayerOnPhoneTest,org.xbmc.kore.ui.sections.playlists.PlaylistsOnPhoneTest,org.xbmc.kore.ui.sections.file.VideoListsOnPhoneTest,org.xbmc.kore.ui.sections.library.NotAddedOnPhoneTest,org.xbmc.kore.touchpad.TouchpadOnPhoneTest,org.xbmc.kore.player.CutsOnPhoneTest}" "$app.test/androidx.test.runner.AndroidJUnitRunner" | tee result.txt
mkdir -p pictures
adb pull "/sdcard/Android/data/$app/files/pictures/." pictures/ || true
echo "::group::Pictures"
for p in pictures/*.jpg; do
    echo "PICTURE $(basename "$p")"
    base64 -w 3000 "$p"
    echo "END"
done
echo "::endgroup::"
adb logcat -d -s VideoLists:I
echo "::group::Errors on the phone"
adb logcat -d -v time AndroidRuntime:E ExoPlayerImplInternal:E MediaCodecVideoRenderer:E TestRunner:E '*:S' | tail -n 400
adb logcat -d -v time | grep "[DI]/Now *(" | tail -n 150
echo "::endgroup::"
grep -q '^OK (' result.txt
