package com.recipeapp.eval

import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.importer.model.readingOrderText
import org.apache.pdfbox.Loader
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import javax.imageio.ImageIO

/** What the reader sees on the left of a sample card. */
sealed interface CheckSource {
    /** PNG bytes of each rendered PDF page. */
    class Pages(val png: List<ByteArray>) : CheckSource
    class Text(val text: String) : CheckSource
}

class CheckSample(val entry: ManifestEntry, val expected: RecipeDraft, val source: CheckSource)

/** Builds one self-contained HTML page for a human to compare each expected recipe with its source. */
object CheckPage {
    private const val DPI = 100f

    /** Loads every manifest entry that has an expected file; entries without one are skipped. */
    fun load(corpus: Corpus): List<CheckSample> =
        corpus.entries().mapNotNull { entry ->
            val expected = corpus.expected(entry) ?: return@mapNotNull null
            val source = when (entry.kind) {
                SourceKind.PDF -> CheckSource.Pages(renderPdf(corpus.sourceFile(entry)))
                else -> {
                    val doc = corpus.document(entry)
                    CheckSource.Text(doc.plainText ?: doc.readingOrderText())
                }
            }
            CheckSample(entry, expected, source)
        }

    fun skippedCount(corpus: Corpus): Int = corpus.entries().count { it.expected == null }

    private fun renderPdf(file: File): List<ByteArray> {
        check(file.isFile) { "corpus sources missing: see corpus/README.md" }
        Loader.loadPDF(file).use { pdf ->
            val renderer = PDFRenderer(pdf)
            return (0 until pdf.numberOfPages).map { i ->
                val out = ByteArrayOutputStream()
                ImageIO.write(renderer.renderImageWithDPI(i, DPI, ImageType.RGB), "png", out)
                out.toByteArray()
            }
        }
    }

    private val RULE_GAPS = mapOf(
        "bouquet-garni-heading" to
            "The rule extractor reads the \u201CBouquet garni\u201D heading as an ingredient; the expected recipe is still the true answer.",
    )

    fun render(samples: List<CheckSample>, skippedYoutube: Int = 0): String {
        val verified = samples.count { it.entry.verifiedByUser }
        val pct = if (samples.isEmpty()) 0 else Math.round(verified * 100f / samples.size)
        val sb = StringBuilder()
        sb.append(HEAD)
        sb.append(
            """<header class="top"><div class="top-in">
<div class="intro"><h1>Corpus check</h1><p>Compare each expected recipe (right) with its source (left). Tick it when they match, then export.</p></div>
<div class="count"><div><strong id="count">$verified</strong> of ${samples.size} verified</div><div class="bar" aria-hidden="true"><div id="barfill" style="width:$pct%"></div></div></div>
<button type="button" id="export">Export verified ids (.json)</button>
</div></header>
<div class="wrap"><nav aria-label="Samples">
"""
        )
        for (s in samples) {
            val on = if (s.entry.verifiedByUser) " on" else ""
            sb.append("""<a href="#${esc(s.entry.id)}"><span class="dot$on" data-dot="${esc(s.entry.id)}"></span><span class="nt">${esc(s.expected.title)}</span><span class="nk">${kindLabel(s.entry.kind)}</span></a>""").append('\n')
        }
        sb.append("</nav>\n<main>\n")
        samples.forEach { sb.append(card(it)) }
        val note = if (skippedYoutube > 0) " YouTube samples appear once their cloud drafts exist." else ""
        sb.append("<p class=\"foot\">${samples.size} samples shown.$note</p>\n</main></div>\n")
        sb.append(SCRIPT)
        sb.append("</body></html>\n")
        return sb.toString()
    }

    private fun kindLabel(k: SourceKind) = if (k == SourceKind.PDF) "PDF" else "WEB"

    private fun card(s: CheckSample): String {
        val e = s.entry
        val id = esc(e.id)
        val sb = StringBuilder()
        val badge = if (e.kind == SourceKind.PDF) "pdf" else "web"
        sb.append("""<section id="$id" class="card"><div class="ch"><span class="badge $badge">${kindLabel(e.kind)}</span><h2>${esc(s.expected.title)}</h2><code>$id</code></div>""")
        val looks = buildList {
            e.knownRuleGap?.let { gap ->
                val why = RULE_GAPS[gap] ?: "The rule extractor is known to get this sample wrong."
                add("Known rule gap <code>${esc(gap)}</code>: ${esc(why)}")
            }
            e.reviewNotes.forEach { add(esc(it)) }
        }
        if (looks.isNotEmpty()) {
            sb.append("<div class=\"look\"><strong>Please look at:</strong>")
            if (looks.size == 1) sb.append(' ').append(looks[0]) else sb.append("<ul>").append(looks.joinToString("") { "<li>$it</li>" }).append("</ul>")
            sb.append("</div>")
        }
        sb.append("<div class=\"cols\"><div class=\"src\">")
        when (val src = s.source) {
            is CheckSource.Pages -> {
                val n = src.png.size
                sb.append("<div class=\"lbl\">Source · ${if (n == 1) "page 1 of 1" else "$n pages"}</div>")
                src.png.forEachIndexed { i, png ->
                    val uri = "data:image/png;base64," + Base64.getEncoder().encodeToString(png)
                    sb.append("""<div class="pg"><img src="$uri" alt="PDF page ${i + 1} of $n" title="Click to toggle full size"></div>""")
                }
                sb.append("<p class=\"hint\">PDF pages rendered at 100 dpi, embedded in the file. Click a page to toggle full size.</p>")
            }
            is CheckSource.Text -> {
                sb.append("<div class=\"lbl\">Source · extracted page text</div><pre>${esc(src.text)}</pre>")
                sb.append("<p class=\"hint\">Text as extracted from the saved page.</p>")
            }
        }
        sb.append("</div><div class=\"exp\"><div class=\"lbl\">Expected recipe</div>")
        sb.append(recipe(s.expected))
        val on = e.verifiedByUser
        sb.append("""<label class="ok${if (on) " on" else ""}"><input type="checkbox" data-id="$id"${if (on) " checked" else ""}> This matches the source</label>""")
        sb.append("</div></div></section>\n")
        return sb.toString()
    }

    private fun recipe(r: RecipeDraft): String {
        val sb = StringBuilder("<div><h3>${esc(r.title)}</h3>")
        val meta = listOfNotNull(r.yield?.let { esc(it) }, r.totalTime?.let { esc(it) }).joinToString(" · ")
        if (meta.isNotEmpty()) sb.append("<p class=\"meta\">$meta</p>")
        sb.append("</div>")
        val count = r.ingredientGroups.sumOf { it.items.size }
        sb.append("<div><h4>Ingredients <span>($count)</span></h4>")
        for (g in r.ingredientGroups) {
            g.name?.let { sb.append("<h5>${esc(it)} <span>(${g.items.size})</span></h5>") }
            sb.append("<ul>").append(g.items.joinToString("") { "<li>${esc(it.raw)}</li>" }).append("</ul>")
        }
        sb.append("</div>")
        sb.append("<div><h4>Steps <span>(${r.steps.size})</span></h4><ol>")
        sb.append(r.steps.joinToString("") { "<li>${esc(it)}</li>" }).append("</ol></div>")
        if (r.notes.isNotEmpty()) {
            sb.append("<div><h4>Notes <span>(${r.notes.size})</span></h4><ul>")
            sb.append(r.notes.joinToString("") { "<li>${esc(it)}</li>" }).append("</ul></div>")
        }
        return sb.toString()
    }

    internal fun esc(s: String): String = buildString(s.length) {
        for (c in s) when (c) {
            '&' -> append("&amp;"); '<' -> append("&lt;"); '>' -> append("&gt;")
            '"' -> append("&quot;"); '\'' -> append("&#39;"); else -> append(c)
        }
    }

    private val HEAD = """<!doctype html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Corpus check page</title>
<link rel="preconnect" href="https://fonts.googleapis.com">
<link href="https://fonts.googleapis.com/css2?family=Inter:wght@400;500;600;700&amp;family=JetBrains+Mono:wght@400;500&amp;display=swap" rel="stylesheet">
<style>
body{margin:0;background:#F6F5F2;font-family:Inter,system-ui,-apple-system,"Segoe UI",sans-serif;color:#1C1B19;min-height:100vh}
a{color:#1F5F8B}a:hover{color:#163F5C}
code{font-family:"JetBrains Mono",ui-monospace,Menlo,Consolas,monospace}
input[type=checkbox]{width:22px;height:22px;accent-color:#1F5F8B;margin:0}
.top{position:sticky;top:0;z-index:2;background:#fff;border-bottom:1px solid #DEDBD4}
.top-in{max-width:1360px;margin:0 auto;padding:16px 24px;display:flex;flex-wrap:wrap;align-items:center;gap:16px 24px}
.intro{flex:1 1 360px;min-width:0}.intro h1{margin:0;font-size:22px;font-weight:700}
.intro p{margin:4px 0 0;font-size:14px;color:#5B5850}
.count{display:flex;align-items:center;gap:12px;font-size:14px;color:#3A3832}.count strong{font-size:18px}
.bar{width:140px;height:8px;border-radius:4px;background:#E7E4DD;overflow:hidden}.bar div{height:8px;background:#1F5F8B}
#export{min-height:44px;padding:0 18px;border-radius:8px;border:0;background:#1F5F8B;color:#fff;font:600 14px Inter,system-ui,sans-serif;cursor:pointer}
.wrap{max-width:1360px;margin:0 auto;padding:24px;display:flex;flex-wrap:wrap;gap:24px;align-items:flex-start}
nav{flex:1 1 240px;max-width:280px;background:#fff;border:1px solid #DEDBD4;border-radius:10px;padding:8px}
nav a{display:flex;align-items:center;gap:10px;min-height:44px;padding:0 10px;border-radius:6px;text-decoration:none;color:#1C1B19;font-size:13px}
.dot{flex:none;width:10px;height:10px;border-radius:5px;border:2px solid #1F5F8B;background:#fff}.dot.on{background:#1F5F8B}
.nt{flex:1;min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.nk{flex:none;font-size:11px;font-weight:600;color:#5B5850}
main{flex:999 1 640px;min-width:0;display:flex;flex-direction:column;gap:24px}
.card{background:#fff;border:1px solid #DEDBD4;border-radius:10px;scroll-margin-top:96px}
.ch{display:flex;flex-wrap:wrap;align-items:center;gap:12px;padding:16px 20px;border-bottom:1px solid #ECE9E3}
.ch h2{margin:0;font-size:18px;font-weight:600;flex:1 1 240px}.ch code{font-size:12px;color:#5B5850}
.badge{font-size:11px;font-weight:700;letter-spacing:.06em;padding:4px 8px;border-radius:4px}
.badge.pdf{background:#E6EEF4;color:#163F5C}.badge.web{background:#EDE8F3;color:#4A3666}
.look{margin:16px 20px 0;padding:12px 14px;border-radius:8px;background:#FFF4DB;border:1px solid #EBCF8F;font-size:13px;line-height:1.5;color:#5C3D00}
.look ul{margin:4px 0 0;padding-left:18px}
.cols{display:grid;grid-template-columns:repeat(auto-fit,minmax(300px,1fr))}
.src{padding:20px;border-right:1px solid #ECE9E3;background:#FAF9F7;min-width:0}
.exp{padding:20px;display:flex;flex-direction:column;gap:16px;min-width:0}
.lbl{font-size:12px;font-weight:600;color:#5B5850;text-transform:uppercase;letter-spacing:.05em;margin-bottom:10px}
.exp .lbl{margin-bottom:0}
.pg{background:#fff;border:1px solid #D5D1C8;box-shadow:0 1px 3px rgba(0,0,0,.08);overflow:auto;margin-bottom:10px;max-height:90vh}
.pg img{display:block;width:100%;height:auto;cursor:zoom-in}.pg img.full{width:auto;max-width:none;cursor:zoom-out}
pre{margin:0;max-height:320px;overflow:auto;white-space:pre-wrap;font:12.5px/1.6 "JetBrains Mono",ui-monospace,Menlo,Consolas,monospace;color:#3A3832;background:#fff;border:1px solid #D5D1C8;border-radius:6px;padding:12px}
.hint{margin:8px 0 0;font-size:12px;color:#5B5850}
h3{margin:0;font-size:20px}.meta{margin:4px 0 0;font-size:14px;color:#5B5850}
h4{margin:0 0 6px;font-size:14px}h5{margin:10px 0 4px;font-size:13px;color:#3A3832}h4 span,h5 span{font-weight:400;color:#5B5850}
.exp ul,.exp ol{margin:0;padding-left:20px;font-size:14px;line-height:1.6}.exp ol{display:flex;flex-direction:column;gap:6px;padding-left:20px}
.ok{display:flex;align-items:center;gap:12px;min-height:48px;padding:0 14px;border-radius:8px;border:1px solid #D5D1C8;background:#fff;font-size:15px;font-weight:600;cursor:pointer;margin-top:auto}
.ok.on{border-color:#1F5F8B;background:#E6EEF4}
.foot{margin:0;font-size:13px;color:#5B5850;text-align:center}
</style></head><body>
"""

    private val SCRIPT = """<script>
(function(){
var boxes=[].slice.call(document.querySelectorAll('input[type=checkbox][data-id]'));
function sync(){
  var n=0;
  boxes.forEach(function(b){
    if(b.checked)n++;
    b.parentNode.classList.toggle('on',b.checked);
    var d=document.querySelector('[data-dot="'+b.getAttribute('data-id')+'"]');
    if(d)d.classList.toggle('on',b.checked);
  });
  document.getElementById('count').textContent=n;
  document.getElementById('barfill').style.width=(boxes.length?Math.round(n*100/boxes.length):0)+'%';
}
boxes.forEach(function(b){b.addEventListener('change',sync)});
[].forEach.call(document.querySelectorAll('.pg img'),function(i){i.addEventListener('click',function(){i.classList.toggle('full')})});
document.getElementById('export').addEventListener('click',function(){
  var ids=boxes.filter(function(b){return b.checked}).map(function(b){return b.getAttribute('data-id')});
  var url=URL.createObjectURL(new Blob([JSON.stringify(ids,null,2)+'\n'],{type:'application/json'}));
  var a=document.createElement('a');a.href=url;a.download='verified-ids.json';
  document.body.appendChild(a);a.click();a.remove();URL.revokeObjectURL(url);
});
sync();
})();
</script>
"""
}
