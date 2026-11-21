# Claude Voice: a Wispr-Flow-style voice keyboard for Android

Tap the mic in any app and talk. Claude cleans up what you said and types it in.

**How it works**
1. **Speech to text on the phone**, using Android's built-in recognizer (Google's, free, with no key needed). It keeps listening through pauses until you tap again.
2. **Cleanup by Claude**, using your own API key. It removes filler words, fixes punctuation, applies "no wait, I mean…" corrections, formats lists, and matches the tone of the app you're typing in.
3. **Typed into the text box** you're in.

**Extras**
- **Edit mode**: select some text, tap the mic, and say what to change ("make this more polite", "translate to Spanish").
- **AI button**: turns cleanup off so the raw words are typed.
- **Your style and spelling list**: you set these in the app.
- If Claude fails or is offline, the raw text is typed instead, so nothing you say is lost.

## Install
1. Get `app-debug.apk` (from the chat, or from GitHub → Actions → "Claude Voice APK" → artifact).
2. Open it on your phone and allow "install unknown apps" when asked.
3. Open **Claude Voice** and do the steps there: allow the microphone, turn on the keyboard, paste your API key, and tap **Test API key**.
4. In any app, switch keyboards (with the 🌐 key or the keyboard icon in the nav bar) to **Claude Voice Keyboard**.

## Cost
Haiku 5.5 is the default. It costs $0.10 per million input tokens and $0.50 per million output tokens, so a typical dictation costs a tiny fraction of a cent.

## Build
```
export ANDROID_HOME=/path/to/android-sdk
./gradlew assembleDebug   # → app/build/outputs/apk/debug/app-debug.apk
```

## Notes
- Your API key is stored privately on the phone and sent only to `api.anthropic.com`.
- Some phones play a short beep each time listening restarts after a pause.
- Ideas for later: on-device Whisper (for offline use and better accuracy), and an "undo cleanup" button.
