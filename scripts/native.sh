#!/usr/bin/env bash
# A standalone, local-file-only executable. Android extracts it from lib/<abi>.
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
mkdir -p "$root/build/native"
cd "$root/build/native"
fetch() {
  test -f "$1" || curl -fL --retry 3 "$2" -o "$1"
  echo "$3  $1" | sha256sum -c -
}
fetch x.tar.bz2 https://download.videolan.org/pub/videolan/x264/snapshots/x264-snapshot-20191217-2245-stable.tar.bz2 b2495c8f2930167d470994b1ce02b0f4bfb24b3317ba36ba7f112e9809264160
fetch ff.tar.xz https://ffmpeg.org/releases/ffmpeg-7.1.5.tar.xz de668509caf9e35e3cd162473441fdb29538c6d96ed080292b3cf9e6fc5d558f
for abi in "${@:-arm64-v8a}"; do (
  mkdir -p "$abi"
  tar xf x.tar.bz2 -C "$abi"
  tar xf ff.tar.xz -C "$abi"
  cd "$abi"
  prefix=$PWD/dist
  case "$abi" in
    arm64-v8a) arch=aarch64 ;;
    x86_64) arch=x86_64 ;;
    *) exit 1 ;;
  esac
  export PATH="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
  export CC=$arch-linux-android26-clang AR=llvm-ar RANLIB=llvm-ranlib STRIP=llvm-strip
  export PKG_CONFIG_LIBDIR="$prefix/lib/pkgconfig"
  jobs=${JOBS:-3}
  cd x264-*
  opts=()
  if [[ "$arch" = x86_64 ]]; then opts+=(--disable-asm); fi
  ./configure --host="$arch-linux-android" --prefix="$prefix" --enable-static --enable-pic \
    --disable-cli --disable-opencl --bit-depth=8 --extra-cflags="-Wno-implicit-function-declaration" "${opts[@]}"
  make -j"$jobs" install
  cd ../ffmpeg-*
  ./configure --enable-cross-compile --arch="$arch" --target-os=android --cc="$CC" \
    --ar=llvm-ar --ranlib=llvm-ranlib --strip=llvm-strip --nm=llvm-nm --pkg-config=pkg-config \
    --extra-libs="-landroid -llog -lmediandk" --extra-ldflags="-pie -Wl,-z,max-page-size=16384" --enable-pic --disable-x86asm \
    --disable-autodetect --enable-zlib --enable-jni --enable-mediacodec --enable-gpl --enable-libx264 --disable-debug \
    --disable-doc --disable-network --disable-everything --disable-ffplay --disable-ffprobe \
    --enable-protocol=file,pipe --enable-demuxer=mov,matroska,apng,image2,image_png_pipe \
    --enable-decoder=h264,hevc,vp8,vp9,mpeg4,aac,mp3,opus,vorbis,png,apng,pcm_s16le,prores,mjpeg \
    --enable-parser=h264,hevc,vp8,vp9,mpeg4video,aac,mpegaudio,opus,vorbis,png,mjpeg \
    --enable-encoder=h264_mediacodec,libx264,aac,png,wrapped_avframe,pcm_s16le \
    --enable-muxer=mp4,image2,null --enable-bsf=aac_adtstoasc \
    --enable-filter=scale,crop,pad,setsar,format,fps,trim,setpts,tpad,concat,overlay,colorkey,despill,colorchannelmixer,transpose,hflip,vflip,anullsrc,atrim,asetpts,aresample,aformat,apad,volume,split,asplit,copy,null,anull,color
  make -j"$jobs" ffmpeg
  out="$root/app/src/main/jniLibs/$abi"
  mkdir -p "$out"
  llvm-strip -o "$out/libhook.so" ffmpeg
); done
