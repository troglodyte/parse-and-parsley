# Test corpus

| Directory | Holds | In git |
|---|---|---|
| `expected/` | Recipes written for this project, as serialized `RecipeDraft` JSON. Used by the storage, Markdown and shopping-list tests, and by **Load corpus samples** in the desktop app. | yes |
| `ocr/` | Hand-made text-recognition results for made-up pages, in the `OcrPage` JSON format. | yes |
| `pdf/` | Original recipes as small web pages, and the same pages printed to PDF with Chrome. Used by the single-column PDF tests. | yes |
| `sources/` | Real recipes from other publishers, with their hand-checked transcriptions. | **no** |

`sources/` is copyrighted third-party content, so it is git-ignored and must never be committed, and neither must text copied from it.
The tests that need it are skipped with `corpus sources missing` when it is absent.
Everything else runs without it.

## Using your own sources

To run those tests, or the `import-eval` scoring, put your own samples in `sources/`:

```text
corpus/sources/
  manifest.json          # the list of samples
  expected/<id>.json     # the correct result, a serialized RecipeDraft
  atk/<name>.pdf         # PDFs printed from a browser
  web/<name>.html        # saved web pages
  youtube/<name>.json    # { "url", "title", "description" }
```

One entry of `manifest.json`:

```json
{
  "id": "web-my-soup",
  "source": "sources/web/my-soup.html",
  "kind": "WEB",
  "expected": "sources/expected/web-my-soup.json",
  "verifiedByUser": true
}
```

`kind` is `PDF`, `WEB` or `YOUTUBE`.
`expected` can be `null` until somebody has written the correct result.
A few tests name specific files that only the maintainer has, so those stay skipped or need changing.
