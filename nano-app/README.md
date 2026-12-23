# nano-app: Gemini Nano test harness

A minimal Android app that runs the corpus through Gemini Nano (ML Kit GenAI Prompt API) on the phone. Desktop prepares the inputs and scores the outputs; see `docs/superpowers/plans/2026-12-21-nano-eval.md`.

Needs a device with Gemini Nano (Pixel 10 Pro XL) and a locked bootloader. USB debugging must be on.

```bash
ADB=~/Android/Sdk/platform-tools/adb
APP=/sdcard/Android/data/com.recipeapp.nanoeval/files

./gradlew :nano-app:assembleDebug
$ADB install -r nano-app/build/outputs/apk/debug/nano-app-debug.apk
$ADB shell am start -n com.recipeapp.nanoeval/.MainActivity   # creates the app's files dir

./gradlew :import-eval:run --args="--export-inputs $PWD/build/nano-inputs"
$ADB shell mkdir -p $APP/inputs
$ADB push build/nano-inputs/. $APP/inputs/
```

On the phone, open **Nano eval**. If the status is `DOWNLOADABLE`, tap **Download model** and wait. Then tap **Run all inputs** and keep the screen on and the app in front, because Nano blocks background use.

```bash
rm -rf build/nano-drafts && $ADB pull $APP/drafts build/nano-drafts
./gradlew :import-eval:run --args="--score-drafts $PWD/build/nano-drafts"
cat build/nano-drafts/log.txt   # per-sample time and failures
```

Record the table and timings in `docs/superpowers/results/2026-12-phase2-results.md`, next to the rules and cloud numbers from Phase 1.

Without the phone, `./gradlew :import-eval:run --args="--ollama <model>"` runs the same on-device code path with a local Ollama model held to Nano's 4k budget. That checks the plumbing, not Nano's accuracy.
