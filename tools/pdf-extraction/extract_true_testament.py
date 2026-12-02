#!/usr/bin/env python3
"""
Extract "True Testament: The Restored Marcionite Canon" (Seventh Edition,
v7.6, print edition with Greek) into two JSON collections for the app:

  * Evangelion  (the Evangelion)
  * Letters     (the ten letters of Paul: Galatians … Philemon)

Both carry the English reading text with its section headings, the Orthodox
reference + attestation marker, book and chapter introductions, chapter
summaries and the verse commentary footnotes. The Greek printed under every
verse, and the "Doctrine:" mark printed under some verses, are recognised (so
they can never leak into the English) but are not exported: the doctrine marks
point into the book's "Doctrines of the True Testament" section, which the app
does not include (removed in version 1.3.1 of the app; revision 2 of the files).

How the PDF is laid out (verified by inspecting fonts, sizes and colours):

  Book title page            NotoSerif Bold 24pt            "EVANGELION"
  Book introduction          Regular 10pt + Bold 14pt subheadings + bullets
  Chapter heading            Bold 16pt                      "Evangelion - Chapter 1"
  Chapter introduction       "CHAPTER INTRODUCTION" Bold 8pt grey, then Italic 10.5pt
  Section heading            Bold 11pt (centred)
  Verse label                Bold 10pt                      "TT 1:1 " (also "TT 2:25a ")
  Verse text                 Regular 10pt black
  Orthodox ref + attestation Italic 8pt #666666            " [Lk. 3:1] (A)"
  Greek                      Regular 9.5pt #1f1f1f (indented)
  Doctrine mark              Bold 7.5pt "Doctrine: " + Italic 7.5pt   (recognised, not exported)
  Commentary footnotes       Italic 8pt #404040             "TT 1:2–3 — ..."
  Chapter summary            "CHAPTER SUMMARY" + authentic verse count
  End-of-book essay          Bold 14pt title + "Appendix — <Book>"   (not imported)
  Running header / page no.  Italic 8pt top of page / Regular 9pt bottom

Scripture parsing stops at "Doctrines of the True Testament" (a topical index
that re-quotes verses), so nothing after it can be mistaken for scripture.

Every chapter ends with a CHAPTER SUMMARY stating how many authentic verses it
has and how many are Attested (A) and Probable (P). Those printed numbers are
used to verify the extraction chapter by chapter; the Greek preface states the
total (1,521 verses), which is verified too.

Usage:
  python extract_true_testament.py <pdf> <out-dir>
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from collections import Counter, OrderedDict
from pathlib import Path

from pdfspans import Line, Span, clean, group_lines, is_greek, join_lines, load_spans

FIRST_PAGE = 22            # "EVANGELION" book-title page (PDF page index, 1-based)
EXPECTED_TOTAL = 1521      # stated in "The Greek Text" preface

LABEL_RE = re.compile(r"^TT (\d+):(\d+)([a-z]?)$")
CHAPTER_RE = re.compile(r"^(.+) - Chapter (\d+)$")
FOOTNOTE_RE = re.compile(
    r"^TT (\d+):(\d+[a-z]?)(?:\s*[–-]\s*(?:(\d+):)?(\d+[a-z]?))? — (.*)$")
MARKER_RE = re.compile(r"^\[[^\]]+\](?: \[[^\]]+\])* \((A|P)\)$")
SUMMARY_ROW_RE = re.compile(r"^(\d+) (Attested by patristic source|Unattested–Probable|"
                            r"Verses added by orthodox editors \(set aside\))$")

# Numbering features of the edition itself. Each was checked by eye against the
# rendered PDF page and against the printed chapter summary; they are preserved
# exactly as printed and listed in the report instead of being "fixed".
VERIFIED_NUMBERING = {
    "gap before Galatians 3:12 (previous 10)":
        "Galatians 3 has no verse 11 in this edition: TT 3:10 is followed by TT 3:12 "
        "(printed page 157). The chapter has 13 verses (3:1–10, 3:12–14), matching its "
        "printed CHAPTER SUMMARY.",
    "chapter does not start at verse 1: 2 Corinthians 4:0a":
        "2 Corinthians 4 opens with a verse the edition labels 4:0a ([2 Cor. 4:3]), placed "
        "before 4:1 (printed page 277; also listed as 4:0a in the Patristic Witnesses table).",
}

BOOK_ABBREVIATIONS = OrderedDict([
    ("Evangelion", "Ev"),
    ("Galatians", "Gal"),
    ("1 Corinthians", "1 Cor"),
    ("2 Corinthians", "2 Cor"),
    ("Romans", "Rom"),
    ("1 Thessalonians", "1 Thess"),
    ("2 Thessalonians", "2 Thess"),
    ("Laodiceans (Ephesians)", "Laod"),
    ("Colossians", "Col"),
    ("Philippians", "Phil"),
    ("Philemon", "Phlm"),
])


def classify(s: Span) -> str:
    t = s.text.strip()
    st, sz, c = s.style, s.size, s.color
    if st == "Italic" and sz == 8.0 and c == 0x666666 and s.y0 < 36:
        return "HEADER"
    if st == "Regular" and sz == 9.0 and c == 0x4D4D4D and s.y0 > 600:
        return "PAGENUM"
    if st == "Bold" and sz == 18.0 and c == 0 and t.startswith("Doctrines of the True Testament"):
        return "END"
    if st == "Bold" and sz == 24.0 and c == 0:
        return "SUMMARY_COUNT" if t.isdigit() else "BOOK_TITLE"
    if st == "Bold" and sz == 16.0 and c == 0:
        return "CHAPTER_HEADING"
    if st == "Bold" and sz == 10.0 and c == 0 and LABEL_RE.match(t):
        return "LABEL"
    if st == "Regular" and sz == 10.0 and c == 0:
        return "TEXT"
    if st == "Italic" and sz == 8.0 and c == 0x666666:
        return "MARKER"
    if st == "Regular" and sz == 9.5 and c == 0x1F1F1F:
        return "GREEK"
    if st == "Bold" and sz == 7.5 and c == 0x6B6B6B:
        return "DOCTRINE_LABEL"
    if st == "Italic" and sz == 7.5 and c == 0x6B6B6B:
        return "DOCTRINE"
    if st == "Italic" and sz == 8.0 and c == 0x404040:
        return "FOOTNOTE"
    if st == "Bold" and sz == 11.0 and c == 0:
        return "SECTION_HEADING"
    if st == "Bold" and sz == 8.0 and c == 0x737373:
        return "INTRO_LABEL"
    if st == "Italic" and sz == 10.5 and c == 0x333333:
        return "INTRO_TEXT"
    if st == "Bold" and sz == 18.0 and c == 0x262626:
        return "DROPCAP"
    if st == "Bold" and sz == 9.0 and "S U M M A R Y" in t:
        return "SUMMARY_LABEL"
    if st == "Bold" and sz == 7.0 and c == 0x666666:
        return "SUMMARY_SUBLABEL"
    if st == "Regular" and sz == 9.0 and c == 0:
        return "SMALL_TEXT"          # summary rows and appendix-essay body
    if st == "Italic" and sz == 9.5 and c == 0x4D4D4D:
        return "SUMMARY_NOTE"
    if st == "Bold" and sz == 14.0 and c == 0:
        return "SUBHEADING"          # book-intro subheadings / appendix-essay titles
    if st == "Italic" and sz == 9.0 and c == 0x4D4D4D:
        return "APPENDIX_LABEL"
    return "OTHER"


def label_key(num: int, suffix: str) -> tuple[int, str]:
    return (num, suffix)


class Extractor:
    def __init__(self) -> None:
        self.books: list[dict] = []
        self.book: dict | None = None
        self.chapter: dict | None = None
        self.verse: dict | None = None
        self.state = "START"
        self.pending_heading: list[str] = []
        self.intro_lines: list[Line] = []           # current book intro
        self.chapter_intro: list[tuple[Line, str]] = []
        self.dropcap: Span | None = None
        self.footnote: dict | None = None
        self.issues: list[str] = []
        self.summaries: dict[tuple[str, int], dict] = {}
        self.summary_target: tuple[str, int] | None = None
        self.unclassified: Counter = Counter()

    # ---- helpers -------------------------------------------------------
    def issue(self, line: Line, msg: str) -> None:
        self.issues.append(f"PDF p.{line.page}: {msg} :: {clean(line.text)[:90]}")

    def close_verse(self) -> None:
        if self.verse is None:
            return
        v = self.verse
        v["text"] = join_lines(v.pop("_text"))
        v["marker"] = join_lines(v.pop("_marker"))
        v["greek"] = join_lines(v.pop("_greek"))
        self.chapter["verses"].append(v)
        self.verse = None

    def close_footnote(self) -> None:
        if self.footnote is not None:
            self.footnote["text"] = join_lines(self.footnote.pop("_text"))
            self.book["_footnotes"].append(self.footnote)
            self.footnote = None

    def close_chapter_intro(self) -> None:
        if self.dropcap is not None:
            dc = self.dropcap
            target = next((i for i, (ln, _) in enumerate(self.chapter_intro)
                           if ln.page == dc.page and dc.y0 - 1 <= ln.y0 <= dc.spans[0].y1), None)
            if target is None:
                self.issue(dc, "drop cap without an introduction line to attach to")
            else:
                ln, text = self.chapter_intro[target]
                self.chapter_intro[target] = (ln, dc.text.strip() + text)
            self.dropcap = None
        if self.chapter is not None and self.chapter_intro:
            self.chapter["intro"] = paragraphs(self.chapter_intro, gap=20.0)
        self.chapter_intro = []

    def close_book(self) -> None:
        self.close_verse()
        self.close_footnote()
        self.close_chapter_intro()
        if self.book is not None:
            self.books.append(self.book)
        self.book = None
        self.chapter = None

    # ---- main loop -----------------------------------------------------
    def feed(self, line: Line) -> bool:
        """Process one visual line. Returns False when the scripture region ends."""
        kinds = [classify(s) for s in line.spans]
        for s, k in zip(line.spans, kinds):
            s.kind = k
        first = kinds[0]

        if first in ("HEADER", "PAGENUM"):
            if len(set(kinds)) > 1:
                self.issue(line, "header/page-number line mixed with other content")
            return True
        if first == "END":
            self.close_book()
            return False

        if first == "BOOK_TITLE":
            self.close_book()
            title = clean(line.text)
            self.book = {"titleCaps": title, "name": None, "intro_lines": [], "chapters": [],
                         "_footnotes": []}
            self.state = "BOOK_INTRO"
            return True

        if self.book is None:
            self.issue(line, "content before first book title")
            return True

        if first == "CHAPTER_HEADING":
            self.close_verse()
            self.close_chapter_intro()
            m = CHAPTER_RE.match(clean(line.text))
            if not m:
                self.issue(line, "unparseable chapter heading")
                return True
            name, num = m.group(1), int(m.group(2))
            if self.book["name"] is None:
                self.book["name"] = name
                if name.upper() != self.book["titleCaps"]:
                    self.issue(line, f"chapter heading book '{name}' differs from title page")
            elif name != self.book["name"]:
                self.issue(line, f"chapter heading names book '{name}' inside '{self.book['name']}'")
            expected = len(self.book["chapters"]) + 1
            if num != expected:
                self.issue(line, f"chapter {num} found where chapter {expected} was expected")
            self.chapter = {"number": num, "verses": []}
            self.book["chapters"].append(self.chapter)
            self.pending_heading = []
            self.state = "CHAPTER"
            return True

        if self.state == "BOOK_INTRO":
            # Book introduction: everything up to the first chapter heading.
            self.book["intro_lines"].append(line)
            return True

        if self.state == "APPENDIX":
            # End-of-book essay: not scripture, not imported.
            return True

        if first == "SUBHEADING":
            # Bold 14pt after the chapters of a book = start of the appendix essay.
            self.close_verse()
            self.close_footnote()
            self.close_chapter_intro()
            self.state = "APPENDIX"
            return True

        if first == "INTRO_LABEL":
            self.close_verse()
            self.state = "CHAPTER_INTRO"
            return True

        if first in ("INTRO_TEXT", "DROPCAP"):
            if self.state != "CHAPTER_INTRO":
                self.issue(line, "chapter-introduction text outside an introduction")
            if all(s.kind == "DROPCAP" for s in line.spans):
                # The drop cap's baseline sits below the first intro line; it is
                # re-attached to the line it overlaps in close_chapter_intro().
                self.dropcap = line
            else:
                self.chapter_intro.append((line, "".join(s.text for s in line.spans)))
            return True

        if first == "SECTION_HEADING":
            self.close_verse()
            self.close_chapter_intro()
            if any(k != "SECTION_HEADING" for k in kinds):
                self.issue(line, "section heading mixed with other content")
            self.pending_heading.append(clean(line.text))
            self.state = "CHAPTER"
            return True

        if first in ("SUMMARY_LABEL", "SUMMARY_COUNT", "SUMMARY_SUBLABEL", "SUMMARY_NOTE",
                     "SMALL_TEXT"):
            self.close_verse()
            self.close_chapter_intro()
            key = (self.book["name"], self.chapter["number"])
            summ = self.summaries.setdefault(key, {})
            # The big count and a summary row can share a baseline, so parse span by span.
            for s in line.spans:
                t = clean(s.text)
                if s.kind in ("SMALL_TEXT", "SUMMARY_NOTE"):
                    summ.setdefault("rows", []).append(t)
                if s.kind == "SUMMARY_COUNT":
                    summ["authentic"] = int(t)
                elif s.kind == "SMALL_TEXT":
                    m = SUMMARY_ROW_RE.match(t)
                    if m:
                        n, what = int(m.group(1)), m.group(2)
                        if what.startswith("Attested"):
                            summ["attested"] = n
                        elif what.startswith("Unattested"):
                            summ["probable"] = n
                        else:
                            summ["setAside"] = n
                    else:
                        self.issue(line, "unexpected small text inside a chapter")
                elif s.kind == "SUMMARY_NOTE":
                    summ.setdefault("notes", []).append(t)
                elif s.kind not in ("SUMMARY_LABEL", "SUMMARY_SUBLABEL"):
                    self.issue(line, f"unexpected {s.kind} in chapter summary")
            self.state = "SUMMARY"
            return True

        if first == "FOOTNOTE":
            t = clean(line.text)
            m = FOOTNOTE_RE.match(t)
            if m:
                self.close_footnote()
                c1, v1, c2, v2, rest = m.groups()
                self.footnote = {"chapter": int(c1), "from": v1,
                                 "toChapter": int(c2) if c2 else int(c1),
                                 "to": v2 or v1, "_text": [rest], "page": line.page}
            elif self.footnote is not None:
                self.footnote["_text"].append(t)
            else:
                self.issue(line, "footnote continuation without a footnote start")
            return True

        if first == "LABEL":
            self.close_verse()
            self.close_chapter_intro()
            if self.state not in ("CHAPTER", "CHAPTER_INTRO"):
                self.issue(line, f"verse label in state {self.state}")
            m = LABEL_RE.match(line.spans[0].text.strip())
            c, n, suf = int(m.group(1)), int(m.group(2)), m.group(3)
            if self.chapter is None or c != self.chapter["number"]:
                self.issue(line, f"verse label chapter {c} inside chapter "
                                 f"{self.chapter['number'] if self.chapter else None}")
            self.verse = {"number": f"{n}{suf}", "_num": n, "_suf": suf, "page": line.page,
                          "heading": " ".join(self.pending_heading) or None,
                          "_text": [], "_marker": [], "_greek": [], "tags": []}
            self.pending_heading = []
            self.state = "CHAPTER"
            self.add_verse_spans(line, line.spans[1:])
            return True

        if first in ("TEXT", "MARKER", "GREEK", "DOCTRINE_LABEL", "DOCTRINE"):
            if self.verse is None:
                self.issue(line, f"{first} outside a verse")
                return True
            self.add_verse_spans(line, line.spans)
            return True

        self.unclassified[(first, line.spans[0].font, line.spans[0].size)] += 1
        self.issue(line, f"unclassified line ({first}) inside chapter")
        return True

    def add_verse_spans(self, line: Line, spans: list[Span]) -> None:
        v = self.verse
        for s in spans:
            k = s.kind
            if k == "TEXT":
                if v["_marker"] or v["_greek"]:
                    self.issue(line, "verse text after the marker/Greek (verse "
                                     f"{self.chapter['number']}:{v['number']})")
                if is_greek(s.text):
                    self.issue(line, "Greek characters in English verse text")
                v["_text"].append(s.text)
                v.setdefault("_pages", set()).add(line.page)
            elif k == "MARKER":
                v["_marker"].append(s.text)
            elif k == "GREEK":
                v["_greek"].append(s.text)
            elif k == "DOCTRINE_LABEL":
                if s.text.strip() != "Doctrine:":
                    self.issue(line, "unexpected doctrine label")
                v["tags"].append("Doctrine:")
            elif k == "DOCTRINE":
                if not v["tags"]:
                    self.issue(line, "doctrine text without label")
                    v["tags"].append("Doctrine:")
                v["tags"][-1] = clean(v["tags"][-1] + " " + s.text)
            else:
                self.issue(line, f"unexpected {k} span inside verse")


def paragraphs(items: list[tuple[Line, str]], gap: float) -> str:
    """Join lines into paragraphs; a vertical gap larger than `gap` starts a new one."""
    paras: list[list[str]] = []
    prev: Line | None = None
    for line, text in items:
        new_para = prev is None or (line.page == prev.page and line.base - prev.base > gap)
        if new_para:
            paras.append([text])
        else:
            paras[-1].append(text)
        prev = line
    return "\n\n".join(join_lines(p) for p in paras)


def book_intro_text(lines: list[Line]) -> str:
    """Book introduction as light markup: '## ' headings, '• ' bullets, blank-line paragraphs."""
    blocks: list[tuple[str, list[str]]] = []      # (type, parts)
    prev: Line | None = None
    for line in lines:
        kinds = [classify(s) for s in line.spans]
        if kinds[0] in ("HEADER", "PAGENUM"):
            continue
        text = clean(line.text)
        if kinds[0] == "SUBHEADING":
            if blocks and blocks[-1][0] == "h" and prev is not None and line.base - prev.base < 22:
                blocks[-1][1].append(text)
            else:
                blocks.append(("h", [text]))
        elif text.startswith("•"):
            blocks.append(("b", [text.lstrip("• ").strip()]))
        else:
            gap = (line.base - prev.base) if (prev is not None and prev.page == line.page) else 0
            if not blocks or blocks[-1][0] == "h" or gap > 18.5:
                blocks.append(("p", [text]))
            else:
                blocks[-1][1].append(text)
        prev = line
    out = []
    for kind, parts in blocks:
        body = join_lines(parts)
        out.append({"h": "## ", "b": "• ", "p": ""}[kind] + body)
    return "\n\n".join(out)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("pdf")
    ap.add_argument("outdir")
    args = ap.parse_args()

    pages = load_spans(args.pdf, FIRST_PAGE)
    ex = Extractor()
    for page_spans in pages:
        stop = False
        for line in group_lines(page_spans):
            if not ex.feed(line):
                stop = True
                break
        if stop:
            break
    else:
        ex.issues.append("scripture region end marker ('Doctrines of the True Testament') not found")

    # ---- verification ---------------------------------------------------
    report: list[str] = []
    notes_out: list[str] = []
    total = 0
    problems = list(ex.issues)
    for book in ex.books:
        name = book["name"]
        if name not in BOOK_ABBREVIATIONS:
            problems.append(f"unknown book name {name!r}")
        for ch in book["chapters"]:
            vs = ch["verses"]
            total += len(vs)
            prev = None
            seen = set()
            for v in vs:
                ref = f"{name} {ch['number']}:{v['number']}"
                key = label_key(v["_num"], v["_suf"])
                if v["number"] in seen:
                    problems.append(f"duplicate verse {ref}")
                seen.add(v["number"])
                if prev is not None:
                    if key <= prev:
                        problems.append(f"verse out of order: {ref}")
                    elif v["_suf"] == "" and v["_num"] != prev[0] + 1:
                        problems.append(f"gap before {ref} (previous {prev[0]}{prev[1]})")
                    elif v["_suf"] and v["_num"] != prev[0]:
                        problems.append(f"lettered verse {ref} does not follow verse {v['_num']}")
                elif key != (1, ""):
                    problems.append(f"chapter does not start at verse 1: {ref}")
                prev = key
                if not v["text"]:
                    problems.append(f"empty English text: {ref}")
                if not v["greek"]:
                    problems.append(f"missing Greek: {ref}")
                elif not is_greek(v["greek"]):
                    problems.append(f"Greek field not Greek: {ref}")
                if not MARKER_RE.match(v["marker"]):
                    problems.append(f"unexpected marker {v['marker']!r}: {ref}")
            summ = ex.summaries.get((name, ch["number"]), {})
            att = sum(1 for v in vs if v["marker"].endswith("(A)"))
            prob = sum(1 for v in vs if v["marker"].endswith("(P)"))
            ok = (summ.get("authentic") == len(vs) and summ.get("attested") == att
                  and summ.get("probable") == prob)
            report.append(f"| {name} {ch['number']} | {len(vs)} | {summ.get('authentic')} | "
                          f"{att}/{prob} | {summ.get('attested')}/{summ.get('probable')} | "
                          f"{'OK' if ok else 'MISMATCH'} |")
            if not ok:
                problems.append(f"chapter summary mismatch: {name} {ch['number']}: extracted "
                                f"{len(vs)} ({att}A/{prob}P), printed {summ}")
        # footnotes must point at verses that exist
        for fn in book["_footnotes"]:
            chap = next((c for c in book["chapters"] if c["number"] == fn["chapter"]), None)
            labels = [v["number"] for v in chap["verses"]] if chap else []
            for end in ("from", "to"):
                if fn[end] not in labels:
                    # e.g. the note "TT 4:0–1" refers to the verse labelled 4:0a
                    cands = [l for l in labels if re.fullmatch(re.escape(fn[end]) + r"[a-z]", l)]
                    if cands:
                        resolved = cands[0] if end == "from" else cands[-1]
                        notes_out.append(f"Commentary note '{name} {fn['chapter']}:{fn[end]}' "
                                         f"attached to verse {fn['chapter']}:{resolved}")
                        fn[end] = resolved
            if fn["from"] not in labels:
                problems.append(f"footnote start {name} {fn['chapter']}:{fn['from']} has no verse "
                                f"(p.{fn['page']})")
            if fn["toChapter"] != fn["chapter"]:
                problems.append(f"footnote spans chapters: {name} {fn['chapter']}:{fn['from']}–"
                                f"{fn['toChapter']}:{fn['to']}")
            elif fn["to"] not in labels:
                problems.append(f"footnote end {name} {fn['chapter']}:{fn['to']} has no verse")
    if total != EXPECTED_TOTAL:
        problems.append(f"total verses {total} != {EXPECTED_TOTAL} stated in the edition")
    verified = [VERIFIED_NUMBERING[p] for p in problems if p in VERIFIED_NUMBERING]
    problems = [p for p in problems if p not in VERIFIED_NUMBERING]
    missing = [k for k in VERIFIED_NUMBERING if VERIFIED_NUMBERING[k] not in verified]
    for k in missing:
        problems.append(f"expected edition feature not seen (re-check): {k}")

    # ---- build JSON -----------------------------------------------------
    outdir = Path(args.outdir)
    outdir.mkdir(parents=True, exist_ok=True)
    source_note = ("from True Testament: The Restored Marcionite Canon, by W. C. Muenchow IV. "
                   "Seventh Edition, v7.6. © 2026 True Testament Publishing. Licensed CC BY-NC-ND 4.0. "
                   "truetestament.org")
    en_books = []
    for book in ex.books:
        name = book["name"]
        en_ch = []
        for ch in book["chapters"]:
            verses_en = []
            for v in ch["verses"]:
                e = {"number": v["number"], "text": v["text"]}
                if v["heading"]:
                    e["heading"] = v["heading"]
                if v["marker"]:
                    e["marker"] = v["marker"]
                # v["tags"] holds the doctrine marks: recognised above, deliberately not exported
                verses_en.append(e)
            c_en = {"number": ch["number"]}
            if ch.get("intro"):
                c_en["intro"] = ch["intro"]
            c_en["verses"] = verses_en
            summ = ex.summaries.get((name, ch["number"]), {})
            if "authentic" in summ:
                # The printed CHAPTER SUMMARY, line by line, in its original wording.
                c_en["summary"] = "\n".join([f"{summ['authentic']} authentic verses"]
                                            + summ.get("rows", []))
            notes = [{"from": fn["from"], "to": fn["to"], "text": fn["text"]}
                     for fn in book["_footnotes"] if fn["chapter"] == ch["number"]]
            if notes:
                c_en["commentary"] = notes
            en_ch.append(c_en)
        b_en = {"name": name, "abbreviation": BOOK_ABBREVIATIONS.get(name, name)}
        intro = book_intro_text(book["intro_lines"])
        if intro:
            b_en["intro"] = intro
        b_en["chapters"] = en_ch
        en_books.append(b_en)

    source = Path(args.pdf).name
    evangelion_books = [b for b in en_books if b["name"] == "Evangelion"]
    letter_books = [b for b in en_books if b["name"] != "Evangelion"]
    if len(evangelion_books) != 1 or len(letter_books) != 10:
        problems.append(f"expected 1 Evangelion and 10 letters, found {len(evangelion_books)} and {len(letter_books)}")
    collections = {
        "true-testament-evangelion.json": {
            "id": "true-testament-v7.6-evangelion", "name": "Evangelion", "abbreviation": "Ev",
            "description": "The Evangelion, " + source_note, "books": evangelion_books},
        "true-testament-letters.json": {
            "id": "true-testament-v7.6-letters", "name": "Letters", "abbreviation": "Ltr",
            "description": "The ten letters of Paul (the Apostolikon), " + source_note, "books": letter_books},
    }
    for filename, c in collections.items():
        # revision 2: the doctrine marks are left out (installed copies are updated by the app)
        doc = {"format": "canon-collection", "formatVersion": 1,
               "collection": {"id": c["id"], "name": c["name"], "abbreviation": c["abbreviation"],
                              "language": "en", "edition": "True Testament, Seventh Edition (v7.6)",
                              "description": c["description"], "source": source, "revision": 2},
               "books": c["books"]}
        (outdir / filename).write_text(json.dumps(doc, ensure_ascii=False, indent=1))

    # ---- report ---------------------------------------------------------
    n_notes = sum(len(b["_footnotes"]) for b in ex.books)
    n_head = sum(1 for b in ex.books for c in b["chapters"] for v in c["verses"] if v["heading"])
    n_tags = sum(len(v["tags"]) for b in ex.books for c in b["chapters"] for v in c["verses"])
    n_lettered = sum(1 for b in ex.books for c in b["chapters"] for v in c["verses"] if v["_suf"])
    empty = [f"{b['name']} {c['number']}" for b in ex.books for c in b["chapters"] if not c["verses"]]
    crossing = [f"{b['name']} {c['number']}:{v['number']} (PDF p.{min(v['_pages'])}–{max(v['_pages'])})"
                for b in ex.books for c in b["chapters"] for v in c["verses"]
                if len(v.get("_pages", ())) > 1]
    notes_out.append("Chapters with no authentic verses (kept, with their printed summary): "
                     + ", ".join(empty))
    notes_out.append(f"Verses whose English text continues across a page break and was "
                     f"re-joined ({len(crossing)}): " + "; ".join(crossing))
    summary_lines = [
        f"Books: {len(ex.books)}; chapters: {sum(len(b['chapters']) for b in ex.books)}; "
        f"verses: {total} (expected {EXPECTED_TOTAL}); lettered sub-verses: {n_lettered}",
        f"Section headings: {n_head}; doctrine marks (recognised, not exported): {n_tags}; commentary notes: {n_notes}",
        f"Problems: {len(problems)}",
    ]
    print("\n".join(summary_lines))
    for p in problems:
        print("  PROBLEM:", p)
    for v in verified:
        print("  VERIFIED:", v)
    for n in notes_out:
        print("  NOTE:", n)
    (outdir / "true-testament-report.md").write_text(
        "# True Testament extraction report\n\n" + "\n".join(f"- {s}" for s in summary_lines)
        + "\n\n## Problems\n\n" + ("\n".join(f"- {p}" for p in problems) or "None.")
        + "\n\n## Numbering preserved as printed (verified by eye)\n\n"
        + ("\n".join(f"- {v}" for v in verified) or "None.")
        + "\n\n## Notes\n\n" + ("\n".join(f"- {n}" for n in notes_out) or "None.")
        + "\n\n## Chapter-by-chapter check against the printed CHAPTER SUMMARY\n\n"
        + "| Chapter | Extracted | Printed | Extracted A/P | Printed A/P | Result |\n"
        + "|---|---|---|---|---|---|\n" + "\n".join(report) + "\n")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
