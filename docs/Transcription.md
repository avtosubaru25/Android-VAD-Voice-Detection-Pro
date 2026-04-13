# Example App — Recording & Transcription Guide

This document summarizes how the example app records audio, transcribes it with OpenAI, manages files, and estimates cost/balance.

## Where files are stored

- Recordings (.wav) and primary transcripts (.txt) are saved next to each other in:
  - `/sdcard/Android/data/com.konovalov.vad.example/files/Music/`
- The app may also reference a general app files root (for future use):
  - `/sdcard/Android/data/com.konovalov.vad.example/files/`

Useful ADB commands on an emulator/device:

```
adb -s <device_id> shell ls -1 /sdcard/Android/data/com.konovalov.vad.example/files/Music
adb -s <device_id> shell cat /sdcard/Android/data/com.konovalov.vad.example/files/Music/<file>.txt
```

## Recording

- Tap the round Record button to start/stop recording.
- A foreground notification “Recording in progress” appears while recording.
- Files will be created as `record_YYYYMMDD_HHMMSS.wav` with matching `record_YYYYMMDD_HHMMSS.txt` after transcription.

## Transcription options

Open the Transcription screen and press the “Transcription” button to open the menu:

- “🎙️ Transcribe Current” — transcribes the currently selected or last recorded `.wav`.
- “📦 Batch Transcribe All” — transcribes all recordings in the Music folder.
  - Files already having a `.txt` are skipped.
  - A summary dialog shows Success / Failed / Skipped.
- “⛔ Cancel Transcription” — cancels a running transcription job.
- “🧹 Clear Cache” — clears in-memory transcription cache.

### Output format (.txt)

Each transcript file includes a header and the text:

```
Transcript
Model: <model_id>
File: <wav_file_name>
Date: <YYYY-MM-DD HH:MM:SS>
---
<recognized_text>
```

## Models and quality tips

- `gpt-4o-transcribe` — fast, good for short phrases; handles multiple languages.
- `whisper-1` — stable recognition for longer or noisier Russian speech; fixed pricing.
- `gpt-4o-transcribe-diarize` — when selected, the app requests diarized JSON segments and flattens them into readable lines.

Quality tips:
- Record 5–10 seconds or longer for better results.
- Reduce background noise; hold the device closer to the speaker.

## Cost and balance

- After a successful transcription, the app estimates request cost and tries to display remaining balance next to “Cost / Balance”.
- Balance fetching strategy:
  1) Try the Credits (grants) endpoint.
  2) If not available, compute `remaining = subscription.hard_limit - usage.current_month` via Subscription + Usage endpoints.
 - Some accounts/organizations may not return balance data; the app can be extended to use `OpenAI-Organization` header when needed.
 - Optional organization header: if your account belongs to an organization that requires the header, set `OPENAI_ORG` in `local.properties` or provide the `OPENAI_ORG` environment variable before building. The app will add `OpenAI-Organization: <your_org_id>` to transcription and billing requests.
   - Example `local.properties` entry:
     
     ```
     OPENAI_ORG=org-xxxxxxxxxxxxxxxxxxxxxxxx
     ```
   - Or set an environment variable in your shell before running Gradle:
     
     ```
     setx OPENAI_ORG org-xxxxxxxxxxxxxxxxxxxxxxxx
     ```
 
 - Note: Some accounts/organizations may still not return balance data depending on plan and dashboard API availability.

## Deletion behavior

From the recordings list or dialogs:

- Delete selected files — deletes chosen `.wav` and their nearby `.txt`; also attempts to delete a `.txt` copy from the app’s root files directory if present.
- Delete current — deletes the `.wav` currently playing and its `.txt`.
- Delete all — removes all recordings and their `.txt` files.

## Known notes

- On Android 14+ the app uses the “microphone” foreground service type to comply with platform requirements.
- Transcripts are saved next to recordings; if needed, you can move them elsewhere (e.g., export to another folder).
