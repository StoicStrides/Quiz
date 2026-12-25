# Quid

A quiz for Android phones that works entirely offline. No ads, no account, no telemetry, and no internet
permission. Needs Android 13 or newer.

*Quid* is Latin for "what?".

## Install

Open the latest run under **Actions**, download **Quid-apk** and install the `Quid.apk` inside it.

## Play

Choose your subjects, how many questions and how long you get for each. A question that you've seen won't come
back until you've been through all the others. After any question, **Bad question?** removes it for good.

### With buzzers

Two to eight phones can play together. They need to be in the same room, with Bluetooth on and the same version of Quid.

1. One person chooses **Host**, picks the subjects and taps **Host a game**. Their screen shows a number.
2. Everyone else chooses **Join** and taps the game with that number.
3. The question appears on every phone. The first to buzz has five seconds to answer. If they're wrong, the others can buzz.

Each phone times its own player, from when the question appears to when a finger touches the buzzer, so a slow
connection doesn't cost you the point. A phone that loses its connection gets back in by itself, with its score.

When someone buzzes, every phone turns their colour, says how close it was, and shows what they answered.

## Make it yours

**Settings → Make it yours** changes the theme, colours, coin, buzzer sound, movement, corners and typeface, with a
preview. It only changes that phone, so everyone in a game can have a look of their own. Whatever you choose stays easy to
read; a test checks every combination.

Vibration and sounds are in **Settings**. Quid also follows Android's "Remove animations" and touch-vibration settings.

[PLAN.md](PLAN.md) says what comes next.

## Privacy

- Quid doesn't have Android's internet permission, so it can't go online. The build fails if it ever asks for that or for
  anything else beyond Bluetooth and vibration, or if a library appears that isn't part of Android's or Kotlin's own
  open-source toolkits (`gradle/privacy.gradle.kts`).
- Games with buzzers go straight from phone to phone over Bluetooth, encrypted the same way as in Filex. What's announced
  is only the game's number and a random one that's new for each game. The host's phone is told each player's name and which
  questions they've seen, and forgets them when the game closes.
- "Nearby devices" is only asked for when you host or join a game. Quid tells Android that it doesn't use it for location.
- Coins catch the light as you tilt the phone. That comes from the gravity sensor, which needs no permission, and is only
  used for drawing.
- What you've seen and what you've removed stays in the app's private folder. Android's cloud backup is turned off.

## The questions

There are about 15,300, each marked easy, medium or hard. `questions/build.py` puts them together from the files in
[`questions`](questions/README.md), where you'll find how each one was made and checked, and where the facts come from.

To fix or drop a question, find its id (the app's **Share the list** gives the ids of the ones you've removed) in `made.tsv`
or `checked.tsv` and change or delete its line. The ones in `written.txt` and `facts-*.txt` have no ids there, so search
for the words.

## Build it yourself

    git clone https://github.com/uberspot/OpenTriviaQA opentriviaqa
    git -C opentriviaqa checkout dcc1cdf36c2985ed5c849d1f2265c5041ffcdfb9
    python3 questions/build.py opentriviaqa app/src/main/assets
    ./gradlew :core:test :app:testDebugUnitTest :app:assembleRelease

`core` holds the rules, the questions, and what the host and the guests say to each other, with no Android in it. Its tests
play hundreds of games between pretend phones with slow and broken connections. `app` is what you see, hear and feel, and the
Bluetooth in `Radio.kt`.

## Signing

Builds are signed with a throwaway key until the repo has the secrets `QUID_KEYSTORE_BASE64` and
`QUID_KEYSTORE_PASSWORD` (key alias `quid`). Until then a new build won't install over an old one.
