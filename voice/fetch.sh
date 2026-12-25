#!/bin/sh
# Fetches the speech library and the models that go inside the app, and checks that they're exactly the ones that
# were tested. They're too big for the repo. README.md says what they are.
#
#     sh voice/fetch.sh
set -e
cd "$(dirname "$0")/.."
FROM=https://github.com/k2-fsa/sherpa-onnx/releases/download
TO=app/src/release/assets/voice
KEEP=${QUID_DOWNLOADS:-voice/downloads}
rm -rf "$TO"
mkdir -p "$TO" app/libs "$KEEP"

get() { # a path on the release page, and its SHA-256
  file="$KEEP/$(basename "$1")"
  [ -f "$file" ] || curl -sSfL --retry 4 --retry-delay 5 -o "$file.part" "$FROM/$1"
  [ -f "$file" ] || mv "$file.part" "$file"
  echo "$2  $file" | sha256sum -c - >/dev/null || { echo "$file isn't the one that was tested"; rm -f "$file"; exit 1; }
}
unpack() { # pairs: a file inside the archive, and what to call it
  rm -rf "$KEEP/open"; mkdir "$KEEP/open"
  names=; for name in "$@"; do case "$name" in *=*) names="$names ${name%%=*}";; esac; done
  tar -xjf "$file" -C "$KEEP/open" --strip-components=1 --wildcards --no-anchored $names
  for name in "$@"; do find "$KEEP/open" -name "${name%%=*}" -exec mv {} "$TO/${name#*=}" \;; [ -s "$TO/${name#*=}" ] || { echo "${name%%=*} wasn't in $file"; exit 1; }; done
  rm -rf "$KEEP/open"
}

get v2.0.4/sherpa-onnx-2.0.4.aar 1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc
cp "$file" app/libs/sherpa-onnx.aar

get tts-models/sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2 82fa96f91c4ef8abaae3a14a3f4153facf88bed821d1f7331cec2700f432c427
unpack duration_predictor.int8.onnx=voice-timing.onnx text_encoder.int8.onnx=voice-reader.onnx vector_estimator.int8.onnx=voice.onnx vocoder.int8.onnx=voice-sound.onnx tts.json=voice-settings.json unicode_indexer.bin=voice-letters.bin voice.bin=voice-speakers.bin

get asr-models/sherpa-onnx-zipformer-gigaspeech-2023-12-12.tar.bz2 d1270062bd1ad0f2a18023006a3589f43f4edb43e73ec9f3070d8a2dde0d9286
unpack encoder-epoch-30-avg-1.int8.onnx=first-encoder.onnx decoder-epoch-30-avg-1.onnx=first-decoder.onnx joiner-epoch-30-avg-1.int8.onnx=first-joiner.onnx tokens.txt=first-tokens.txt
cp voice/first-words.txt "$TO/first-words.txt"

get asr-models/sherpa-onnx-nemo-parakeet_tdt_ctc_110m-en-36000-int8.tar.bz2 17f945007b52ccd8b7200ffc7c5652e9e8e961dfdf479cefcabd06cf5703630b
unpack model.int8.onnx=second.onnx tokens.txt=second-tokens.txt

get asr-models/silero_vad.onnx 9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6
cp "$file" "$TO/ears.onnx"
du -sh "$TO"
