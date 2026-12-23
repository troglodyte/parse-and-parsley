"""Throwaway spike: rule-based parser for ATK print-to-PDF recipes.
Usage: python3 -I parse_atk.py file.pdf  -> prints JSON
"""
import json, re, subprocess, sys, html
from xml.etree import ElementTree as ET

STEP_RE = re.compile(r"^(\d{1,2})$")
FRACTIONS = "¼½¾⅓⅔⅛⅜⅝⅞"

def words(pdf):
    xml = subprocess.run(["pdftotext", "-bbox", pdf, "-"], capture_output=True, text=True).stdout
    xml = re.sub(r"<!DOCTYPE[^>]*>", "", xml)
    xml = re.sub(r'xmlns="[^"]+"', "", xml)
    root = ET.fromstring(xml)
    out, yoff = [], 0.0
    for page in root.iter("page"):
        h = float(page.get("height"))
        for w in page.iter("word"):
            out.append(dict(t=html.unescape(w.text or ""), x=float(w.get("xMin")), x2=float(w.get("xMax")),
                            y=float(w.get("yMin")) + yoff, y2=float(w.get("yMax")) + yoff))
        yoff += h
    return out

def lines(ws):
    """Group words into lines by y, keeping x of first word."""
    ws = sorted(ws, key=lambda w: (round(w["y"]), w["x"]))
    res = []
    for w in ws:
        if res and abs(res[-1]["y"] - w["y"]) < 3:
            res[-1]["words"].append(w)
        else:
            res.append(dict(y=w["y"], y2=w["y2"], words=[w]))
    for l in res:
        l["words"].sort(key=lambda w: w["x"])
        l["x"] = l["words"][0]["x"]
        l["text"] = " ".join(w["t"] for w in l["words"])
    return res

def parse(pdf):
    ws = words(pdf)
    ing_h = next(w for w in ws if w["t"] == "Ingredients")
    ins_h = next(w for w in ws if w["t"] == "Instructions" and abs(w["y"] - ing_h["y"]) < 3)
    split = ins_h["x"] - 5
    top = ing_h["y"] - 1

    head = [l["text"] for l in lines([w for w in ws if w["y"] < top])]
    title_lines, meta, why = [], {}, []
    mode = "title"
    for t in head:
        if mode == "title" and re.match(r"^(Serves|Makes)\b", t):
            meta["yield"] = t; mode = "meta"; continue
        if mode in ("title",) : title_lines.append(t); continue
        if t.startswith("Time"):
            meta["time"] = t.split("-", 1)[-1].strip(); continue
        if t == "Why This Recipe Works":
            mode = "why"; continue
        if mode == "why": why.append(t)

    body = [w for w in ws if w["y"] > ing_h["y2"]]
    left = lines([w for w in body if w["x2"] <= split + 2])
    right = lines([w for w in body if w["x"] >= split])

    # Ingredients: new item when vertical gap is larger than a normal line step.
    items, groups, cur_group = [], [], None
    prev = None
    steps_y = [b["y"] - a["y"] for a, b in zip(left, left[1:]) if 0 < b["y"] - a["y"] < 60]
    wrap = min(steps_y) * 1.3 if steps_y else 18
    for l in left:
        gap = l["y"] - prev["y"] if prev else 99
        is_heading = l["text"].isupper() or l["text"].lower().startswith("for the")
        if is_heading:
            cur_group = l["text"].rstrip(":").title(); prev = l; continue
        if prev is None or gap > wrap or gap < 0:   # gap<-50: page change
            items.append(dict(group=cur_group, text=l["text"]))
        else:
            items[-1]["text"] += " " + l["text"]
        prev = l

    # Instructions: new step when line starts with a bare number token at the column's step x.
    steps = []
    for l in right:
        first = l["words"][0]["t"]
        if STEP_RE.match(first) and len(l["words"]) > 1 and int(first) == len(steps) + 1:
            steps.append(" ".join(w["t"] for w in l["words"][1:]))
        elif steps:
            steps[-1] += " " + l["text"]
        # text before step 1 in right column is ignored

    return dict(title=" ".join(title_lines), **meta, why=" ".join(why),
                ingredients=items, steps=steps)

if __name__ == "__main__":
    print(json.dumps(parse(sys.argv[1]), indent=1, ensure_ascii=False))
