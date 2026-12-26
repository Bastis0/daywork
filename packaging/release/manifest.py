#!/usr/bin/env python3
"""Writes latest.json for the DayWork update check and signs it (Ed25519, openssl).

The app reads exactly this format (core/.../update/UpdateManifest.kt) and checks the signature against
packaging/release/update-public-key.txt. Password of the key: asked by openssl, or DAYWORK_UPDATE_KEY_PASS.
"""
import argparse
import base64
import hashlib
import json
import os
import re
import subprocess
import sys
import tempfile


def file_entry(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return {"name": os.path.basename(path), "size": os.path.getsize(path), "sha256": h.hexdigest()}


def plain(text):
    """The app shows notes as plain text: no Markdown emphasis or code marks, list items as bullets."""
    lines = []
    for line in text.strip().splitlines():
        line = re.sub(r"\*\*(.+?)\*\*", r"\1", line).replace("`", "")
        line = re.sub(r"^\s*[-*] ", "• ", line)
        lines.append(line.rstrip())
    return "\n".join(lines)


def read_notes(path, lang):
    if path and os.path.isfile(path):
        text = plain(open(path, encoding="utf-8").read())
        if text:
            return text
    print(f"Warnung: keine Neuerungen auf {lang} ({path}); die App zeigt dann Deutsch.", file=sys.stderr)
    return None


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--version", required=True)
    p.add_argument("--date", required=True)
    for k in ("linux", "windows", "android"):
        p.add_argument(f"--{k}", required=True)
    for k in ("de", "en", "cs"):
        p.add_argument(f"--notes-{k}")
    p.add_argument("--key", required=True)
    p.add_argument("--out", required=True)
    a = p.parse_args()

    notes = {}
    for lang in ("de", "en", "cs"):
        n = read_notes(getattr(a, f"notes_{lang}"), lang)
        if n:
            notes[lang] = n
    if "de" not in notes:
        sys.exit("Abbruch: deutsche Neuerungen fehlen.")
    manifest = {
        "version": a.version,
        "date": a.date,
        "notes": notes,
        "files": {k: file_entry(getattr(a, k)) for k in ("linux", "windows", "android")},
    }
    os.makedirs(a.out, exist_ok=True)
    out = os.path.join(a.out, "latest.json")
    with open(out, "w", encoding="utf-8", newline="\n") as f:
        f.write(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n")

    passin = ["-passin", "env:DAYWORK_UPDATE_KEY_PASS"] if os.environ.get("DAYWORK_UPDATE_KEY_PASS") else []
    with tempfile.TemporaryDirectory() as tmp:
        sig_raw = os.path.join(tmp, "sig")
        subprocess.run(["openssl", "pkeyutl", "-sign", "-rawin", "-inkey", a.key, *passin, "-in", out, "-out", sig_raw], check=True)
        pub = os.path.join(tmp, "pub.pem")
        subprocess.run(["openssl", "pkey", "-in", a.key, *passin, "-pubout", "-out", pub], check=True)
        subprocess.run(["openssl", "pkeyutl", "-verify", "-rawin", "-pubin", "-inkey", pub, "-in", out, "-sigfile", sig_raw],
                       check=True, stdout=subprocess.DEVNULL)
        with open(sig_raw, "rb") as f:
            sig = base64.b64encode(f.read()).decode()
    with open(out + ".sig", "w", encoding="ascii", newline="\n") as f:
        f.write(sig + "\n")
    print(f"latest.json und latest.json.sig geschrieben ({a.version}), Signatur geprueft.")


if __name__ == "__main__":
    main()
