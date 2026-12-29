#!/usr/bin/env python3
"""The site of ai-benchmarks on the branch gh-pages: https://krm-demo.github.io/ai-benchmarks/

Run in the root of a checkout of gh-pages, after a new runs/<folder>/ (summary.md, results.json)
was added, or with no new run at all to rebuild the pages (the workflow publish-run does both).
Writes, all generated from runs/*/results.json and runs/*/summary.md:
- index.json: the runs, newest first, for machines (the site krm-demo.org reads it);
- index.html: the landing page: what is compared, charts and tables of the latest run,
  links to the articles on krm-demo.org, and the archive of every run;
- runs/<folder>/index.html: summary.md of each run as a page (search engines do not index .md);
- sitemap.xml: every page above, for Google Search Console.
Files that come from the branch main (.github/pages/, e.g. the verification file of Google) are
copied by the workflow, not here. Python standard library only.
"""
import html
import json
import pathlib
import re

SITE = "https://krm-demo.github.io/ai-benchmarks/"
REPO = "https://github.com/krm-demo/ai-benchmarks"
HOME = "https://krm-demo.org/"
ARTICLE_CRUD = {"en": HOME + "crud-benchmark.en.html", "ru": HOME + "crud-benchmark.ru.html"}
ARTICLE_JSON = {"en": HOME + "jackson-vs-jq.en.html", "ru": HOME + "jackson-vs-jq.ru.html"}
PRETTY = {   # how people search for the targets
    "h2": "H2", "embedded-postgres": "PostgreSQL (embedded)", "embedded-dynamodb": "DynamoDB Local",
    "embedded-mongo": "MongoDB (embedded)", "docker-mysql": "MySQL (Docker)",
    "aurora-postgres": "Aurora PostgreSQL", "aurora-mysql": "Aurora MySQL", "dynamodb": "DynamoDB",
    "s3": "S3", "s3-express": "S3 Express One Zone", "mongodb-atlas": "MongoDB Atlas",
    "firestore": "Firestore", "spanner": "Spanner",
}
esc = html.escape


def pretty(name):
    return PRETTY.get(name, name)


# ---------------------------------------------------------------- index.json (unchanged format)

# Earlier runs named one search after a kind of account; the archive says "orders of an account"
# everywhere, so the files of those runs are rewritten here (idempotent).
for f in sorted(pathlib.Path("runs").glob("*/*")):
    if f.suffix in (".md", ".json"):
        text = f.read_text(encoding="utf-8")
        fixed = re.sub(r"orders of an? [A-Z]{2,5} account", "orders of an account", text)
        if fixed != text:
            f.write_text(fixed, encoding="utf-8")

runs, data = [], {}
for f in sorted(pathlib.Path("runs").glob("*/results.json")):
    d = json.loads(f.read_text(encoding="utf-8"))
    data[f.parent.name] = d
    targets = d.get("targets", [])
    races = [t["race"] for t in targets if t.get("race")]
    gh = d.get("github") or {}
    runs.append({
        "folder": f.parent.name,
        "writtenAt": d.get("writtenAt"),
        "benchmark": d.get("benchmark"),
        "format": d.get("format", 1),
        # format 1: loadOrders (one size); format 2: the matrix of tableSizes × threads
        "loadOrders": max(d["tableSizes"]) if d.get("tableSizes") else d.get("loadOrders"),
        "tableSizes": d.get("tableSizes") or [d.get("loadOrders")],
        "threads": d.get("threads"),
        "region": d.get("region"),
        "targets": [t["name"] for t in targets],
        "raceOk": all(r.get("ok") for r in races) if races else None,
        "estimatedCostUsd": d.get("estimatedCostUsd"),
        "run": gh.get("url"),
        "sha": gh.get("sha"),
        "summary": f"runs/{f.parent.name}/summary.md",
        "results": f"runs/{f.parent.name}/results.json",
    })
runs.sort(key=lambda r: r["writtenAt"] or "", reverse=True)
pathlib.Path("index.json").write_text(
    json.dumps({"format": 1, "latest": runs[0]["results"] if runs else None, "runs": runs},
               ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


# ---------------------------------------------------------------- Markdown → HTML (summary.md)

def inline(s):
    s = esc(s, quote=False)
    codes = []

    def keep(m):
        codes.append(f"<code>{m.group(1)}</code>")
        return f"\x00{len(codes) - 1}\x00"
    s = re.sub(r"`([^`]+)`", keep, s)
    s = re.sub(r"\[([^\]]+)\]\(([^)\s]+)\)", lambda m: f'<a href="{m.group(2)}">{m.group(1)}</a>', s)
    s = re.sub(r"\*\*([^*]+)\*\*", r"<strong>\1</strong>", s)
    s = re.sub(r"(?<![\w*])\*([^*\s][^*]*?)\*(?![\w*])", r"<em>\1</em>", s)
    return re.sub(r"\x00(\d+)\x00", lambda m: codes[int(m.group(1))], s)


def cells(line):
    return [c.strip() for c in line.strip().strip("|").split("|")]


def markdown(text):
    out, lines, i = [], text.splitlines(), 0
    while i < len(lines):
        line = lines[i]
        if not line.strip():
            i += 1
        elif line.lstrip().startswith("<"):                     # raw HTML: <details>, <summary>
            out.append(line)
            i += 1
        elif m := re.match(r"^(#{1,6})\s+(.*)$", line):
            n = min(len(m.group(1)) + (1 if len(m.group(1)) == 1 else 0), 6)
            out.append(f"<h{n}>{inline(m.group(2))}</h{n}>")
            i += 1
        elif line.startswith("|") and i + 1 < len(lines) and re.match(r"^\|[\s:|-]+\|$", lines[i + 1].strip()):
            head = cells(line)
            right = [c.endswith(":") for c in cells(lines[i + 1])]
            i += 2
            rows = []
            while i < len(lines) and lines[i].startswith("|"):
                rows.append(cells(lines[i]))
                i += 1

            def td(tag, c, k):
                cls = ' class="num"' if k < len(right) and right[k] else ""
                return f"<{tag}{cls}>{inline(c)}</{tag}>"
            out.append('<div class="scroll"><table><thead><tr>'
                       + "".join(td("th", c, k) for k, c in enumerate(head)) + "</tr></thead><tbody>"
                       + "".join("<tr>" + "".join(td("td", c, k) for k, c in enumerate(r)) + "</tr>"
                                 for r in rows)
                       + "</tbody></table></div>")
        elif m := re.match(r"^([-*]|\d+\.)\s+(.*)$", line):
            ordered = m.group(1)[0].isdigit()
            start = int(m.group(1)[:-1]) if ordered else 1
            items = []
            while i < len(lines) and lines[i].strip():
                if mm := re.match(r"^([-*]|\d+\.)\s+(.*)$", lines[i]):
                    items.append(mm.group(2))
                else:
                    items[-1] += " " + lines[i].strip()
                i += 1
            tag = "ol" if ordered else "ul"
            attr = f' start="{start}"' if ordered and start != 1 else ""
            out.append(f"<{tag}{attr}>" + "".join(f"<li>{inline(x)}</li>" for x in items) + f"</{tag}>")
        else:
            para = []
            while (i < len(lines) and lines[i].strip() and not lines[i].startswith(("|", "#", "<"))
                   and not re.match(r"^([-*]|\d+\.)\s", lines[i])):
                para.append(lines[i].strip())
                i += 1
            out.append(f"<p>{inline(' '.join(para))}</p>")
    return "\n".join(out)


# ---------------------------------------------------------------- the common page frame

CSS = """
:root{--surface:#fff;--text:#191919;--muted:#666;--line:#e3e3e3;--soft:#f6f6f6;--bar:#257de0;--link:#1a64b8;color-scheme:light}
@media (prefers-color-scheme:dark){:root{--surface:#191919;--text:#efefef;--muted:#9c9c9c;--line:#333;--soft:#222;--bar:#338ced;--link:#6aaaf0;color-scheme:dark}}
body{font:16px/1.55 system-ui,-apple-system,"Segoe UI",sans-serif;max-width:72rem;margin:0 auto;padding:1.5rem 1rem 3rem;background:var(--surface);color:var(--text)}
a{color:var(--link)}nav{font-size:.92rem;color:var(--muted);margin-bottom:1rem}
h1{font-size:1.75rem;line-height:1.25;margin:.5rem 0 1rem}h2{margin-top:2.5rem;border-bottom:1px solid var(--line);padding-bottom:.25rem}
h3{margin-top:2rem}.lead{font-size:1.08rem}.muted{color:var(--muted);font-size:.92rem}
.scroll{overflow-x:auto;margin:1rem 0}table{border-collapse:collapse;font-size:.88rem;white-space:nowrap}
th,td{padding:.3rem .55rem;border-bottom:1px solid var(--line);text-align:left;vertical-align:top}
th{background:var(--soft);position:sticky;top:0}td:first-child,th:first-child{position:sticky;left:0;background:var(--surface)}
th:first-child{background:var(--soft)}.num{text-align:right;font-variant-numeric:tabular-nums}
code{font-size:.9em;background:var(--soft);padding:0 .2em;border-radius:3px}
.charts{display:grid;grid-template-columns:repeat(auto-fit,minmax(30rem,1fr));gap:1.5rem}
.cards{display:grid;grid-template-columns:repeat(auto-fit,minmax(22rem,1fr));gap:1rem;margin:1.5rem 0}
.card{border:1px solid var(--line);border-radius:8px;padding:.25rem 1rem}.cardh{font-size:1.1rem;border:0;margin:.75rem 0 .25rem}
h4{margin:1.5rem 0 .5rem}figure{margin:0}figcaption{font-weight:600;margin-bottom:.4rem}figure p{margin:.3rem 0 0}
svg text{fill:var(--text);font-size:12px}svg .bar{fill:var(--bar)}svg .bar:hover{opacity:.8}
details{margin:1.5rem 0}summary{cursor:pointer;font-weight:600}
footer{margin-top:3rem;border-top:1px solid var(--line);padding-top:1rem;color:var(--muted);font-size:.9rem}
"""


def page(path, title, description, body, extra_head=""):
    url = SITE + path
    return f"""<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>{esc(title)}</title>
<meta name="description" content="{esc(description)}">
<link rel="canonical" href="{esc(url)}">
<meta property="og:type" content="website"><meta property="og:title" content="{esc(title)}">
<meta property="og:description" content="{esc(description)}"><meta property="og:url" content="{esc(url)}">
<meta name="twitter:card" content="summary">
{extra_head}<style>{CSS}</style>
</head><body>
{body}
<footer>
<a href="{SITE}">ai-benchmarks</a> · the code and the workflows: <a href="{REPO}">github.com/krm-demo/ai-benchmarks</a>
· the articles: <a href="{HOME}">krm-demo.org</a>
</footer>
</body></html>
"""


# ---------------------------------------------------------------- numbers of a run (format 2)

def largest_cells(t):
    cs = t.get("cells") or []
    if not cs:
        return []
    size = max(c["tableSize"] for c in cs)
    return [c for c in cs if c["tableSize"] == size]


def op_order(d):
    seen = []
    for t in d["targets"]:
        for c in largest_cells(t):
            for o in c["ops"]:
                if o["op"] not in seen:
                    seen.append(o["op"])
    return seen


def latency(t, op):          # p50 at one thread, ms
    for c in largest_cells(t):
        if c["threads"] == 1:
            for o in c["ops"]:
                if o["op"] == op:
                    return o.get("p50")
    return None


def best(t, op):             # (ops/s, threads, speedup) of the best cell
    top = None
    for c in largest_cells(t):
        for o in c["ops"]:
            if o["op"] == op and o.get("opsPerSecond") and (top is None or o["opsPerSecond"] > top[0]):
                top = (o["opsPerSecond"], c["threads"], o.get("speedup"))
    return top


def bars(rows, fmt, unit):
    """A horizontal bar chart, one series: rows of (label, value). Every bar carries its value."""
    rows = [(lab, v) for lab, v in rows if v is not None]
    if not rows:
        return ""
    label_w, plot_w, val_w, band, bar_h = 150, 330, 70, 30, 20
    vmax = max(v for _, v in rows) or 1
    h = band * len(rows) + 6
    w = label_w + plot_w + val_w
    out = [f'<svg viewBox="0 0 {w} {h}" width="100%" role="img" aria-label="{esc(unit)}">']
    for k, (lab, v) in enumerate(rows):
        y = 3 + k * band
        bw = max(plot_w * v / vmax, 2)
        r = min(4, bw / 2)
        x0, y0 = label_w, y + (band - bar_h) / 2
        # square at the baseline, 4px rounded at the data end
        d = (f"M{x0},{y0} h{bw - r:.1f} a{r},{r} 0 0 1 {r},{r} v{bar_h - 2 * r} "
             f"a{r},{r} 0 0 1 {-r},{r} h{-(bw - r):.1f} z")
        out.append(f'<path class="bar" d="{d}"><title>{esc(lab)}: {fmt(v)} {esc(unit)}</title></path>')
        out.append(f'<text x="{label_w - 8}" y="{y + band / 2 + 4}" text-anchor="end">{esc(lab)}</text>')
        out.append(f'<text x="{x0 + bw + 6:.1f}" y="{y + band / 2 + 4}">{fmt(v)}</text>')
    out.append("</svg>")
    return "".join(out)


def num(v, digits=0):
    return "—" if v is None else f"{v:,.{digits}f}"


def landing_results(r, d):
    ts = d["targets"]
    cloud = [t for t in ts if t.get("kind") == "cloud"]
    ops = op_order(d)
    head = "".join(f'<th class="num">{esc(t.get("kind", ""))}: {esc(pretty(t["name"]))}</th>' for t in ts)
    lat_rows = "".join(
        f"<tr><td>{esc(op)}</td>" + "".join(f'<td class="num">{num(latency(t, op), 2)}</td>' for t in ts) + "</tr>"
        for op in ops)

    def thr(t, op):
        b = best(t, op)
        return "—" if b is None else f"{b[0]:,.0f} @{b[1]}" + (f" ({b[2]:.0f}×)" if b[2] else "")
    thr_rows = "".join(
        f"<tr><td>{esc(op)}</td>" + "".join(f'<td class="num">{thr(t, op)}</td>' for t in ts) + "</tr>"
        for op in ops)
    sizes = ", ".join(f"{s:,}" for s in d.get("tableSizes") or [])
    page_link = f"runs/{r['folder']}/"
    charts = []
    for op, what in (("update (version check)", "Update with a version check"), ("load by id", "Load by id")):
        if op in ops:
            charts.append(f"""<figure><figcaption>{what}: median latency at one thread, ms (lower is better)</figcaption>
{bars([(pretty(t["name"]), latency(t, op)) for t in cloud], lambda v: f"{v:,.1f}", "ms")}</figure>""")
    if "load by id" in ops:
        charts.append(f"""<figure><figcaption>Load by id: the most operations per second, 1–256 threads (higher is better)</figcaption>
{bars([(pretty(t["name"]), (best(t, "load by id") or (None,))[0]) for t in cloud], lambda v: f"{v:,.0f}", "ops/s")}</figure>""")
    if "create" in ops:
        charts.append(f"""<figure><figcaption>Create: the most operations per second, 1–256 threads (higher is better)</figcaption>
{bars([(pretty(t["name"]), (best(t, "create") or (None,))[0]) for t in cloud], lambda v: f"{v:,.0f}", "ops/s")}</figure>""")
    race_ok = r["raceOk"]
    cost = d.get("estimatedCostUsd")
    return f"""
<h3 id="latest">Results of the latest run ({esc((r["writtenAt"] or "")[:10])})</h3>
<p>Tables of {sizes} orders, threads {", ".join(map(str, d.get("threads") or []))}, AWS region
{esc(d.get("region") or "")}, the load from a GitHub Actions runner.
The optimistic-lock race (16 threads update one order from the same version):
{"passed on every target ✅" if race_ok else "failed on some target ❌" if race_ok is False else "not run"}.
{"What the run cost by its own estimate: about $" + f"{cost:.2f}." if cost is not None else ""}
Everything else (latency p50/p99 and throughput by threads for each target, the method, the cost by service):
<a href="{page_link}">the full report of this run</a> · raw data: <a href="{esc(r["results"])}">results.json</a>.</p>

<h4>The cloud targets at a glance</h4>
<p class="muted">Cloud numbers include the network round trip from the runner to Northern Virginia, where all these databases stand
(about {num(latency(cloud[0], ops[0]) if cloud and ops else None)} ms here): compare them with each other, not with the local ones. The most threads are not the same for every target
(64 to 256), so the best throughput of a target shows what it gives at its own limit, not which one is faster.</p>
<div class="charts">{"".join(charts)}</div>

<h4>Latency: one thread, median (p50) of one operation, ms</h4>
<p class="muted">Lower is better. — : the target has no such query (DynamoDB has no window functions or
<code>DISTINCT ON</code>; S3 stores and returns objects by key, it has no search).</p>
<div class="scroll"><table><thead><tr><th>operation</th>{head}</tr></thead><tbody>{lat_rows}</tbody></table></div>

<h4>Throughput: the most operations per second, at how many threads (speedup)</h4>
<p class="muted">Higher is better. <em>ops/s @K (S×)</em>: the best number of threads K and the speedup
S = ops/s(K) ÷ ops/s(1). S close to K means the target served the threads in parallel.</p>
<div class="scroll"><table><thead><tr><th>operation</th>{head}</tr></thead><tbody>{thr_rows}</tbody></table></div>
"""


# ---------------------------------------------------------------- runs/<folder>/index.html

for r in runs:
    md = pathlib.Path("runs", r["folder"], "summary.md")
    if not md.exists():
        continue
    day = (r["writtenAt"] or "")[:10]
    names = ", ".join(pretty(n) for n in r["targets"])
    clouds = ", ".join(pretty(t["name"]) for t in data[r["folder"]].get("targets", []) if t.get("kind") == "cloud")
    body = f"""<nav><a href="../../">ai-benchmarks</a> › run of {esc(day)}</nav>
<h1>CRUD benchmark run of {esc(day)}: {r["loadOrders"] or 0:,} orders on {len(r["targets"])} storages</h1>
<p class="lead">Latency and throughput of create, load, update with a version check, search and delete on {esc(names)}.
The story behind the numbers: the article <a href="{ARTICLE_CRUD["en"]}">What does the cruiser Aurora dream of?</a>
(<a href="{ARTICLE_CRUD["ru"]}" hreflang="ru">по-русски</a>) on krm-demo.org.</p>
<p class="muted">Raw data: <a href="results.json">results.json</a> · the same as Markdown: <a href="summary.md">summary.md</a>
{f'· the workflow run: <a href="{esc(r["run"])}">GitHub Actions</a>' if r["run"] else ""}</p>
{markdown(md.read_text(encoding="utf-8"))}
"""
    pathlib.Path("runs", r["folder"], "index.html").write_text(page(
        f"runs/{r['folder']}/",
        f"CRUD benchmark run {day}: {clouds or names} — latency and throughput",
        f"Benchmark run of {day}: CRUD latency (p50, p99) and throughput from 1 to 256 threads on {names}"
        f"{', AWS ' + r['region'] if r['region'] else ''}.",
        body), encoding="utf-8")


# ---------------------------------------------------------------- index.html (the landing page)

latest = next((r for r in runs if data[r["folder"]].get("format", 1) >= 2), None)
rows = "\n".join(
    "<tr><td>{w}</td><td class=\"num\">{o:,}</td><td class=\"num\">{n}</td><td>{race}</td><td class=\"num\">{cost}</td>"
    "<td>{page}<a href=\"{s}\">summary.md</a> · <a href=\"{j}\">results.json</a>{run}</td></tr>".format(
        w=esc(r["writtenAt"] or ""), o=r["loadOrders"] or 0, n=len(r["targets"]),
        race={True: "✅", False: "❌", None: "—"}[r["raceOk"]],
        cost="" if r["estimatedCostUsd"] is None else f"${r['estimatedCostUsd']:.2f}",
        page=f"<a href=\"runs/{esc(r['folder'])}/\">report</a> · " if pathlib.Path("runs", r["folder"], "summary.md").exists() else "",
        s=esc(r["summary"]), j=esc(r["results"]),
        run=f" · <a href=\"{esc(r['run'])}\">run</a>" if r["run"] else "")
    for r in runs)

TITLE = "Open benchmarks: Aurora, DynamoDB, S3, MongoDB Atlas, Firestore, Spanner; Jackson vs jq in GraalVM"
DESCRIPTION = ("Two open benchmarks with code and raw results. Databases: the same CRUD workload and a queue on Aurora "
               "Serverless v2 PostgreSQL and MySQL, DynamoDB, S3, S3 Express One Zone, MongoDB Atlas, Firestore and Spanner, with "
               "p50 latency, throughput from 1 to 256 threads and the cost, run by a GitHub Actions workflow "
               "that creates the cloud databases. JSON: Jackson in a GraalVM native "
               "image and the start-up of one tool on the JVM, native, jq, Go, Node.js and Python.")
dataset = {
    "@context": "https://schema.org", "@type": "Dataset",
    "name": "ai-benchmarks: CRUD on Aurora, DynamoDB, S3, MongoDB Atlas, Firestore and Spanner; Jackson vs jq in GraalVM",
    "description": DESCRIPTION, "url": SITE, "sameAs": REPO,
    "creator": {"@type": "Person", "name": "krm-demo", "url": HOME},
    "keywords": ["benchmark", "Aurora Serverless v2", "PostgreSQL", "MySQL", "DynamoDB", "Amazon S3",
                 "S3 Express One Zone", "MongoDB Atlas", "Firestore", "Spanner", "H2", "latency", "throughput", "optimistic locking",
                 "GitHub Actions", "CloudFormation", "OIDC", "Jackson", "GraalVM native image", "jq", "JSON"],
    "isAccessibleForFree": True,
    "dateModified": runs[0]["writtenAt"] if runs else None,
    "distribution": [{"@type": "DataDownload", "encodingFormat": "application/json", "contentUrl": SITE + r["results"]}
                     for r in runs],
}
body = f"""<nav><a href="{HOME}">krm-demo.org</a> › ai-benchmarks</nav>
<h1>ai-benchmarks: databases in the cloud and JSON in a GraalVM native image</h1>
<p class="lead">Two open benchmarks, each with its code, the GitHub Actions workflows that run it, the raw results,
and an article on <a href="{HOME}">krm-demo.org</a> that tells the story behind the numbers.
How to build and run them yourself: <a href="{REPO}#readme">the README of the repository</a>.</p>
<div class="cards">
<section class="card"><h2 class="cardh"><a href="#crud">CRUD and a queue on thirteen storages: Aurora PostgreSQL and MySQL vs DynamoDB vs S3 vs MongoDB Atlas vs Firestore vs Spanner</a></h2>
<p>Create, load, update with a version check, search, delete and take from a queue on Aurora Serverless v2, DynamoDB, S3,
S3 Express One Zone, MongoDB Atlas, Firestore and Spanner, plus local twins: latency, throughput from 1 to 256 threads, optimistic locking,
a race of pollers and what a run costs. The workflow creates the cloud databases, a MongoDB Atlas cluster and a Spanner instance for a run; the last two are deleted at its end.</p>
<p><a href="#latest">Latest results</a> · <a href="#workflow">the workflow</a> ·
<a href="{ARTICLE_CRUD["en"]}">the article</a> (<a href="{ARTICLE_CRUD["ru"]}" hreflang="ru">ru</a>) ·
<a href="{REPO}/tree/main/aurora-dynamodb-s3">code</a></p></section>
<section class="card"><h2 class="cardh"><a href="#json">JSON: Jackson in a GraalVM native image, and Jackson vs jq, Go, Node.js and Python</a></h2>
<p>Does reflection-based Jackson work in a native image, and what has to be registered? And how fast does one small
JSON-to-table tool start on four JVMs, as a native executable, and in jq, Go, Node.js, Python and th-tool?</p>
<p><a href="{REPO}/releases/latest">Latest results</a> · <a href="{ARTICLE_JSON["en"]}">the article</a>
(<a href="{ARTICLE_JSON["ru"]}" hreflang="ru">ru</a>) · <a href="{REPO}/tree/main/json-benchmark">code</a></p></section>
</div>

<h2 id="crud">CRUD benchmark: Aurora PostgreSQL and MySQL vs DynamoDB vs S3 vs MongoDB Atlas vs Firestore vs Spanner</h2>
<p>The same scenario (create, load by id, update with a version check, five searches, delete, take from a queue)
on thirteen storages: <strong>Aurora Serverless v2 PostgreSQL and MySQL, DynamoDB, S3, S3 Express One Zone and
MongoDB Atlas</strong> in AWS, <strong>Firestore and Spanner</strong> in Google Cloud, and local twins on the runner: H2, embedded PostgreSQL, DynamoDB Local,
embedded MongoDB and MySQL in Docker. It measures the latency of one request, the throughput and the speedup
from 1 to 256 threads, checks the optimistic lock with a race, lets all pollers empty a full table at once
(<code>SELECT … FOR UPDATE SKIP LOCKED</code> and its counterparts), and works out what a run costs.</p>
<p>The story behind the numbers is the article
<a href="{ARTICLE_CRUD["en"]}"><strong>What does the cruiser Aurora dream of? CRUD on thirteen storages, one thread and 256</strong></a>
(<a href="{ARTICLE_CRUD["ru"]}" hreflang="ru">«Что тебе снится, крейсер Аврора?» по-русски</a>). The code and how to run
it yourself: <a href="{REPO}/tree/main/aurora-dynamodb-s3">aurora-dynamodb-s3</a> on GitHub.</p>
<p><a href="#workflow">How the GitHub Actions workflow creates and deletes the cloud databases</a> ·
<a href="#latest">results of the latest run</a> · <a href="#runs">every run</a></p>

<h3 id="workflow">GitHub Actions example: spin up Aurora, DynamoDB, S3, a MongoDB Atlas cluster and Spanner for a benchmark, then tear it all down</h3>
<p>Every number on this page comes from one manually started workflow,
<a href="{REPO}/blob/main/.github/workflows/aurora-benchmark.yml"><code>aurora-benchmark.yml</code></a>.
It is a working example of running integration tests or benchmarks against real managed databases from
GitHub Actions. What is paid by the hour exists for the run alone; only the AWS stack stays until one more workflow deletes it:</p>
<ol>
<li><strong>Signs in to AWS and Google Cloud through GitHub OIDC</strong>: no access keys are stored anywhere. The AWS role
(<a href="{REPO}/blob/main/infra/github-role.yaml">infra/github-role.yaml</a>) trusts only branches of this repository
and may touch only the benchmark's own resources; Google lets in the branch <code>main</code> only
(<a href="{REPO}/blob/main/aurora-dynamodb-s3/infra/google/bootstrap.sh">bootstrap.sh</a>). Before anything that costs money it checks that the
empty Firestore database, which is there all the time, is ready.</li>
<li><strong>Asks MongoDB Atlas for a fresh M10 cluster first</strong> (the Atlas Administration API v2 with a service account,
<a href="{REPO}/blob/main/.github/actions/atlas/action.yml">.github/actions/atlas</a>), because it takes about ten minutes,
and gets everything else ready meanwhile. Clusters left behind by an earlier failed run are deleted on the way.</li>
<li><strong>Brings up the AWS stack with CloudFormation</strong>
(<a href="{REPO}/blob/main/.github/actions/aurora/action.yml">.github/actions/aurora</a>,
<a href="{REPO}/blob/main/aurora-dynamodb-s3/infra/aurora-benchmark.yaml">the template</a>):
Aurora Serverless v2 PostgreSQL and MySQL, a DynamoDB table, an S3 bucket and an S3 Express One Zone directory bucket.
It creates them when missing, updates them when the template changed, and starts stopped clusters.</li>
<li><strong>Opens the database ports for the IP of this runner only</strong>, and does the same in the Atlas access list
with a database user that has a random password and expires by itself after a day. Connection strings reach the
test as masked environment variables.</li>
<li><strong>Creates the smallest Spanner instance last</strong>
(<a href="{REPO}/blob/main/.github/actions/google-cloud/action.yml">.github/actions/google-cloud</a>): it is ready in seconds and paid
while it exists.</li>
<li><strong>Runs the benchmark</strong> (JUnit, the same scenario on every target) and publishes the report on the run's
summary page, as an artifact, and on this site.</li>
<li><strong>Cleans up with <code>if: always()</code></strong>, also after a failure or a cancel: the Spanner instance is deleted, the ports are
closed again, and the Atlas cluster, its user and its access list entry are deleted. Aurora pauses itself after 15 idle minutes, and
the AWS stack costs about $8 a month until <code>aurora.yml</code> (down) deletes it.</li>
</ol>
<p>Separate manual workflows <a href="{REPO}/blob/main/.github/workflows/aurora.yml">aurora.yml</a>
(status, up, start, stop, down), <a href="{REPO}/blob/main/.github/workflows/atlas.yml">atlas.yml</a> (status, down) and
<a href="{REPO}/blob/main/.github/workflows/google-cloud.yml">google-cloud.yml</a> (status, spanner-down, firestore-updates)
manage the same resources without a benchmark. Actions are pinned by commit SHA, and the sign-in token goes only to the job
that needs it.</p>

{landing_results(latest, data[latest["folder"]]) if latest else ""}

<h3 id="runs">Every run of the CRUD benchmark</h3>
<p>Each run of the workflow <code>aurora-benchmark</code>, newest first. For machines: <a href="index.json">index.json</a>.</p>
<div class="scroll"><table><thead><tr><th>written at</th><th class="num">orders</th><th class="num">targets</th><th>race</th><th class="num">cost</th><th></th></tr></thead>
<tbody>{rows}</tbody></table></div>

<h2 id="json">JSON benchmark: Jackson in a GraalVM native image, and Jackson vs jq, Go, Node.js and Python</h2>
<p><strong>Jackson in a native image.</strong> Ordinary reflection-based Jackson works in a GraalVM native image with every
feature tried (records, nested types, builders, polymorphism, <code>TypeReference</code>), as long as every class it binds is
registered for reflection at build time. A missing registration does not fail the build, it fails when the binary runs,
so the tests run as a native binary in CI, both plain Jackson with <code>reflect-config.json</code> and Spring Boot AOT with
<code>@RegisterReflectionForBinding</code>. The checklist and the traps:
<a href="{REPO}/blob/main/json-benchmark/docs/jackson-native-image.md">jackson-native-image.md</a>.</p>
<p><strong>Start-up of one small tool.</strong> <a href="{REPO}/tree/main/json-benchmark/json-table">json-table</a> turns a JSON
array into a table. The same program runs on four JVMs, as a GraalVM native executable, and in jq, Go, Node.js, Python and
a th-tool template, timed with hyperfine on three platforms in a GitHub Actions matrix. Each run publishes its report as a
release <code>json-table-bench-N</code>: <a href="{REPO}/releases/latest"><strong>the latest results</strong></a>.</p>
<p>The article: <a href="{ARTICLE_JSON["en"]}"><strong>How Mr. Jackson beat Ms. jq once he moved to GraalVM (and then Go showed up)</strong></a>
(<a href="{ARTICLE_JSON["ru"]}" hreflang="ru">«Как мистер Джексон навалял мисс jq» по-русски</a>).</p>
"""
ld = json.dumps(dataset, ensure_ascii=False).replace("</", "<\\/")
pathlib.Path("index.html").write_text(page(
    "", TITLE, DESCRIPTION, body,
    extra_head=f'<script type="application/ld+json">{ld}</script>\n'), encoding="utf-8")


# ---------------------------------------------------------------- sitemap.xml

urls = [(SITE, runs[0]["writtenAt"] if runs else None)] + [
    (f"{SITE}runs/{r['folder']}/", r["writtenAt"])
    for r in runs if pathlib.Path("runs", r["folder"], "index.html").exists()]
pathlib.Path("sitemap.xml").write_text(
    '<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n'
    + "".join(f"  <url><loc>{esc(u)}</loc>" + (f"<lastmod>{esc(w[:10])}</lastmod>" if w else "") + "</url>\n"
              for u, w in urls)
    + "</urlset>\n", encoding="utf-8")

print(f"{len(runs)} runs in the index, {len(urls)} pages in the sitemap")
