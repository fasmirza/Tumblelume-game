# Tumblelume

An original match-three game for Android phones and tablets, in Kotlin and Jetpack Compose. Pim, a very small lumling, puts the valley's fallen lights back over 700 levels in seven lands.

No accounts and nothing sold for real money. Ads are Google AdMob.

## Build and run

Open the folder in Android Studio and press Run, or:

```bash
./gradlew installDebug
```

The command line needs JDK 17 or newer (Android Studio's bundled one works: set `JAVA_HOME` to `/Applications/Android Studio.app/Contents/jbr/Contents/Home`). Minimum Android 7.0 (API 24).

Tests, including checks on all 700 levels:

```bash
./gradlew testDebugUnitTest
```

## How the 700 levels work

Every level is its own entry in `app/src/main/assets/levels/chapter_1.json` to `chapter_7.json`, with a board, goals, move limit, piece set and weights, star thresholds, difficulty and seed. **Edit those files to retune a level; no code changes are needed.**

| Board character | Meaning |
|---|---|
| `.` `#` | piece, hole |
| `f` `F` | one or two layers of frost |
| `c` `C` | one-hit or two-hit crate |
| `b` `d` | bramble-trapped piece, the same over frost |
| `l` `g` | lantern, gloom |
| `0` to `5` | pot opened by that piece (berry, star, leaf, drop, crystal, blossom) |

A goal's `count` for frost, crates, brambles, gloom or pots must equal the number on the board. The tests report it if not.

`LevelForge.kt` designed the files. It is repeatable, and **overwrites hand edits**:

```bash
TUMBLELUME_FORGE=1 ./gradlew testDebugUnitTest --tests '*LevelForge*' --rerun
```

Move limits come from measurement: a bot that looks one move ahead and never uses boosters plays each draft, and the limit is set from the moves it needed. Each level's `botWinRate` is measured on separate seeds. The tests confirm the bot can win every level, so none needs a booster or a purchase.

New mechanics: frost 16, crates 41, brambles 101, two-hit crates 141, lanterns 201, thick frost 301, gloom 401, pots 501.

## Code map

| Where | What |
|---|---|
| `engine/` | All game rules. Pure Kotlin, no Android |
| `level/` | Level loading, validation, chapters, lessons |
| `data/` | Saved progress, achievements, ads |
| `audio/` | Effects and music |
| `ui/` | Compose screens. `BoardView.kt` animates the board, `Kit.kt` is the design system |
| `GameViewModel.kt` | Navigation, rewards, economy |
| `tools/art`, `tools/audio` | Source for every picture and sound (rebuilding needs macOS, `cwebp` and `ffmpeg`) |

The engine finishes a move and saves it before the first frame is animated, so closing the app never loses a move or pays a reward twice.

## Ads

Players can watch a rewarded ad, always by choice, for any booster, 50 glowdrops, or 5 more moves when a level runs out (as often as they like). Amounts are at the top of `data/Ads.kt`. `data/AdMobAds.kt` uses the AdMob SDK, its consent form, and only ads rated G.

The game is for **all ages, including under 13**. A neutral age question on first launch decides which ads to ask for: players under 16 get child-directed ads (never personalised, no advertising ID, no consent form). Only that yes or no is saved, and no ad is requested before it is answered. Do not move to the Next-Gen AdMob SDK until it is on [Google Play's certified list](https://support.google.com/googleplay/android-developer/answer/9283445) for children's ads.

Debug builds show Google's test ads, which earn nothing. Release builds use the Tumblelume app and rewarded ad unit in AdMob, whose IDs are in `gradle.properties`. Never click your own live ads. Before publishing:

1. Once the app is on Google Play, add the store listing to it in AdMob. Until AdMob reviews it, ad serving is limited.
2. In AdMob, under Privacy & messaging, publish a European regulations message that includes Tumblelume. Without one, the consent form cannot appear.
3. In Play Console, declare ads, pick every target age group the game is really meant for, fill in Data safety and the content rating, and link the privacy policy, https://unbooxers.com/tumblelume-privacy-policy/ (keep it and the in-game Privacy page in step with what the game does). Google reviews apps for children more closely.

The first-launch tutorial (`TourScreen`, also under Settings > How to play) teaches players about ads.
