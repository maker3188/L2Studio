# Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
# SPDX-License-Identifier: GPL-3.0-or-later
"""Builds docs/L2Studio-docs-<lang>.html: every docs/<lang>/*.md + the changelog in one offline page (no dependencies).

Supports the Markdown subset the docs use: headings, paragraphs, tables, lists (with [ ] checkboxes),
fenced code, blockquotes, hr, **bold**, `code`, [links](x.md). Links between the documents become in-page anchors.
Run: python docs/build-docs.py
"""
import base64
import html
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DOCS = ROOT / "docs"
LANGS = {
    "en": ("L2 Studio — documentation", "documentation · version", "CHANGELOG.md"),
    "pt-BR": ("L2 Studio — documentação", "documentação · versão", "CHANGELOG.pt-BR.md"),
    "ru": ("L2 Studio — документация", "документация · версия", "CHANGELOG.ru.md"),
}


def doc_id(name: str) -> str:
    return "doc-" + re.sub(r"[^a-z0-9]+", "-", Path(name).name.lower().split(".")[0]).strip("-")


def inline(t: str) -> str:
    t = html.escape(t, quote=False)
    t = re.sub(r"`([^`]+)`", lambda m: "<code>" + m.group(1) + "</code>", t)
    t = re.sub(r"\*\*([^*]+)\*\*", r"<strong>\1</strong>", t)

    def link(m):
        text, href = m.group(1), m.group(2)
        if href.endswith(".md"):
            href = "#" + doc_id(href)
        return '<a href="' + href + '">' + text + "</a>"

    t = re.sub(r"\[([^\]]+)\]\(([^)]+)\)", link, t)
    return t


def convert(md: str, did: str) -> tuple[str, str]:
    lines = md.replace("\r\n", "\n").split("\n")
    out, title, i = [], "", 0
    while i < len(lines):
        ln = lines[i]
        if ln.lstrip().startswith("```"):
            pad = len(ln) - len(ln.lstrip())
            buf = []
            i += 1
            while i < len(lines) and not lines[i].lstrip().startswith("```"):
                buf.append(html.escape(lines[i][pad:] if lines[i][:pad].isspace() else lines[i]))
                i += 1
            out.append("<pre>" + "\n".join(buf) + "</pre>")
            i += 1
            continue
        m = re.match(r"^(#{1,4})\s+(.*)", ln)
        if m:
            lvl = len(m.group(1))
            text = m.group(2)
            if lvl == 1 and not title:
                title = text
                out.append('<h1 id="' + did + '">' + inline(text) + "</h1>")
            else:
                out.append("<h%d>%s</h%d>" % (lvl, inline(text), lvl))
            i += 1
            continue
        if re.match(r"^\s*---+\s*$", ln):
            out.append("<hr>")
            i += 1
            continue
        if ln.startswith("|"):
            rows = []
            while i < len(lines) and lines[i].startswith("|"):
                rows.append(lines[i])
                i += 1
            cells = [[c.strip() for c in r.strip().strip("|").split("|")] for r in rows]
            body = [c for c in cells[2:]] if len(cells) > 1 and re.match(r"^[\s:|-]+$", rows[1]) else cells[1:]
            h = "".join("<th>" + inline(c) + "</th>" for c in cells[0])
            b = "".join("<tr>" + "".join("<td>" + inline(c) + "</td>" for c in r) + "</tr>" for r in body)
            out.append('<div class="tw"><table><thead><tr>' + h + "</tr></thead><tbody>" + b + "</tbody></table></div>")
            continue
        if ln.startswith(">"):
            buf = []
            while i < len(lines) and lines[i].startswith(">"):
                buf.append(lines[i][1:].strip())
                i += 1
            out.append("<blockquote>" + inline(" ".join(buf)) + "</blockquote>")
            continue
        lm = re.match(r"^(\s*)([-*]|\d+\.)\s+(.*)", ln)
        if lm:
            ordered = lm.group(2)[0].isdigit()
            start = int(lm.group(2)[:-1]) if ordered else 1
            items = []
            while i < len(lines):
                m2 = re.match(r"^(\s*)([-*]|\d+\.)\s+(.*)", lines[i])
                if m2:
                    items.append([len(m2.group(1)), m2.group(3)])
                elif lines[i].startswith("  ") and lines[i].strip() and items:
                    items[-1][1] += " " + lines[i].strip()
                else:
                    break
                i += 1
            html_items = []
            for ind, txt in items:
                cb = re.match(r"^\[( |x)\]\s+(.*)", txt)
                if cb:
                    txt = ('<span class="cb">' + ("&#9745;" if cb.group(1) == "x" else "&#9744;") + "</span> ") + inline(cb.group(2))
                else:
                    txt = inline(txt)
                cls = ("sub " if ind >= 2 else "") + ("check" if cb else "")
                html_items.append('<li class="%s">%s</li>' % (cls.strip(), txt))
            tag = "ol" if ordered else "ul"
            attr = ' start="%d"' % start if ordered and start != 1 else ""
            out.append("<%s%s>%s</%s>" % (tag, attr, "".join(html_items), tag))
            continue
        if ln.strip() == "":
            i += 1
            continue
        buf = []
        while i < len(lines) and lines[i].strip() and not re.match(r"^(#|\||>|\s*```|\s*([-*]|\d+\.)\s)", lines[i]):
            buf.append(lines[i].strip())
            i += 1
        out.append("<p>" + inline(" ".join(buf)) + "</p>")
    return title, "\n".join(out)


def main():
    icon = ROOT / "assets" / "l2studio-256.png"
    icon_uri = "data:image/png;base64," + base64.b64encode(icon.read_bytes()).decode() if icon.exists() else ""
    ver = re.search(r'VERSION = "([^"]+)"', (ROOT / "backend/src/l2studio/Main.java").read_text(encoding="utf-8")).group(1)
    for lang in LANGS:
        build(lang, icon_uri, ver)


def build(lang, icon_uri, ver):
    page_title, subtitle, changelog = LANGS[lang]
    sections, toc = [], []
    for p in sorted((DOCS / lang).glob("*.md")) + [ROOT / changelog]:
        did = doc_id(p.name)
        title, body = convert(p.read_text(encoding="utf-8"), did)
        short = re.sub(r"^L2 Studio:\s*", "", title)
        short = short[:1].upper() + short[1:]
        toc.append('<a href="#' + did + '">' + html.escape(short) + "</a>")
        sections.append('<section class="doc">' + body + "</section>")
    page = TEMPLATE.replace("{{LANG}}", lang).replace("{{TITLE}}", page_title).replace("{{SUB}}", subtitle + " " + ver).replace("{{ICON}}", icon_uri).replace("{{TOC}}", "\n".join(toc)).replace("{{BODY}}", "\n".join(sections))
    target = DOCS / ("L2Studio-docs-" + lang + ".html")
    target.write_text(page, encoding="utf-8")
    print("written", target, len(page) // 1024, "KB")


TEMPLATE = """<!DOCTYPE html>
<html lang="{{LANG}}"><head><meta charset="utf-8">
<title>{{TITLE}}</title>
<meta name="author" content="MakerKlaus">
<meta name="viewport" content="width=device-width, initial-scale=1">
<link rel="icon" href="{{ICON}}">
<style>
:root{--bg:#121216;--panel:#1a1a20;--line:#2c2c35;--ink:#e6e3dc;--mute:#9a968c;--gold:#d9b26a;--gold2:#f0d49a}
*{box-sizing:border-box}
html{scroll-behavior:smooth}
body{margin:0;background:var(--bg);color:var(--ink);font:15px/1.6 "Segoe UI",system-ui,sans-serif}
aside{position:fixed;top:0;left:0;bottom:0;width:270px;background:var(--panel);border-right:1px solid var(--line);padding:22px 16px;overflow-y:auto}
aside .brand{display:flex;align-items:center;gap:10px;margin-bottom:18px}
aside .brand img{width:40px;height:40px;border-radius:8px}
aside .brand b{color:var(--gold);font-size:18px;letter-spacing:.5px}
aside .brand span{display:block;color:var(--mute);font-size:12px}
aside a{display:block;color:var(--ink);text-decoration:none;padding:6px 10px;border-radius:6px;font-size:13.5px}
aside a:hover{background:#25252d;color:var(--gold2)}
main{margin-left:270px;padding:28px 48px 80px;max-width:1180px}
.doc{border-bottom:1px solid var(--line);padding-bottom:36px;margin-bottom:36px}
h1{color:var(--gold);font-size:28px;margin:8px 0 16px;scroll-margin-top:16px}
h2{color:var(--gold2);font-size:20px;margin:30px 0 10px;border-bottom:1px solid var(--line);padding-bottom:6px}
h3{font-size:16.5px;margin:22px 0 8px}
h4{font-size:15px;margin:18px 0 6px;color:var(--mute)}
a{color:var(--gold2)}
code{background:#24242c;border:1px solid var(--line);border-radius:4px;padding:1px 5px;font:13px Consolas,monospace;color:#e9d8b0}
pre{background:#0d0d10;border:1px solid var(--line);border-radius:8px;padding:14px 16px;overflow-x:auto;font:13px/1.5 Consolas,monospace;color:#cfe3cf}
.tw{overflow-x:auto;margin:10px 0 16px}
table{border-collapse:collapse;width:100%;font-size:14px}
th{background:#22222a;color:var(--gold2);text-align:left;font-weight:600}
th,td{border:1px solid var(--line);padding:7px 10px;vertical-align:top}
tr:nth-child(even) td{background:#16161b}
blockquote{margin:14px 0;padding:10px 16px;border-left:3px solid var(--gold);background:#1d1b16;color:#e8dcc0;border-radius:0 8px 8px 0}
ul,ol{padding-left:24px}
li{margin:3px 0}
li.sub{margin-left:22px;list-style:circle}
.cb{color:var(--gold)}
li.check{list-style:none;margin-left:-20px}
hr{border:0;border-top:1px solid var(--line);margin:24px 0}
strong{color:#fff}
@media print{aside{display:none}main{margin:0;max-width:none}body{background:#fff;color:#111}h1,h2{color:#6b4e12}th{background:#eee;color:#111}tr:nth-child(even) td{background:#fafafa}code,pre{background:#f4f4f4;color:#111}blockquote{background:#faf5e8;color:#111}.doc{page-break-after:always}strong{color:#000}}
@media (max-width:900px){aside{position:static;width:auto}main{margin:0;padding:20px}}
</style></head>
<body>
<aside>
<div class="brand"><img src="{{ICON}}" alt=""><div><b>L2 Studio</b><span>{{SUB}}</span></div></div>
{{TOC}}
</aside>
<main>
{{BODY}}
<p style="color:var(--mute);font-size:13px">L2 Studio · Copyright © 2026 MakerKlaus &lt;MakerKlausDev@proton.me&gt; · GPL-3.0-or-later</p>
</main>
</body></html>
"""

if __name__ == "__main__":
    main()
