#!/bin/bash
# Builds the player's software decoders: the needed parts of FFmpeg (LGPL 2.1 or later, no GPL parts) and soft.c and
# screen.c around them, as one library per kind of processor in app/src/main/jniLibs. Without it the app builds, too, and
# plays with the phone's own decoders only.
#
# Needs Linux, git, make and the Android NDK (ANDROID_NDK_HOME, or the newest one in ANDROID_HOME/ndk).
# With arguments: only these kinds, for example: native/build.sh arm64-v8a
set -euo pipefail
cd "$(dirname "$0")"

VERSION=n8.1.4
COMMIT=b591b1fc0f69af869a2462963b96ef8aeeb456b6
API=24
PICTURES=h264,hevc,mpeg4,msmpeg4v2,msmpeg4v3,h263,mpeg1video,mpeg2video,vc1,vp8,vp9,mjpeg
SOUND=aac,ac3,eac3,truehd,mlp,dca,alac,mp3float,mp2float,pcm_mulaw,pcm_alaw

NDK=${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-$(ls -d "${ANDROID_HOME:-/nowhere}"/ndk/* 2> /dev/null | sort -V | tail -n 1)}}
TOOLS=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin
[ -x "$TOOLS/clang" ] || { echo "No Android NDK found (looked in \"$NDK\")" >&2; exit 1; }
echo "NDK: $NDK"

if [ ! -d ffmpeg ]; then
    git -c advice.detachedHead=false clone -q --depth 1 -b $VERSION https://github.com/FFmpeg/FFmpeg ffmpeg
fi
[ "$(git -C ffmpeg rev-parse HEAD)" = $COMMIT ] || { echo "native/ffmpeg isn't the FFmpeg that's expected" >&2; exit 1; }

for abi in "${@:-arm64-v8a armeabi-v7a x86_64}"; do for abi in $abi; do
    case $abi in
        arm64-v8a) target=aarch64-linux-android; options="--arch=aarch64" ;;
        armeabi-v7a) target=armv7a-linux-androideabi; options="--arch=arm --cpu=armv7-a" ;;
        x86_64) target=x86_64-linux-android; options="--arch=x86_64 --disable-x86asm" ;;
        *) echo "Unknown: $abi" >&2; exit 1 ;;
    esac
    cc=$TOOLS/$target$API-clang
    mkdir -p build/$abi
    (
        cd build/$abi
        ../../ffmpeg/configure --target-os=android --enable-cross-compile $options \
            --cc="$cc" --cxx="$cc++" --ar="$TOOLS/llvm-ar" --nm="$TOOLS/llvm-nm" --ranlib="$TOOLS/llvm-ranlib" --strip="$TOOLS/llvm-strip" \
            --disable-everything --disable-autodetect --disable-programs --disable-doc --disable-network --disable-debug \
            --disable-avdevice --disable-avformat --disable-avfilter --disable-swscale --enable-swresample \
            --enable-pic --extra-cflags="-ffunction-sections -fdata-sections" \
            --enable-decoder=$PICTURES,$SOUND > configure.log || { tail -n 30 configure.log ffbuild/config.log; exit 1; }
        grep "^License:" configure.log
        make -j"$(nproc)" > make.log 2>&1 || { tail -n 50 make.log; exit 1; }
    )
    out=../app/src/main/jniLibs/$abi
    mkdir -p $out
    "$cc" -std=c11 -O2 -Wall -fPIC -fvisibility=hidden -ffunction-sections -fdata-sections -shared -o $out/libdecoders.so \
        soft.c screen.c -Iffmpeg -Ibuild/$abi \
        -Wl,--start-group build/$abi/libavcodec/libavcodec.a build/$abi/libswresample/libswresample.a build/$abi/libavutil/libavutil.a -Wl,--end-group \
        -Wl,-Bsymbolic -Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,--no-undefined -Wl,--build-id=none -Wl,-z,max-page-size=16384 \
        -landroid -lEGL -lGLESv3 -lm
    "$TOOLS/llvm-strip" $out/libdecoders.so
    ls -l $out/libdecoders.so
done; done
