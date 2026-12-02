"""
Shared helpers for the development-time PDF extractors.

These scripts are NOT part of the Android app. They were used once, during
development, to convert the supplied PDFs into the app's JSON import format
(see docs/JSON_IMPORT_FORMAT.md). They read every text span together with its
font, size, colour and position, because in both PDFs the typography is what
distinguishes verse text from headings, footnotes, cross-references and other
editorial material.

Requires PyMuPDF:  pip install pymupdf
"""
from __future__ import annotations

import re
import unicodedata
from dataclasses import dataclass, field

import pymupdf


@dataclass
class Span:
    page: int          # 1-based PDF page index
    text: str
    font: str
    size: float
    color: int
    x0: float
    y0: float
    x1: float
    y1: float
    base: float        # baseline y
    kind: str = ""     # assigned by an extractor-specific classifier

    @property
    def style(self) -> str:
        if "Bold" in self.font:
            return "Bold"
        if "Italic" in self.font:
            return "Italic"
        return "Regular"


@dataclass
class Line:
    page: int
    spans: list[Span] = field(default_factory=list)

    @property
    def text(self) -> str:
        return "".join(s.text for s in self.spans)

    @property
    def x0(self) -> float:
        return min(s.x0 for s in self.spans)

    @property
    def x1(self) -> float:
        return max(s.x1 for s in self.spans)

    @property
    def y0(self) -> float:
        return min(s.y0 for s in self.spans)

    @property
    def base(self) -> float:
        return self.spans[0].base


def load_spans(path: str, first_page: int = 1, last_page: int | None = None) -> list[list[Span]]:
    """Return non-blank spans per page (index 0 = first_page)."""
    doc = pymupdf.open(path)
    last_page = last_page or len(doc)
    pages: list[list[Span]] = []
    for pno in range(first_page - 1, last_page):
        page_spans: list[Span] = []
        for block in doc[pno].get_text("dict")["blocks"]:
            if block.get("type") != 0:
                continue
            for line in block["lines"]:
                for s in line["spans"]:
                    if not s["text"].strip():
                        continue
                    x0, y0, x1, y1 = s["bbox"]
                    page_spans.append(Span(
                        page=pno + 1, text=s["text"], font=s["font"],
                        size=round(s["size"], 2), color=s["color"],
                        x0=x0, y0=y0, x1=x1, y1=y1, base=s["origin"][1],
                    ))
        pages.append(page_spans)
    return pages


def group_lines(spans: list[Span], tolerance: float = 1.5) -> list[Line]:
    """Group spans into visual lines by baseline, in top-to-bottom reading order.

    The PDF content stream is not always in reading order (for example a
    footnote can be drawn before a chapter summary that sits above it), so
    lines are re-ordered by position.
    """
    lines: list[Line] = []
    for s in sorted(spans, key=lambda sp: (round(sp.base, 1), sp.x0)):
        if lines and lines[-1].page == s.page and abs(lines[-1].base - s.base) <= tolerance:
            lines[-1].spans.append(s)
        else:
            lines.append(Line(page=s.page, spans=[s]))
    for ln in lines:
        ln.spans.sort(key=lambda sp: sp.x0)
    return lines


_WS = re.compile(r"\s+")


def clean(text: str) -> str:
    """Collapse whitespace only. Spelling, punctuation and wording are untouched."""
    return _WS.sub(" ", text).strip()


def join_lines(parts: list[str]) -> str:
    """Join wrapped lines of prose with single spaces.

    Both supplied PDFs were checked: no verse line ends in a hyphen or dash,
    so no de-hyphenation is needed or attempted.
    """
    return clean(" ".join(p.strip() for p in parts if p.strip()))


def is_greek(text: str) -> bool:
    letters = [c for c in text if c.isalpha()]
    if not letters:
        return False
    greek = sum(1 for c in letters if "GREEK" in unicodedata.name(c, ""))
    return greek / len(letters) > 0.6
