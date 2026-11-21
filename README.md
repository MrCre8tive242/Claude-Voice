# Claude Voice: Wispr-Flow-style voice typing for Android

A floating mic bubble appears in any text box. Hold it, talk, and let go. Claude cleans up what you said and types it in.

**How it works**
1. **Speech to text on the phone**, using Android's built-in recognizer (Google's, free, with no key needed). It keeps listening through pauses until you tap again.
2. **Cleanup by Claude**, using your own API key. It removes filler words, fixes punctuation, applies "no wait, I mean…" corrections, formats lists, and matches the tone of the app you're typing in.
3. **Typed into the text box** you're in.

**Two ways to use it**
- **Floating bubble (recommended)**: an Accessibility service shows a mic bubble whenever a text box is focused, so you keep your normal keyboard. Hold to talk and let go to finish, or tap to start and tap to stop. Drag it to move it.
- **Keyboard (backup)**: for apps that block the bubble.

**Extras**
- **Edit mode**: select some text, tap the mic, and say what to change ("make this more polite", "translate to Spanish").
- **AI button**: turns cleanup off so the raw words are typed.
- **Your style and spelling list**: you set these in the app.
- **Live typing**: Claude's text appears in the field as it is written, instead of after a wait.
- **Undo**: after a cleanup, tap the status line to get your exact words back.
- **Continues your sentence**: Claude sees the last few lines before the cursor, so new text fits what is already there.
- Hold ⌫ to keep deleting. There are quick keys for , . ? ! @.
- Optional: start listening as soon as the keyboard opens.
- Password fields are typed as spoken and never sent to Claude.
- If you switch apps while Claude is working, the text is copied to the clipboard instead of typed into the wrong place.
- If Claude fails or is offline, the raw text is typed instead, so nothing you say is lost.

## Install
1. Get `app-debug.apk` (from the chat, or from GitHub → Actions → "Claude Voice APK" → artifact).
2. Open it on your phone and allow "install unknown apps" when asked.
3. Open **Claude Voice** and do the steps there: allow the microphone, turn on the keyboard, paste your API key, and tap **Test API key**.
4. Tap **Turn on floating bubble** and switch on **Claude Voice bubble**. On Android 13 and newer, if it says "Restricted setting", tap **App info**, then ⋮ → **Allow restricted settings**, and try again.
5. Optional backup: in any app, switch keyboards (with the 🌐 key or the keyboard icon in the nav bar) to **Claude Voice Keyboard**.

## Cost
Haiku 5.5 is the default. It costs $0.10 per million input tokens and $0.50 per million output tokens, so a typical dictation costs a tiny fraction of a cent.

## Build
```
export ANDROID_HOME=/path/to/android-sdk
./gradlew testDebugUnitTest   # runs the Claude client against a local fake API
./gradlew assembleDebug       # → app/build/outputs/apk/debug/app-debug.apk
```

## Notes
- Your API key is stored privately on the phone and sent only to `api.anthropic.com`.
- The bubble types using Accessibility "set text". In apps that block that, it pastes the text or copies it to the clipboard.
- Some phones play a short beep each time listening restarts after a pause.
- Ideas for later: on-device Whisper (for offline use, better accuracy, and no restart beeps).
