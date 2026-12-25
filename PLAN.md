# Plan

| Stage | What it adds | Done when |
|---|---|---|
| **1. Quiz engine** (built) | Touch quiz for one player, 17,000 checked questions at three levels, six ways to answer, no repeats | A whole game works in aeroplane mode |
| **2. Buzzers** (built, needs trying on three phones) | One phone hosts and the others join over Bluetooth, with the same question on every phone | Three phones finish a game, even if one drops out and rejoins |
| **3. Voice controls** (built, needs trying on real phones) | Questions read aloud, spoken commands and spoken answers, for one player | A whole game works without touching the phone |
| **Rounds** (built, needs trying on real phones) | Six mini-games between rounds, streaks, double points, awards, music and more sounds | Three phones finish a mini-game together |
| **4. Better hearing** | "I was right", buzzers by voice | It copes with real voices in a noisy room |
| **5. Voice recognition** | Knows who is speaking | It's reliable for players who have enrolled |
| Later | A long-distance edition | |

## Decisions

- **No internet permission.** Buzzers use Bluetooth, which doesn't need it. A long-distance edition would be a separate
  app over Homing's Tor link, so this one never gains access to the internet.
- **One set of rules.** Touch, voice and other phones all become a `Move`, and `Game` decides what happens. It knows
  nothing about where a move came from.
- **Fair buzzing.** Each phone times its own player from when the question appeared on its own screen. The host waits a
  moment for slower messages, then compares times, so a slow connection doesn't cost a point.
- **Buzzing in.** The first to buzz gets five seconds to answer. A wrong answer lets the others buzz.
- **The host decides everything** and sends each phone the whole state of the game after every change. A phone that drops
  out only needs the next one to catch up. `Host` and `Guest` talk through a `Wire`, which knows nothing about Bluetooth, so
  a long-distance edition only needs another kind of `Wire`.
- **Everyone's own look.** A `Style` is kept on each phone and never sent to the others. Players' colours are the exception:
  they're the same on every phone, so the room can see who has buzzed.
- **The look is money.** Every subject is a banknote of its own: a colour, a second ink, an engraved pattern (`Engraving.kt`)
  and a picture that moves (`Emblems.kt`), all drawn by the app. Coins are struck in `Metal.kt`. They're invented, and nothing
  is copied from real currency.
- **Movement.** Springs, haptics and sound live in `Motion.kt` and `Feel.kt`, in the style of Sonus and Filex.
- **No repeats for anyone.** Phones share what each player has seen, and `Picker` only uses questions that are new to
  everyone. When those run out, it uses the ones seen longest ago. The host sends the question itself, so phones with
  different packs can still play together.
- **Six ways to answer.** Every one of them is a `Form`, and every answer is a `Reply`, however it was given. `Game` marks them
  all in the same place. Multiple choice comes up twice as often as each of the others.
- **A round is five questions.** After each one, `Game` has a `Rest` with a mini-game in it, unless there's only the end left. The
  host sends what the mini-game is and a seed, so everybody gets exactly the same one, and each phone sends back a single
  number, its `mark`. Nobody waits for ever, because the host gives up on anyone who takes too long or drops out.
- **Mini-games decide little.** The best earns three points in a round that has five others, so they can turn a close game
  but not make up for knowing nothing.
- **Sounds are made, not recorded.** `Sounds.kt` works each one out from sines and noise. The thinking music is written as it goes
  along, and gets quicker as the time runs out. Only the host's phone plays it, because several would never keep time together.
- **Updates pass from phone to phone.** Quid can't look for new versions online, because it can't go online. But a version only
  matters when phones meet to play, so that's when they compare. `Updater` splits the app into pieces by its content, as Homing
  does, and only sends the ones the other phone hasn't got: 3 MB out of 405 between two typical versions. Its messages are kept apart
  from the game's and never change, so any two versions can understand each other.
- **Words come first.** A subject's picture only prints at full strength where there's room for it. Behind words it's a watermark, which
  can only make them easier to read, and a test checks that for every picture.
- **It can be talked over.** `Echo` takes Quid's own voice out of what the microphone hears, using a filter that learns how the
  speaker sounds from there. When somebody seems to be talking, `Booth` drops Quid's voice for a moment to make sure, then
  stops. If a few of its own words still get through, `Ear` leaves them out, because it knows what it was reading. The timer
  only runs while it's waiting for an answer.
- **People talk in sentences.** `Ear` looks for the answer anywhere in what was said, goes by the last one if somebody changes
  their mind, and waits if they've only got as far as "I think it's…".
- **Two listeners.** Every answer goes to two speech models, because each catches short words that the other misses. When
  they're unsure, Quid asks "Did you say…?". With no options to choose from, it doesn't query an answer that's plainly
  wrong, because that would be a hint.
- **Names can be corrected by hand** in `questions/speak.py`, which writes them the way they sound.
- **Speech stays on the phone.** It uses sherpa-onnx with models inside the app. Android's own speech recognition can
  use Google's servers, so it isn't used. Sound is never saved.
- **Spoken commands** only count when they're all that was said, so "Khyber Pass" isn't a pass. Options have numbers
  because B, C and D sound alike.
- **Several voices.** Until stage 5, players say their name first: "Sam, pass". Voiceprints will stay on the phone and
  can be deleted.
