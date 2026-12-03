"""Writes anki-stock-notetypes.json: the note types a new collection of the official Anki library has
(name, kind, fields, templates, CSS). Usage: python make_stock_notetypes.py > anki-stock-notetypes.json
Run with the Anki package, e.g. `uv run --with anki==26.9.4 python make_stock_notetypes.py`."""
import json, os, sys, tempfile
from anki.collection import Collection
import anki.buildinfo

col = Collection(os.path.join(tempfile.mkdtemp(), "collection.anki2"))
notetypes = []
for nt in col.models.all():
    notetypes.append({
        "name": nt["name"],
        "type": nt["type"],
        "originalStockKind": nt.get("originalStockKind"),
        "fields": [f["name"] for f in nt["flds"]],
        "preventDeletion": [bool(f.get("preventDeletion")) for f in nt["flds"]],
        "templates": [{"name": t["name"], "qfmt": t["qfmt"], "afmt": t["afmt"]} for t in nt["tmpls"]],
        "css": nt["css"],
    })
col.close()
json.dump({"anki": anki.buildinfo.version, "notetypes": notetypes}, sys.stdout, indent=1, ensure_ascii=False)
sys.stdout.write("\n")
