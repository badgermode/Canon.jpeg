#!/usr/bin/env python3
"""Builds the Study texts (interlinear Hebrew Bible and Greek New Testament) from the
open data exported by the Bíblia Interlinear project.

Input: a checkout of https://github.com/josafams/biblia-interlinear, branch gh-pages
(the built site; its data files are under dados/). The commit used is recorded in the
report. Output, all regenerated, never hand-edited:

  app/src/main/assets/study/study-hebrew-bible.json   canon-collection v2, verse text = BSB
  app/src/main/assets/study/study-greek-nt.json       canon-collection v2, verse text = BSB
  app/src/main/assets/study/words-hebrew-bible.tsv    one line per verse with its words
  app/src/main/assets/study/words-greek-nt.tsv
  app/src/main/assets/study/lexicon.tsv               Strong's entries in English
  docs/extraction/study-report.md

Words file, one line per block:  book <TAB> chapter <TAB> blockKey <TAB> word <TAB> word ...
where each word is six fields joined by U+001F:
  original (cantillation and morpheme slashes removed) | Strong's key | English gloss |
  morphology code | gloss kind ("" aligned, "l" most common rendering, "r" by rule) | Greek lemma
A block whose line has no words has no counterpart in the original text of this edition.

Lexicon file, one line per Strong's key:
  key <TAB> lemma <TAB> transliteration <TAB> pronunciation <TAB> origin <TAB> definition <TAB> BSB renderings

The script exits non-zero if any check fails.
"""
import json
import os
import re
import subprocess
import sys
import unicodedata

US = "\x1f"

OT = ["GEN", "EXO", "LEV", "NUM", "DEU", "JOS", "JDG", "RUT", "1SA", "2SA", "1KI", "2KI", "1CH", "2CH",
      "EZR", "NEH", "EST", "JOB", "PSA", "PRO", "ECC", "SNG", "ISA", "JER", "LAM", "EZK", "DAN", "HOS",
      "JOL", "AMO", "OBA", "JON", "MIC", "NAM", "HAB", "ZEP", "HAG", "ZEC", "MAL"]
NT = ["MAT", "MRK", "LUK", "JHN", "ACT", "ROM", "1CO", "2CO", "GAL", "EPH", "PHP", "COL", "1TH", "2TH",
      "1TI", "2TI", "TIT", "PHM", "HEB", "JAS", "1PE", "2PE", "1JN", "2JN", "3JN", "JUD", "REV"]

# English book names and abbreviations. The New Testament names are those of the built-in
# BSB New Testament (checked below), so the two read alike.
NAMES = {
    "GEN": ("Genesis", "Gen"), "EXO": ("Exodus", "Exod"), "LEV": ("Leviticus", "Lev"),
    "NUM": ("Numbers", "Num"), "DEU": ("Deuteronomy", "Deut"), "JOS": ("Joshua", "Josh"),
    "JDG": ("Judges", "Judg"), "RUT": ("Ruth", "Ruth"), "1SA": ("1 Samuel", "1 Sam"),
    "2SA": ("2 Samuel", "2 Sam"), "1KI": ("1 Kings", "1 Kgs"), "2KI": ("2 Kings", "2 Kgs"),
    "1CH": ("1 Chronicles", "1 Chr"), "2CH": ("2 Chronicles", "2 Chr"), "EZR": ("Ezra", "Ezra"),
    "NEH": ("Nehemiah", "Neh"), "EST": ("Esther", "Esth"), "JOB": ("Job", "Job"),
    "PSA": ("Psalms", "Ps"), "PRO": ("Proverbs", "Prov"), "ECC": ("Ecclesiastes", "Eccl"),
    "SNG": ("Song of Solomon", "Song"), "ISA": ("Isaiah", "Isa"), "JER": ("Jeremiah", "Jer"),
    "LAM": ("Lamentations", "Lam"), "EZK": ("Ezekiel", "Ezek"), "DAN": ("Daniel", "Dan"),
    "HOS": ("Hosea", "Hos"), "JOL": ("Joel", "Joel"), "AMO": ("Amos", "Amos"),
    "OBA": ("Obadiah", "Obad"), "JON": ("Jonah", "Jonah"), "MIC": ("Micah", "Mic"),
    "NAM": ("Nahum", "Nah"), "HAB": ("Habakkuk", "Hab"), "ZEP": ("Zephaniah", "Zeph"),
    "HAG": ("Haggai", "Hag"), "ZEC": ("Zechariah", "Zech"), "MAL": ("Malachi", "Mal"),
    "MAT": ("Matthew", "Matt"), "MRK": ("Mark", "Mark"), "LUK": ("Luke", "Luke"),
    "JHN": ("John", "John"), "ACT": ("Acts", "Acts"), "ROM": ("Romans", "Rom"),
    "1CO": ("1 Corinthians", "1 Cor"), "2CO": ("2 Corinthians", "2 Cor"),
    "GAL": ("Galatians", "Gal"), "EPH": ("Ephesians", "Eph"), "PHP": ("Philippians", "Phil"),
    "COL": ("Colossians", "Col"), "1TH": ("1 Thessalonians", "1 Thess"),
    "2TH": ("2 Thessalonians", "2 Thess"), "1TI": ("1 Timothy", "1 Tim"),
    "2TI": ("2 Timothy", "2 Tim"), "TIT": ("Titus", "Titus"), "PHM": ("Philemon", "Phlm"),
    "HEB": ("Hebrews", "Heb"), "JAS": ("James", "Jas"), "1PE": ("1 Peter", "1 Pet"),
    "2PE": ("2 Peter", "2 Pet"), "1JN": ("1 John", "1 John"), "2JN": ("2 John", "2 John"),
    "3JN": ("3 John", "3 John"), "JUD": ("Jude", "Jude"), "REV": ("Revelation", "Rev"),
}

# The English lexicon leaves the origin of the seven Hebrew prefix particles (which have no
# Strong's number) in Portuguese; these are their English equivalents.
PARTICLE_ORIGIN = {
    "partícula inseparável (prefixo)": "inseparable particle (prefix)",
}

CREDITS = (
    "Hebrew and Aramaic with morphology: Open Scriptures Hebrew Bible (morphhb), on the Westminster "
    "Leningrad Codex, CC BY 4.0. Greek: SBL Greek New Testament, © 2010 Society of Biblical Literature "
    "and Logos Bible Software, CC BY 4.0; morphology and lemmas: MorphGNT (J. K. Tauber), CC BY-SA 3.0. "
    "English verses: Berean Standard Bible, public domain. Word glosses (aligned with the BSB) and "
    "lexicon: Bíblia Interlinear project (github.com/josafams/biblia-interlinear), CC BY-SA 4.0, "
    "lexicon from James Strong's dictionary in the Open Scriptures digital edition. The glosses are "
    "not part of the Berean Standard Bible."
)

STUDY = [
    ("study-hebrew-bible", "Hebrew Bible", "he", OT,
     "The Hebrew Bible, Genesis to Malachi, in Hebrew and Aramaic, word by word with transliteration "
     "and an English gloss, and the Berean Standard Bible under each verse. "),
    ("study-greek-nt", "Greek New Testament", "grc", NT,
     "The New Testament, Matthew to Revelation, in Greek, word by word with transliteration and an "
     "English gloss, and the Berean Standard Bible under each verse. "),
]

HEB_MARKS = re.compile("[֑-ֽ֯׀׃]")


def clean_original(word):
    """Removes Hebrew cantillation, meteg, paseq, sof pasuq and morpheme slashes; keeps vowels."""
    s = unicodedata.normalize("NFD", word)
    s = HEB_MARKS.sub("", s).replace("/", "")
    return unicodedata.normalize("NFC", s)


def load_js(path):
    s = open(path, encoding="utf-8").read()
    return json.loads(s[s.index(",") + 1: s.rindex(")")])


def chapters_of(dados, book):
    return sorted(int(f[:-3]) for f in os.listdir(f"{dados}/cap/{book}") if f.endswith(".js"))


def field(s):
    if any(c in s for c in "\t\n\r" + US):
        raise ValueError(f"separator inside a field: {s!r}")
    return s


def main():
    if len(sys.argv) != 3:
        sys.exit("usage: build_study.py <biblia-interlinear gh-pages checkout> <Gospel repo root>")
    src, repo = sys.argv[1], sys.argv[2]
    dados = f"{src}/dados"
    out = f"{repo}/app/src/main/assets/study"
    os.makedirs(out, exist_ok=True)
    try:
        commit = subprocess.check_output(["git", "-C", src, "rev-parse", "HEAD"], text=True).strip()
    except Exception:
        commit = "unknown"

    problems = []
    report = []
    used_keys = set()
    stats = {}

    for uid, name, lang, books, desc in STUDY:
        coll_books = []
        lines = []
        n_verses = n_words = n_empty = n_titles = 0
        gloss_kinds = {}
        for code in books:
            bname, babbr = NAMES[code]
            chapters = []
            for ch in chapters_of(dados, code):
                orig = load_js(f"{dados}/cap/{code}/{ch}.js")
                en = load_js(f"{dados}/en/cap/{code}/{ch}.js")
                if orig["book"] != code or orig["chapter"] != ch:
                    problems.append(f"{code} {ch}: file says {orig['book']} {orig['chapter']}")
                en_by_n = {v["n"]: v for v in en["v"]}
                if sorted(en_by_n) != [v["n"] for v in orig["v"]]:
                    problems.append(f"{code} {ch}: verse numbers differ between original and English")
                verses = []
                for v in orig["v"]:
                    e = en_by_n.get(v["n"])
                    if e is None:
                        continue
                    text = e.get("b", "").strip()
                    if not text:
                        problems.append(f"{code} {ch}:{v['n']}: no English text")
                    glosses = e.get("g", [])
                    if len(glosses) != len(v["w"]):
                        problems.append(f"{code} {ch}:{v['n']}: {len(v['w'])} words but {len(glosses)} glosses")
                    if v["n"] == 0:
                        key = "title"
                        verses.append({"key": key, "kind": "paragraph", "text": text})
                        n_titles += 1
                    else:
                        key = str(v["n"])
                        verses.append({"number": v["n"], "text": text})
                    words = []
                    for w, g in zip(v["w"], glosses):
                        original = clean_original(w[0])
                        strong = w[1] or ""
                        lemma = (w[5] or "") if len(w) > 5 else ""
                        gloss, kind = g[0], g[1]
                        if not original:
                            problems.append(f"{code} {ch}:{v['n']}: empty original word")
                        used_keys.add(strong)
                        gloss_kinds[kind] = gloss_kinds.get(kind, 0) + 1
                        words.append(US.join(field(x) for x in (original, strong, gloss, w[4] or "", kind, lemma)))
                    if not words:
                        n_empty += 1
                    n_verses += 1
                    n_words += len(words)
                    lines.append("\t".join([bname, str(ch), key] + words))
                chapters.append({"number": ch, "verses": verses})
            book = {"name": bname, "abbreviation": babbr, "chapters": chapters}
            if code == "PSA":
                book["chapterLabel"] = "Psalm"
            coll_books.append(book)

        collection = {
            "format": "canon-collection",
            "formatVersion": 2,
            "collection": {
                "id": uid,
                "name": name,
                "abbreviation": "BSB",
                "language": lang,
                "edition": "Interlinear, with the Berean Standard Bible",
                "description": desc + CREDITS,
                "source": f"biblia-interlinear@{commit[:12]}",
                "revision": 1,
            },
            "books": coll_books,
        }
        with open(f"{out}/{uid}.json", "w", encoding="utf-8") as f:
            json.dump(collection, f, ensure_ascii=False, indent=0)
            f.write("\n")
        with open(f"{out}/words-{uid[len('study-'):]}.tsv", "w", encoding="utf-8") as f:
            f.write("\n".join(lines) + "\n")
        stats[uid] = dict(books=len(coll_books), chapters=sum(len(b["chapters"]) for b in coll_books),
                          verses=n_verses, words=n_words, empty=n_empty, titles=n_titles, kinds=gloss_kinds)

    # Lexicon: lemma and transliteration from the main lexicon, the rest from the English one.
    lex_lines = []
    missing = []
    for letter in ("H", "G"):
        base = load_js(f"{dados}/lex/{letter}.js")
        en = load_js(f"{dados}/en/lex/{letter}.js")
        for key in sorted(base, key=lambda k: (not k[1:].isdigit(), int(k[1:]) if k[1:].isdigit() else 0, k)):
            b, e = base[key], en.get(key)
            if e is None:
                missing.append(key)
                continue
            origin = PARTICLE_ORIGIN.get(e.get("o", ""), e.get("o", ""))
            lex_lines.append("\t".join(field(x or "") for x in (
                key, b.get("l", ""), b.get("x", ""), e.get("p", ""), origin, e.get("s", ""), e.get("t", ""))))
    with open(f"{out}/lexicon.tsv", "w", encoding="utf-8") as f:
        f.write("\n".join(lex_lines) + "\n")
    lex_keys = {line.split("\t", 1)[0] for line in lex_lines}
    no_entry = sorted(k for k in used_keys if k and k not in lex_keys)
    no_key = "" in used_keys

    # Portuguese left in the English lexicon (accented words that English does not use).
    pt_left = [l.split("\t")[0] for l in lex_lines
               if re.search(r"\b(palavra|raiz|aramaico|partícula|origem|correspondente|derivado|verbo|nome)\b", "\t".join(l.split("\t")[4:]))]

    # Cross-check: the BSB New Testament verses against Gospel's built-in BSB New Testament,
    # which was extracted independently from the Bible Hub print PDF.
    builtin = json.load(open(f"{repo}/app/src/main/assets/library/bsb-new-testament.json", encoding="utf-8"))
    norm = lambda s: re.sub(r"\s+", " ", s.replace(" ", " ")).strip()
    bt = {(b["name"], c["number"], str(v["number"])): norm(v["text"])
          for b in builtin["books"] for c in b["chapters"] for v in c["verses"] if "number" in v}
    nt = json.load(open(f"{out}/study-greek-nt.json", encoding="utf-8"))
    same = differ = absent = 0
    diffs = []
    for b in nt["books"]:
        for c in b["chapters"]:
            for v in c["verses"]:
                k = (b["name"], c["number"], str(v.get("number")))
                if k not in bt:
                    absent += 1
                    diffs.append(f"{k[0]} {k[1]}:{k[2]} not in the built-in BSB")
                elif bt[k] == norm(v["text"]):
                    same += 1
                else:
                    differ += 1
                    if len(diffs) < 40:
                        diffs.append(f"{k[0]} {k[1]}:{k[2]}\n  study:    {norm(v['text'])}\n  built-in: {bt[k]}")
    builtin_names = [b["name"] for b in builtin["books"]]
    if builtin_names != [NAMES[c][0] for c in NT]:
        problems.append(f"New Testament book names differ from the built-in BSB: {builtin_names}")

    if missing:
        problems.append(f"{len(missing)} lexicon keys have no English entry: {missing[:10]}")
    if no_entry:
        problems.append(f"{len(no_entry)} Strong's keys used in the text have no lexicon entry: {no_entry[:10]}")

    report.append("# Study texts: build report\n")
    report.append(f"Source: Bíblia Interlinear, gh-pages commit `{commit}`.\n")
    report.append("Regenerate with `tools/study-data/build_study.py <checkout> <repo>`.\n")
    for uid, s in stats.items():
        report.append(f"## {uid}\n")
        report.append(f"- {s['books']} books, {s['chapters']} chapters, {s['verses']} blocks "
                      f"({s['titles']} psalm titles), {s['words']} original words")
        report.append(f"- {s['empty']} blocks with no counterpart in the original text")
        report.append(f"- Gloss kinds: aligned {s['kinds'].get('', 0)}, most common rendering "
                      f"{s['kinds'].get('l', 0)}, by rule {s['kinds'].get('r', 0)}"
                      + "".join(f", {k!r} {n}" for k, n in s["kinds"].items() if k not in ("", "l", "r")) + "\n")
    report.append("## Lexicon\n")
    report.append(f"- {len(lex_lines)} entries; words without a Strong's key: {'yes' if no_key else 'none'}")
    report.append(f"- Entries whose origin, definition or renderings may still hold Portuguese: {len(pt_left)}"
                  + (f" ({', '.join(pt_left[:20])}{' …' if len(pt_left) > 20 else ''})" if pt_left else "") + "\n")
    report.append("## BSB New Testament cross-check\n")
    report.append(f"Against the built-in `bsb-new-testament.json` (extracted from the print PDF): "
                  f"{same} verses identical, {differ} different, {absent} absent there.\n")
    if diffs:
        report.append("First differences:\n\n```")
        report.extend(diffs)
        report.append("```\n")
    report.append("## Problems\n")
    report.append("\n".join(f"- {p}" for p in problems) if problems else "None.")
    os.makedirs(f"{repo}/docs/extraction", exist_ok=True)
    with open(f"{repo}/docs/extraction/study-report.md", "w", encoding="utf-8") as f:
        f.write("\n".join(report) + "\n")
    print("\n".join(report))
    if problems:
        sys.exit(1)


if __name__ == "__main__":
    main()
