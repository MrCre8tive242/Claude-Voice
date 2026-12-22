# Claude Voice: Wispr-Flow-style voice typing for Android

A floating mic bubble appears in any text box. Hold it, talk, and let go. Claude cleans up what you said and types it in.

**How it works**
1. **Speech to text**, either **Whisper running on your phone** (free, private, works offline once its model is downloaded) or Android's built-in recognizer (Google's, free, instant, needs internet). See **Speech engines** below. It keeps listening through pauses until you tap again.
2. **Cleanup by Claude**, using your own API key. It removes filler words, fixes punctuation, applies "no wait, I mean…" corrections, formats lists, and matches the tone of the app you're typing in.
3. **Typed into the text box** you're in.

**Two ways to use it**
- **Floating bubble (recommended)**: an Accessibility service shows a small mic dot whenever a text box is focused, so you keep your normal keyboard. See **The bubble** below.
- **Keyboard (backup)**: for apps that block the bubble.

## The bubble
Each state has its own shape, so you can tell them apart at a glance.

| State | Shape | What you can do |
|---|---|---|
| Keyboard closed | A sliver on the screen edge | Hold or tap it, same as the dot |
| Ready | A mic dot | Hold to talk, or tap to start |
| Listening | A pill with your newest words, a live waveform, ✕ and ✓ | ✓ types it, ✕ throws it away, **AI on/off** switches cleanup |
| Finishing | A short pill with a spinner | Tap the spinner to skip Claude and type your raw words, ✕ to throw it away |
| Done | "Typed" and **Undo** | Undo stays until you type or leave the box. Hold or tap the round button to dictate more |

- **While holding**: slide **straight up** to lock it hands-free, or slide **away** in any other direction to discard. Slide back before letting go to keep it.
- **Tap, tap**: the round button stays under your thumb, so the same spot starts and finishes. On the left edge the pill is mirrored.
- **Moving it**: drag it, and it sticks to the nearest side and stays above the keyboard. It remembers one place for portrait and one for landscape.
- **Hiding it**: ✕ on "Hold the mic to talk" hides it in that app until you switch apps.
- **Selected text**: the pill turns brown-red, because what you say is now an instruction for that text.

**Keyboard only**: the ⌫ and punctuation keys, and "Listen as soon as it opens".

**Extras**
- **Edit mode**: select some text, tap the mic, and say what to change ("make this more polite", "translate to Spanish").
- **Discard**: throw a dictation away before it is typed. Bubble: slide away while holding, or tap ✕. Keyboard: ✕ (the AI key while you talk).
- **Recent dictations**: the last 50, in the app, so you can copy anything that went missing.
- **Buzz = talk now**: the buzz comes when the microphone is really open.
- **AI on/off**: turns cleanup off so the raw words are typed. It is in the app under **Voice and AI**, on the pill while you talk (after a tap or a lock), and on the keyboard. When words are typed without cleanup, the app says why.
- **Your style and spelling list**: you set these in the app.
- **Live typing** (keyboard): Claude's text appears in the field as it is written, instead of after a wait.
- **Undo**: get your exact words back after a cleanup. Bubble: tap **Undo**. Keyboard: tap the status line.
- **Continues your sentence**: Claude sees the last few lines before the cursor, so new text fits what is already there.
- **Speech language**: pick English (US/UK), Spanish, French, Portuguese or German in the app, or leave it on the phone default.
- Hold ⌫ to keep deleting. There are quick keys for , . ? ! @.
- Optional: start listening as soon as the keyboard opens.
- **Dark mode**: the app follows the phone.
- Password fields are typed as spoken and never sent to Claude.
- If you switch apps while Claude is working, the text is copied to the clipboard instead of typed into the wrong place.
- If Claude fails or is offline, the raw text is typed instead, so nothing you say is lost.

## Speech engines
Pick one under **Voice and AI** in the app.

**Whisper on this phone (more accurate, free)**
- Runs OpenAI's Whisper model on the phone with whisper.cpp. Free, private (your voice never leaves the phone), and works offline after the one-time model download.
- Expect about 1 to 3 seconds of waiting after you finish talking on a fast phone. While you talk, long recordings are transcribed in pieces at your pauses, so the wait stays short and the words on the pill fill in piece by piece rather than word by word.
- Two models, both multilingual and downloaded from Hugging Face (use Wi-Fi): **Fast** (about 57 MB) and **Accurate** (about 181 MB, the default). Models are not part of the APK. Use **Download model** and **Delete model** in the app. A stopped download continues where it left off.
- Your spelling list and learned words are passed to Whisper as a hint so names come out right. The speech language setting is used too ("Phone default" lets Whisper detect the language).
- Recordings are capped at 5 minutes. The first dictation after a while takes a moment longer while the model loads.
- If Whisper cannot load, the app switches to Google for that dictation and tells you once.

**Google (instant, needs internet)**
- Android's built-in recognizer. Words show up as you speak, but it needs internet and is less accurate for some accents.

**How to switch**: open **Voice and AI** and choose the engine. It is saved when you leave the screen. Until you choose, the app uses Whisper once a model is downloaded and Google before that.

## Learning
Claude Voice can learn how you talk and write. It is on by default and can be switched off in **Privacy** or **What I've learned** (under **My words**).
- **Word fixes**: after the app types text, it watches that box for about a minute. When you fix a word ("Nasaw" to "Nassau"), it remembers the pair. Once you have made the same fix twice, it is "learned": the right word is added to the spelling list sent to Claude, along with a short "heard -> meant" list, and it is also offered to the speech recognizer as a hint.
- **How you write**: the final version of each message you dictated (up to 400 characters, the last 30 overall and 10 per app) is saved. Up to 5 of them (same app first) are sent to Claude with each request so it matches your tone, slang and spelling, without copying them.
- **Never in** password, number or phone fields, and never for text you edit with a spoken instruction.
- **Where it is stored**: only on the phone, in the app's private storage. Nothing is uploaded except what is sent with a request: the learned words, the "heard -> meant" list and up to 5 recent examples (the example text, not the app name, unless "Send context to Claude" is on).
- **See or delete it**: open **What I've learned** to see every fix and example, delete single items, or tap **Forget everything**. Switching Learning off stops learning and stops sending any of it.
- **Hearing hints**: on Android 13 and newer, your spelling list and learned words are passed to the speech recognizer as biasing hints. Only some recognizers honour them.

## Install
1. Get the APK (from the chat, or from GitHub → Actions → "Claude Voice APK" → artifact). It is `app-release.apk` when signing is set up, otherwise `app-debug.apk`.
2. Open it on your phone and allow "install unknown apps" when asked.
3. Open **Claude Voice**. The first time, a guide takes you through three steps: allow the microphone, turn on the bubble, add your API key.
4. If Android 13 or newer says "Restricted setting" when you turn on the bubble, tap **Open App info**, then ⋮ → **Allow restricted settings**, and try again.
5. After that, the card at the top of the app says **Ready to dictate**, or what is broken with one button to fix it. Try it in the box below the card.
6. Optional backup keyboard: turn it on under **Bubble**, then switch to **Claude Voice Keyboard** with the 🌐 key or the keyboard icon in the nav bar.

## Privacy
- **Recent dictations** (on by default) are kept only on the phone, never sent anywhere, and never include discarded dictations or password, number and phone fields. Turn it off or clear it in **Recent dictations**.
- Your spoken words are turned into text (on the phone with Whisper, or by Android's recognizer, which uses Google online), then the text is sent to Claude (Anthropic) using your own API key.
- With **Send context to Claude** on (the default), Claude also gets the app's name and up to 300 characters before the cursor, so the text fits what you are writing. Turn it off in the app to send only your words.
- Password, number and phone fields are never sent to Claude.
- With **Learning** on (the default), the app watches a text box for about a minute after typing into it, to learn from your fixes. Claude also gets your learned words, learned "heard -> meant" fixes and up to 5 of your recent messages as examples of how you write, from the app you are in first and then from other apps. Turn Learning off, or delete items, in **What I've learned**.
- Your API key stays on the phone and is only sent to `api.anthropic.com`.

## Cost
Haiku 5.5 is the default. It costs $0.10 per million input tokens and $0.50 per million output tokens, so a typical dictation costs a tiny fraction of a cent.

## Build
```
export ANDROID_HOME=/path/to/android-sdk
./gradlew testDebugUnitTest   # runs the Claude client against a local fake API
./gradlew assembleDebug       # → app/build/outputs/apk/debug/app-debug.apk (needs the NDK 27.2.12479018 and CMake 3.22.1; downloads whisper.cpp v1.9.6)
./gradlew assembleRelease     # signed if the CV_* variables are set (see below)
```

## Stable signing (one-time setup)
Debug builds from CI get a new random key each time, so every update forces an uninstall, which wipes your API key and the Accessibility permission. Sign with your own key once and updates install over the top.

1. Make a keystore (keep the file and passwords safe, and never commit them):
```
keytool -genkeypair -v -keystore claudevoice.jks -alias claudevoice \
  -keyalg RSA -keysize 2048 -validity 10000
```
2. Turn it into text:
```
base64 -w0 claudevoice.jks > claudevoice.jks.b64     # on macOS: base64 -i claudevoice.jks
```
3. In the GitHub repo go to **Settings → Secrets and variables → Actions → New repository secret** and add four secrets:
   - `CV_KEYSTORE_BASE64`: the contents of `claudevoice.jks.b64`
   - `CV_KEYSTORE_PASSWORD`: the keystore password you chose
   - `CV_KEY_ALIAS`: `claudevoice` (the alias from step 1)
   - `CV_KEY_PASSWORD`: the key password (same as the keystore password if you pressed Enter)
4. Run the "Claude Voice APK" workflow. With the secrets set it builds and uploads a signed `app-release.apk`; without them it falls back to the debug build.

Switching from the old debug build to the signed build needs one last uninstall (it is a different signature), so you will set up the key and Accessibility once more. After that, updates install over the top and keep your settings.

To build signed locally, export `CV_KEYSTORE_FILE`, `CV_KEYSTORE_PASSWORD`, `CV_KEY_ALIAS` and `CV_KEY_PASSWORD` and run `./gradlew assembleRelease`.

## Notes
- Your API key is stored privately on the phone and sent only to `api.anthropic.com`.
- The bubble types using Accessibility "set text". In apps that block that, it pastes the text or copies it to the clipboard.
- Older phones (before Android 13) may still play a short beep each time listening restarts after a pause.
- Whisper is built for 64-bit ARM phones only (arm64-v8a).
