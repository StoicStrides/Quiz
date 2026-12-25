# Quid

A quiz for Android phones that works entirely offline. No ads, no account, no telemetry, and no internet
permission. Needs Android 13 or newer.

*Quid* is Latin for "what?".

## Install

Open the latest run under **Actions**, download **Quid-apk** and install the `Quid.apk` inside it.

## Play

Choose your subjects, how many questions and how long you get for each. A question that you've seen won't come
back until you've been through all the others. After any question, **Bad question?** removes it for good.

So far there's one mode, for one player by touch. [PLAN.md](PLAN.md) says what comes next.

## Privacy

- Quid asks Android for no permissions at all, so it can't go online. The build fails if that ever changes, or if a
  library appears that isn't part of Android's or Kotlin's own open-source toolkits (`gradle/privacy.gradle.kts`).
- What you've seen and what you've removed stays in the app's private folder. Android's cloud backup is turned off.

## The questions

`questions/build.py` makes two packs, which go inside the app:

| Pack | From |
|---|---|
| checked | `written.txt` and the `facts-*.txt` tables, which were written for Quid, and the questions from OpenTriviaQA that are listed in `checked.tsv` |
| extra | More from OpenTriviaQA that has only been filtered by rules. It's off unless you turn it on |

To fix a question from OpenTriviaQA, add the new wording after its id in `checked.tsv`. To drop one, move its id to
`rejected.txt`. The app's **Share the list** gives the ids of the ones you've removed.

[OpenTriviaQA](https://github.com/uberspot/OpenTriviaQA) is under
[CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/), and so are the packs made from it. Apart
from the ones reworded in `checked.tsv`, its questions aren't copied into this repo; the build fetches them.

## Build it yourself

    git clone https://github.com/uberspot/OpenTriviaQA opentriviaqa
    git -C opentriviaqa checkout dcc1cdf36c2985ed5c849d1f2265c5041ffcdfb9
    python3 questions/build.py opentriviaqa app/src/main/assets
    ./gradlew :core:test :app:testDebugUnitTest :app:assembleRelease

`core` holds the rules, the questions and the choosing, with no Android in it. `app` is what you see.

## Signing

Builds are signed with a throwaway key until the repo has the secrets `QUID_KEYSTORE_BASE64` and
`QUID_KEYSTORE_PASSWORD` (key alias `quid`). Until then a new build won't install over an old one.
