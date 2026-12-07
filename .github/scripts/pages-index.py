#!/usr/bin/env python3
"""The archive of benchmark runs on the branch gh-pages: index.json and index.html of runs/*.

Run in the root of a checkout of gh-pages, after a new runs/<folder>/ (summary.md, results.json)
was added. Writes index.json (the runs, newest first, for machines: the site krm-demo.org reads
it) and index.html (the same as a page). Python standard library only.
"""
import html
import json
import pathlib

runs = []
for f in sorted(pathlib.Path("runs").glob("*/results.json")):
    d = json.loads(f.read_text(encoding="utf-8"))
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

rows = "\n".join(
    "<tr><td>{w}</td><td>{o:,}</td><td>{n}</td><td>{race}</td><td>{cost}</td>"
    "<td><a href=\"{s}\">summary.md</a> · <a href=\"{j}\">results.json</a>{run}</td></tr>".format(
        w=html.escape(r["writtenAt"] or ""), o=r["loadOrders"] or 0, n=len(r["targets"]),
        race={True: "✅", False: "❌", None: "—"}[r["raceOk"]],
        cost="" if r["estimatedCostUsd"] is None else f"${r['estimatedCostUsd']:.2f}",
        s=html.escape(r["summary"]), j=html.escape(r["results"]),
        run=f" · <a href=\"{html.escape(r['run'])}\">run</a>" if r["run"] else "")
    for r in runs)
pathlib.Path("index.html").write_text(f"""<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><title>ai-benchmarks: runs</title>
<meta name="viewport" content="width=device-width, initial-scale=1">
<style>body{{font:15px/1.5 system-ui,sans-serif;max-width:60rem;margin:2rem auto;padding:0 1rem}}
table{{border-collapse:collapse;width:100%}}td,th{{padding:.3rem .6rem;border-bottom:1px solid #ddd;text-align:left}}</style>
</head><body>
<h1>Что тебе снится, крейсер Аврора? — the runs</h1>
<p>Every run of the workflow <code>aurora-benchmark</code> of
<a href="https://github.com/krm-demo/ai-benchmarks">krm-demo/ai-benchmarks</a>, newest first.
For machines: <a href="index.json">index.json</a>.</p>
<table><tr><th>written at</th><th>orders</th><th>targets</th><th>race</th><th>cost</th><th></th></tr>
{rows}
</table></body></html>
""", encoding="utf-8")
print(f"{len(runs)} runs in the index")
