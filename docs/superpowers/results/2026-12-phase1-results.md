# Phase 1 import engine: results

Date: 2026-12-21. Branch `feat/import-engine`. Harness: `./gradlew :import-eval:run [--cloud] [--save-drafts DIR] [--check-page FILE]`.

## Corpus

| Sample | Kind | Verified by user |
|---|---|---|
| 5 × America's Test Kitchen print-to-PDF | PDF | yes |
| Food Wishes 2017 Tourtière | Web | yes |
| French Cooking Academy La Bourride | Web | yes (known rule gap: `bouquet-garni-heading`) |
| Jacques Pépin corn fritters | YouTube | no (Gemini draft, "seems to match", unconfirmed) |
| Cutting a chicken for sauté (technique video) | YouTube | no (Gemini draft, "seems to match", unconfirmed) |

## Rules only (no AI)

| Sample | Extractor | Warnings | Ingredients | Steps |
|---|---|---|---|---|
| atk-sausage-white-bean-soup | layout rules | none | 11/11 | 3/3 |
| atk-bay-scallop-corn-chowder | layout rules | none | 11/11 | 3/3 |
| atk-creamy-skillet-gnocchi-broccoli-pancetta | layout rules | none | 10/10 | 2/2 |
| atk-french-onion-white-bean-bake | layout rules | none | 13/13 | 6/6 |
| atk-white-beans-chorizo-quick-marinated-tomatoes-onion | layout rules | none | 12/12 | 3/3 |
| web-foodwishes-2017-tourtiere | text rules | NO_STEPS, UNEXPLAINED_TEXT | 26/26 | 0/0 (the post has no steps) |
| web-french-cooking-academy-la-bourride | text rules | UNEXPLAINED_TEXT | 22/22 (+1 extra) | 7/7 |
| YouTube × 2 | none | | rules find nothing; needs cloud AI | |

**Verified total (7 samples): ingredients 105/105 (+1 extra), steps 24/24, titles 7/7.**

## Cloud AI (Gemini `gemini-3.1-flash-lite`, third run)

| Sample | Ingredients | Steps |
|---|---|---|
| atk-sausage-white-bean-soup | 11/11 | 3/3 |
| atk-bay-scallop-corn-chowder | 11/11 | 3/3 |
| atk-creamy-skillet-gnocchi-broccoli-pancetta | 9/10 (+1) | 2/2 |
| atk-french-onion-white-bean-bake | 13/13 | 4/6 |
| atk-white-beans-chorizo-quick-marinated-tomatoes-onion | 12/12 | 3/3 |
| web-foodwishes-2017-tourtiere | 26/26 (title differs) | 0/0 |
| web-french-cooking-academy-la-bourride | 22/22 (+1) | 7/7 |
| youtube-pepin-corn-fritters | draft: 6 ingredients, 8 steps | |
| youtube-whole-chicken | draft: 1 ingredient, 10 steps | |

Cloud total on verified samples: ingredients 104/105, steps 22/24. Whole run: about 49k prompt and 4k output tokens.

## What the live runs taught us

- Run 1: 5 of 9 calls failed with HTTP 503 (Gemini overloaded) → added retry with backoff on 429, 500, 502, 503 and 504.
- Run 2: 3 calls hit Ktor CIO's default 15 s request timeout (video calls are about 28k tokens) → 180 s eval timeout, and timeouts are retried. Gemini also split each step into single sentences (French Onion: 6 steps → 18) → the prompt now requires one entry per source step, with the text copied verbatim.
- Run 3: all 9 calls succeeded, and cloud steps rose from 1/6 to 4/6 on French Onion and from 1/7 to 7/7 on La Bourride.

## Conclusion

Rules are reliable on the user's ATK PDFs and the two web pages, and stay first in the chain. Gemini is a strong fallback for text and the only path for YouTube. Next: Phase 2, Gemini Nano on Android against this same corpus.
