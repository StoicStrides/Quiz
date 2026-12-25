# Quid

A quiz for Android phones that works entirely offline. No ads, no account, no telemetry, and no internet
permission. Needs Android 13 or newer.

*Quid* is Latin for "what?".

## Install

Open the latest run under **Actions**, download **Quid-apk** and install the `Quid.apk` inside it.

It's a big download, at about 400 MB. Nearly all of that is the voice, which works without the internet.

### New versions

Only one phone has to download a new version. When it hosts or joins a game, any phone with an older Quid is offered the new one,
straight from that phone over Bluetooth. Only the parts that have changed are sent, which is usually a few megabytes. Then Android
asks whether to install it. The first time, it also asks you to let Quid install apps.

This started with version 0.1.11, so anything older has to be updated by hand once.

## Play

Choose your subjects, the ways to answer, how many questions and how long you get for each. A question that you've seen won't come
back until you've been through all the others. After any question, **Bad question?** removes it for good.

There are six ways to answer, and you choose which can come up: multiple choice, true or false, typing it (spelling is
forgiven), a slider for years (close counts), putting things in order, and matching pairs.

### Rounds and mini-games

After every five questions there's a mini-game for bonus points, and the last question of all is worth double. You choose which
of the six can come up, or turn them all off:

| Mini-game | What you do |
|---|---|
| Safe cracker | Turn the dial until you feel it clunk, three times |
| Stop the clock | Stop a clock you can't see at exactly the right time |
| Coin grab | Grab the coins as they pop up, but not the fakes, and be quick, because some turn fake |
| Copy the tune | Repeat a tune that gets longer every time |
| Count the coins | They're only there for a moment |
| Which comes first? | Eight quick pairs to put in order |

With buzzers, everyone plays the same one at the same time. The best gets three points, the next two and the third one, but
there's nothing for coming last. On your own you're after a bronze, silver or gold medal. Hands-free, only "Which comes first?"
can come up, and Quid reads it out.

### Hands-free

Turn on **Hands-free** for a game on your own. Quid reads out the question and the options, then listens. Say the answer or its
number, in a sentence if you like: "ooh, I reckon it's probably Paris" works, and so does "Paris. No, wait, Rome." You don't
have to wait for it to finish reading. Start talking and it stops to listen, and if that wasn't an answer, it carries on.

You can also say:

| Say | And Quid |
|---|---|
| "Pass", "skip", "I don't know" | tells you the answer and moves on |
| "Repeat", "say that again" | reads it out again |
| "What's my score?" | tells you |
| "Next" | moves on straight away, once you've had the answer |
| "Stop" | checks that you mean it, then ends the game |

The timer only runs while Quid is waiting for you to speak. Tapping still works and cuts in at any time. There are four
voices and three speeds in **Settings**, where you can also stop it from listening while it's reading. Matching pairs and questions about flags are left out, because you need to see them.

### With buzzers

Two to eight phones can play together. They need to be in the same room, with Bluetooth on and the same version of Quid. If one has a newer version, it can [pass it on](#new-versions).

1. One person chooses **Host**, picks the subjects and taps **Host a game**. They can give the game a name, and
   tap its coin to choose a picture. If they don't, it goes by a number.
2. Everyone else chooses **Join** and taps that game.
3. The question appears on every phone. The first to buzz has five seconds to answer. If they're wrong, the others can buzz.

Each phone times its own player, from when the question appears to when a finger touches the buzzer, so a slow
connection doesn't cost you the point. A phone that loses its connection gets back in by itself, with its score.

When someone buzzes, every phone turns their colour, says how close it was, and shows what they answered. At the end there are
awards for the fastest finger, the longest streak and a few others.

## Make it yours

**Settings → Make it yours** changes the theme, colours, coin, buzzer sound, movement, corners and typeface, with a
preview. It only changes that phone, so everyone in a game can have a look of their own. Whatever you choose stays easy to
read; a test checks every combination.

Vibration, sounds and the music that plays while you're thinking are in **Settings**. Quid makes every sound itself, so there are
no recordings in it. With buzzers, only the host's phone plays the music. Quid also follows Android's "Remove animations" and touch-vibration settings.

[PLAN.md](PLAN.md) says what comes next.

## Privacy

- Quid doesn't have Android's internet permission, so it can't go online. The build fails if it ever asks for that or for
  anything else beyond Bluetooth, vibration, the microphone and updating itself, or if a library appears that isn't part of Android's or
  Kotlin's own open-source toolkits (`gradle/privacy.gradle.kts`).
- The one other library is [sherpa-onnx](voice/README.md), which runs the voice on the phone. The build looks inside it and
  fails if its code uses any of the system's functions for opening a connection.
- The microphone is only asked for when you turn on Hands-free. During a hands-free game it's on while Quid is asking you
  something, so that you can talk over it, and while it waits for your answer. It's off the rest of the time, and as soon as Quid
  isn't on the screen. What it hears is turned into words in the phone's memory and then dropped. It's never written to a file.
- Games with buzzers go straight from phone to phone over Bluetooth, encrypted the same way as in Filex. What's announced
  is only the game's number, a random one that's new for each game, and the game's name and picture if the host chooses them. Anyone nearby
  could read that. The host's phone is told each player's name and which
  questions they've seen, and forgets them when the game closes.
- A new version from another player's phone is only fetched if you say yes. Quid checks that it's complete and signed with the same key,
  and so does Android, which won't replace an app with one from anybody else.
- "Nearby devices" is only asked for when you host or join a game. Quid tells Android that it doesn't use it for location.
- Coins catch the light as you tilt the phone. That comes from the gravity sensor, which needs no permission, and is only
  used for drawing.
- What you've seen and what you've removed stays in the app's private folder. Android's cloud backup is turned off.

## The questions

There are about 18,000, each marked easy, medium or hard. `questions/build.py` puts them together from the files in
[`questions`](questions/README.md), where you'll find how each one was made and checked, and where the facts come from.

To fix or drop a question, find its id (the app's **Share the list** gives the ids of the ones you've removed) in `made.tsv`
or `checked.tsv` and change or delete its line. The ones in `written.txt` and `facts-*.txt` have no ids there, so search
for the words.

## Build it yourself

    git clone https://github.com/uberspot/OpenTriviaQA opentriviaqa
    git -C opentriviaqa checkout dcc1cdf36c2985ed5c849d1f2265c5041ffcdfb9
    python3 questions/build.py opentriviaqa app/src/main/assets
    sh voice/fetch.sh
    ./gradlew :core:test :app:testDebugUnitTest :app:assembleRelease

`core` holds the rules, the questions, how spoken answers are understood (`Ear.kt`), and what the host and the guests say to each other, with no Android in it. Its tests
play hundreds of games between pretend phones with slow and broken connections. `app` is what you see, hear and feel, the
Bluetooth in `Radio.kt`, and the voice in `Speech.kt` and `Quizmaster.kt`. [`voice`](voice/README.md) says which speech models are
used and why.

## Signing

Builds are signed with a throwaway key until the repo has the secrets `QUID_KEYSTORE_BASE64` and
`QUID_KEYSTORE_PASSWORD` (key alias `quid`). Until then a new build won't install over an old one.
