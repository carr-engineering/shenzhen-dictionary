# Filming the App Review screen recording

App Review asked for a recording on a physical device, on the current iOS, that starts with launching the
app and shows the typical flow. `driver/` films it reproducibly: a UI-test bundle with no host app that
drives whatever SZ Dict is installed (bundle ID `com.szdict.app`), so it can run the exact TestFlight build
that was submitted. The iPhone's own Screen Recording captures it.

## Before you plug in

1. On the iPhone: update to the latest iOS (Settings → General → Software Update).
2. Install the submitted build from TestFlight. Delete any Xcode-installed development copy first, so the
   recording shows the build under review.
3. Settings → Privacy & Security → Developer Mode: on (restarts the phone). UI tests need it.
4. Put SZ Dict on the first Home Screen page, where the driver taps its icon.
5. Add Screen Recording to Control Center if it is not there.
6. Turn on Do Not Disturb so no notification lands in the video. Wi-Fi on (first Voice use downloads Apple's model).
7. On the Mac: volume up (it speaks Mandarin for the Voice step), and keep the screen free for the sign photo.

## Run it

Plug the iPhone in with a cable, unlock it and trust the Mac. Then, from the repository root:

1. Calibrate (not filmed). It opens every screen once, answers the camera and microphone prompts, saves the
   element tree and a screenshot of each screen, and lists every element it could not find (`MISSES:`).
   Claude reads that output and fixes the selectors in `ReviewFlow.swift`.

   ```bash
   store/app-review/driver/run.sh calibrate
   ```

2. Optional: delete SZ Dict and reinstall it from TestFlight, so the camera and microphone prompts appear in
   the recording. The driver taps Allow on them.

3. Record. The driver sends the phone to the Home Screen and beeps on the Mac: start the screen recording
   from Control Center then. It waits up to 25 seconds (`RECORD_WAIT=40` for more), taps the SZ Dict icon and
   runs the flow below, about 4 minutes. Hold the phone during the camera step: aim it at the sign the Mac shows.
   It beeps again at the end: stop the recording from the red status-bar pill.

   ```bash
   store/app-review/driver/run.sh record
   ```

   `PACE=1.3` before the command slows every pause by 30%.

4. In Photos, trim the start so the video begins on the Home Screen just before the icon tap. AirDrop it to
   the Mac and attach it to the reply in the Resolution Center.

## The flow (`ReviewFlow.testReviewFlow`)

| Step | What the reviewer sees |
| --- | --- |
| Launch | Home Screen, tap on SZ Dict, search home |
| Search | "hello", then "nh" finds 你好; the entry: pronunciation, scrolling, stroke-order animation; "hot pot" finds 火锅 |
| Sentence | 我想喝咖啡 split into words; tap 咖 for the words at that position |
| Handwriting | pen button, draw 人, pick it |
| Camera | OCR tab, camera permission, aim at the trail sign on the Mac, take photo, tap 为什么 |
| Voice | Voice tab, microphone permission, the Mac says a Mandarin sentence, live transcript, tap a word |
| Reading | type a short passage, tap a word |
| HSK | the HSK list, open a word |
| Settings | switch to Cantonese, look up 多謝 with Jyutping and audio, back to Mandarin, About & Attribution, privacy policy |

No account, purchase or user-generated content exists, so none is shown; the reply says so.

## Files

- `driver/ReviewDriverUITests/ReviewFlow.swift`: the flow and its helpers. Every step is soft: a missing element
  is logged as `MISS:` and the flow goes on.
- `driver/run.sh`: picks the connected iPhone (else iPad), runs the test, speaks the `SAY:` lines with the Mac's
  Tingting voice and opens `store/graphics/assets/ocr-sign.jpg` in Preview on `SHOW: sign`.
- `driver/out/`: logs, result bundles and exported screenshots (not committed).
