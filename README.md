# Kibo

An offline Shuangpin (双拼) input method for Android, with selectable keyboard
layouts and a fully editable Shuangpin scheme. It is designed to stay usable on
small windows, including the Galaxy Z Flip cover screen (Flex Window).

## Features

- Seven built-in Shuangpin schemes: Xiaohe 小鹤, Nyx 自定义 (from the fcitx5
  `sp.dat` profile in `~/dev/nyx`), Ziranma 自然码, Microsoft 微软,
  Sogou 搜狗, Ziguang 紫光 and ABC 智能ABC.
- Custom Shuangpin scheme: every final, the zh/ch/sh keys and the zero-initial
  rule are editable, with a live preview of sample encodings.
- Keyboard layout presets: QWERTY, Norman, Dvorak, Colemak, Colemak-DH,
  Workman, QWERTZ and AZERTY. Every preset keeps the same four-row shape and
  includes `;`, so the schemes that put `ing` on the semicolon are fully
  typeable.
- Offline Chinese dictionary (about 100,000 words/phrases) with single-character
  candidates, phrase completions, and multi-word sentence composition. For
  example, `wode` gives 我的 without 我的 needing to be a dictionary entry, and
  `woaibeijing` can compose 我爱北京. Candidates for shorter prefixes are shown
  too, so a phrase can be finished one word at a time; a phrase built that way
  is remembered and appears directly next time its pinyin is typed.
- Mixes Chinese and English: the `中` / `EN` key switches modes; Shift switches
  to English for one capitalised word; Chinese punctuation can be disabled.
- Compact four-row layout automatically used in the Flex Window, split screen
  and landscape.
- No network permission, no telemetry, no external services.

## Install

```console
nix run .#install-debug          # build, install and launch on the connected phone
# or
nix run .#build-debug            # writes ./kibo-debug.apk
```

Then open **Kibo** and follow the two buttons:

1. **Enable Kibo** opens Android's keyboard settings; enable **Kibo Keyboard**.
2. **Select keyboard** opens the input-method picker; choose **Kibo**.

You can test the keyboard directly in the **Try it** field on Kibo's main screen.

### Samsung / Z Flip cover screen

Enable Kibo as the system keyboard first, then open an app that Samsung allows on
the Flex Window (for example Messages). Kibo measures the available window and
switches to the compact layout automatically. If the cover screen does not offer
a keyboard for an app, the app itself is not allowed on the Flex Window; this is
a One UI restriction rather than a Kibo setting.

## Using the keyboard

- Type two keys per syllable. For example, with Xiaohe, `ni` + `hc` produces 你好.
  With Microsoft/Sogou/Ziguang, `ing` is the `;` key on the home row (`x;` = xing).
- Longer buffers are segmented into words, so `wode` gives 我的 and
  `woaibeijing` gives 我爱北京. A single trailing key also works: `wod` lists
  我的, 我对, 我等 and other syllables starting with `d`.
- Long candidates are shortened in the strip with an ellipsis; the full text is
  committed when selected.
- **space** selects the first candidate; **backspace** edits the key buffer before
  deleting text, and repeats when held. **enter** commits the literal letters you
  typed (for example `wode`) instead of picking a candidate.
- Drag the candidate strip left or right to scroll through candidates; flicking
  keeps it moving. There are no page buttons.
- **中 / EN** switches between Shuangpin and direct Latin input.
- **Shift** in Chinese mode switches to English for a quick Latin entry; tap `中`
  to return. In English mode it toggles Shift, and tapping it twice locks Caps.
- **?123** opens symbols. There are nine pages: digits/ASCII, currency and
  marks, full-width punctuation, maths, arrows, stars and media, Greek, and
  units/Roman numerals. Swipe left/right across the keyboard or tap the page
  counter key to move through them; **ABC** returns. Backspace is on every page.
- Tap the scheme name on the left of the candidate strip to open its setting.
- Picked candidates are remembered locally and rise towards the front the next
  time the same pinyin is typed.

## Custom Shuangpin scheme

Go to **Shuangpin scheme → Custom → Edit custom** (or **Duplicate current** to
start from an existing scheme). Each field is exactly one key from `a-z` or `;`.
The zero-initial rule can be either:

- **Double first**: `a → aa`, `ai → a + final key` (小鹤 / 自然码 style)
- **o + final**: `a → oa`, `ai → o + final key` (微软 / 搜狗 / 紫光 / ABC style)

The preview shows how 你好, 双拼 and 星星 are encoded before saving. A custom
scheme is stored in app preferences and survives updates.

## Build

The Nix flake provides JDK 21, the Android SDK and Gradle; no Gradle wrapper is
downloaded.

| Component | Version |
| --- | --- |
| JDK | 21 |
| Gradle | 8.14 (`nixpkgs` `gradle_8`) |
| Android Gradle Plugin | 8.13.2 |
| Kotlin | 2.2.21 |
| compileSdk / targetSdk | 36 |
| minSdk | 26 |

```console
direnv allow                    # or: nix develop
gradle assembleDebug            # build the debug APK
gradle installDebug             # install on a connected device
gradle testDebugUnitTest        # JVM tests
gradle lintDebug                # Android lint
```

`gradle.properties` sets `org.gradle.workers.max=6` and a 3 GB Kotlin daemon, so
local builds stay within six worker cores.

Flake apps (they locate the project root, so they work from any subdirectory):

```console
nix run .#build-debug            # ./kibo-debug.apk
nix run .#build-release          # ./kibo-release.apk
nix run .#build-bundle           # ./kibo-release.aab (for Google Play)
nix run .#install-debug          # build, install and launch
nix run .#install-release        # build, re-sign, install and launch
nix run .#install-release -- --pkcs11   # ... re-sign with a YubiKey
nix run .#sign -- --pkcs11       # re-sign an existing APK or AAB
nix run .#publish -- --pkcs11    # build, sign and upload the AAB to Play
nix run .#test                   # JVM tests
nix run .#lint                   # Android lint
```

## App bundle (AAB)

Google Play takes an Android App Bundle (`.aab`) instead of an APK:

```console
nix run .#build-bundle           # ./kibo-release.aab
```

`bundleRelease` uses the same `keystore.properties` config as the APK build and
falls back to the debug key, so sign the bundle with your own key before
uploading:

```console
nix run .#sign -- --pkcs11 ./kibo-release.aab
```

## Publishing to Google Play

`nix run .#publish` builds the bundle, signs it with your key and uploads it
through the Play Developer API, so the YubiKey never leaves your machine and no
signing key is needed in CI:

```console
nix run .#publish -- --pkcs11                          # internal, completed
nix run .#publish -- --pkcs11 --status draft           # park it as a draft
nix run .#publish -- --pkcs11 --track production \
  --status inProgress --fraction 0.1 --release-name 1.2.0
nix run .#publish -- --pkcs11 --no-build ./kibo-release.aab
```

It runs `bundleRelease`, re-signs the AAB (removing Gradle's debug signature),
uploads it and updates the chosen track. The `versionCode` is taken from the
upload response, so bump it in `app/build.gradle.kts` for every release — the API
rejects duplicates.

Options: `--track` (`internal` default, `alpha`, `beta`, `production`),
`--status` (`completed` default, `draft`, `inProgress`, `halted`), `--fraction`,
`--release-name`, `--package`, `--no-build`, plus the signer flags `--pkcs11`,
`--alias`, `--slot`, `--lib`.

### One-time setup

1. In a Google Cloud project, enable the **Google Play Android Developer API**.
2. Create a **service account** and a JSON key for it.
3. In the Play Console, go to **Users and permissions**, invite the service
   account's email and grant release permissions (admin, or "Release to testing
   tracks" plus "Release apps to production"). Permissions can take a while to
   propagate.
4. Save the JSON key as `~/.config/kibo/play-service-account.json` with mode
   `600`, or point `PLAY_SERVICE_ACCOUNT` / `--service-account` at it.
5. The app must already exist in the Play Console — the API cannot create a new
   app, so the first AAB has to be uploaded manually once.

## Dictionary

`app/src/main/assets/kibo_dict.bin` is generated by `tools/gen_dict.py` and
committed, so normal builds are offline. The sources are MIT licensed:

- [pinyin-data](https://github.com/mozillazg/pinyin-data) — character readings
- [phrase-pinyin-data](https://github.com/mozillazg/phrase-pinyin-data) — phrase readings
- [jieba](https://github.com/fxsjy/jieba) — word frequencies

To refresh it (network required; downloads are cached in `tools/.cache/`):

```console
nix run nixpkgs#python3 -- tools/gen_dict.py
```

The binary format is a small header, a syllable table and frequency-ranked
entries (word + toneless pinyin). It is read directly into the candidate engine;
there is no native code.

## Emulator

```console
nix develop .#emulator
avdmanager create avd -n kibo -k "system-images;android-36;google_apis_playstore;x86_64"
emulator -avd kibo
```

To approximate the Z Flip Flex Window in a running emulator:

```console
adb shell wm size 720x748
# ... test the keyboard ...
adb shell wm size reset
```

## Signing

Debug builds use the SDK debug key. For release builds either create
`keystore.properties` in the project root (gitignored):

```properties
storeFile=release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

or let `nix run .#install-release` re-sign the APK with a local keystore
(`~/.android/kibo-release.keystore`, password `kibo`, override with
`APP_KEYSTORE` / `APP_KEYSTORE_PASSWORD`) or a PKCS#11 token such as a YubiKey
(`--pkcs11`).

`nix run .#sign -- [--pkcs11] [APK|AAB]` re-signs without installing. APKs go
through `apksigner`; AABs are JARs, so they go through `jarsigner` (Play's v1 JAR
signature), with Gradle's own bundle signature removed first. The PIN is read
through the environment, so it does not appear in `ps` or shell history.

### YubiKey

The signing key lives in PIV slot `9c`. Once per key:

```console
ykman piv keys generate --pin-policy once --algorithm RSA2048 9c pubkey.pem
ykman piv certificates generate --subject "CN=Kibo" 9c pubkey.pem
```

Then:

```console
nix run .#sign -- --list
nix run .#sign -- --pkcs11 app/build/outputs/apk/release/app-release.apk
nix run .#sign -- --pkcs11 app/build/outputs/bundle/release/app-release.aab
nix run .#install-release -- --pkcs11
```

On NixOS the token needs `services.pcscd.enable = true`; the dev shell provides
`pcsc_scan`, `pkcs11-tool` and `ykman`.

## Layout

```text
app/src/main/kotlin/dev/serephus/kibo/
  MainActivity.kt              # settings host
  core/
    ShuangpinScheme.kt         # built-in tables, encode/decode, custom scheme codec
    CandidateEngine.kt         # key buffer → syllable combinations → candidates
    KiboDictionary.kt          # binary dictionary reader and prefix index
    DictionaryStore.kt         # lazy asset loading
    KiboPrefs.kt               # settings and custom scheme persistence
  ime/
    KiboImeService.kt          # InputMethodService, composing text, commits
    KeyboardView.kt            # custom-drawn keyboard, candidates, touch, repeat
    KeyboardLayouts.kt         # layout presets, symbols, key actions
  ui/
    KiboApp.kt                 # Compose settings screen
    CustomSchemeEditor.kt      # live custom scheme editor
tools/gen_dict.py              # dictionary generator (committed output)
app/src/main/assets/kibo_dict.bin
```

## Notes

- Kibo declares only the input-method binding permission; it does not request
  network access.
- The keyboard is drawn in a custom `View`, not with Compose, so it measures and
  draws cheaply in the small Flex Window and in split screen.
- The app package is `dev.serephus.kibo`. The launcher icon is an adaptive vector.

## License

The project's existing GLWT license applies. Dictionary data retains its MIT
licenses; see `app/src/main/assets/DICT_NOTICE.txt`.
