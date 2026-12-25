# Plan

| Stage | What it adds | Done when |
|---|---|---|
| **1. Quiz engine** (built) | Touch quiz for one player, 15,300 checked questions at three levels, no repeats | A whole game works in aeroplane mode |
| **2. Buzzers** (built, needs trying on three phones) | One phone hosts and the others join over Bluetooth, with the same question on every phone | Three phones finish a game, even if one drops out and rejoins |
| **3. Voice controls** | Questions read aloud, spoken commands and spoken multiple choice | A whole game works without touching the phone |
| **4. Spoken answers** | Free answers, near misses, "I was right" | It copes with real voices in a noisy room |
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
- **Speech stays on the phone.** It uses sherpa-onnx with models inside the app. Android's own speech recognition can
  use Google's servers, so it isn't used. Sound is never saved.
- **Spoken commands** only count when they're all that was said, so "Khyber Pass" isn't a pass. Options have numbers
  because B, C and D sound alike.
- **Several voices.** Until stage 5, players say their name first: "Sam, pass". Voiceprints will stay on the phone and
  can be deleted.
