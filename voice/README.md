# The voice

`fetch.sh` downloads these, checks each one against its SHA-256, and puts them where the build looks for them. They're too big to
keep in the repo. Everything runs on the phone.

| What | Which | Size | Licence |
|---|---|---|---|
| Runs the models | [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) 2.0.4 | 29 MB | Apache 2.0 |
| Reads aloud | [Supertonic 3](https://huggingface.co/Supertone/supertonic-3) | 145 MB | [OpenRAIL-M](https://huggingface.co/Supertone/supertonic-3/blob/main/LICENSE), which rules out harmful uses |
| First listener | [Zipformer trained on GigaSpeech](https://github.com/k2-fsa/icefall/tree/master/egs/gigaspeech/ASR), which can be told what words to expect | 75 MB | Apache 2.0 |
| Second listener | NVIDIA [Parakeet TDT-CTC 110M](https://huggingface.co/nvidia/parakeet-tdt_ctc-110m), better at single words | 132 MB | CC BY 4.0 |
| Tells speech from silence | [Silero VAD](https://github.com/snakers4/silero-vad) | 0.6 MB | MIT |

`first-words.txt` is the first listener's own list of word pieces, taken out of its `bpe.model`.

## How the voice was chosen

By the people who play it, from clips of nine. In 70 real questions, it read every word that it should have, and it's the
quickest: about a third of the time that it takes to say something, on two cores of a server. Kokoro sounded flat. Pocket TTS sounds human and can copy an accent, but left out or
changed words in about one line in twenty.

## How the listeners were chosen

By trying them on 210 recordings of British people reading sentences, with and without other people talking behind them. The
numbers are the share of words that each got wrong.

| Listener | Quiet | Talking behind | Size |
|---|---|---|---|
| Parakeet TDT 0.6B | 5.5% | 17.8% | 631 MB |
| **Parakeet TDT-CTC 110M** | 7.7% | 16.3% | 132 MB |
| **Zipformer, GigaSpeech** | 7.8% | 13.5% | 75 MB |
| Moonshine | 15.1% | 31.8% | |

Sentences aren't quiz answers, so there were two more tests:

- **300 spoken answers**, in 54 computer voices, with people talking behind them. `Ear` takes 259 straight away and gets 1 wrong. It asks "Did you
  say…?" about 17, and misses the rest.
- **560 single words** (numbers, yes, no and stop) from real people in Google's Speech Commands v2 (CC BY 4.0). One
  listener got 83% of them. Two together get 95%, with 5 mistaken. Adding the big Parakeet as a third gained only 1.4 points more.

What the listeners wrote is in `core/src/test/resources`, so `EarTest` checks both of these on every build.

None of this is the same as a real room with a real phone in it.

## Hearing you over itself

`EchoTest` puts real recordings of British people over Quid's voice, in simulated rooms with a small speaker that distorts. The
player is measured against how loud Quid is in the microphone.

| Player | Noticed |
|---|---|
| As loud | 47 of 47 |
| Half as loud | 48 of 48 |
| A quarter | 51 of 53 |
| An eighth | 44 of 49 |

It takes about a fifth of a second. It suspects somebody about once a minute when there's nobody there, which is why it lowers its voice
to make sure. In 16 minutes of that in `BoothTest`, it never stopped for itself.

## Trying it on a computer

`SpeechTest` plays a game with the real voice and listeners, against another of the voices. It needs sherpa-onnx's library for
Linux (`sherpa-onnx-v2.0.4-linux-x64-jni.tar.bz2`, from its releases), and is skipped without it:

    LD_LIBRARY_PATH=path/to/lib ./gradlew :app:testDebugUnitTest --tests '*SpeechTest' -Pquid.speech=path/to/lib
