#!/usr/bin/env python3
"""Writes THIRD-PARTY-NOTICES.txt and the component list in LICENSE.txt.

Runs automatically in every Linux build (root task :thirdPartyNotices). By hand, from the repo root:

    export JAVA_HOME=/usr/lib/jvm/java-17-openjdk
    ./gradlew -q :app:bundledModules :androidApp:bundledModules
    python3 packaging/licenses/generate.py

Inputs: the module lists from the Gradle tasks above, the POM files in the Gradle cache (name and licence), the
third_party_licenses of the Google Play services AARs, and the licence texts in packaging/licenses/texts (copied once from
the bundled jars, the JDK, Arch Linux's /usr/share/licenses and the projects' repositories; see texts/QUELLEN.txt).
"""
import glob
import json
import os
import re
import xml.etree.ElementTree as ET
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
TEXTS = os.path.join(ROOT, "packaging/licenses/texts")
CACHE = os.path.expanduser("~/.gradle/caches/modules-2/files-2.1")
MARK = "Vollständige Liste der gebündelten Komponenten"

APACHE, MIT = "Apache-2.0", "MIT"
# Normalised licence names (POM spelling -> SPDX id).
LICENCES = {
    "the apache software license, version 2.0": APACHE, "the apache license, version 2.0": APACHE, "apache-2.0": APACHE,
    "apache license, version 2.0": APACHE, "mit": MIT, "mit license": MIT, "bouncy castle licence": "MIT (Bouncy Castle Licence)",
    "android software development kit license": "Android Software Development Kit License",
}
# Modules whose POM names no licence; the licence is the project's published one.
GROUP_LICENCE = {"androidx.": APACHE, "org.jetbrains:annotations": APACHE, "org.jspecify:": APACHE,
                 "com.google.guava:listenablefuture": APACHE, "com.google.android.gms:": "Android Software Development Kit License"}
# Dual licences: the one DayWork uses comes first.
DUAL = {"net.java.dev.jna:": "Apache-2.0 (gewählt; alternativ LGPL-2.1-or-later)"}


def version():
    toml = open(os.path.join(ROOT, "gradle/libs.versions.toml"), encoding="utf-8").read()
    return re.search(r'^daywork\s*=\s*"([^"]+)"', toml, re.M).group(1)


def modules(path):
    with open(os.path.join(ROOT, path), encoding="utf-8") as f:
        return [l.strip() for l in f if l.strip()]


def pom(g, a, v):
    hits = glob.glob(f"{CACHE}/{g}/{a}/{v}/*/{a}-{v}.pom")
    return hits[0] if hits else None


def tag(el):
    return el.tag.split("}", 1)[-1]


def pom_info(g, a, v, depth=0):
    p = pom(g, a, v)
    if not p:
        return {}
    info = {}
    for el in ET.parse(p).getroot():
        t = tag(el)
        if t == "name" and el.text and "${" not in el.text:
            info["name"] = el.text.strip()
        elif t == "licenses":
            info["licences"] = [next((x.text.strip() for x in l if tag(x) == "name" and x.text), "") for l in el]
        elif t == "parent" and depth < 5:
            parent = {tag(x): (x.text or "").strip() for x in el}
            info["parent"] = (parent.get("groupId"), parent.get("artifactId"), parent.get("version"))
    if not info.get("licences") and info.get("parent"):
        info["licences"] = pom_info(*info["parent"], depth + 1).get("licences")
    return info


def licence(module, found):
    for prefix, lic in DUAL.items():
        if module.startswith(prefix):
            return lic
    names = [LICENCES.get(n.lower(), n) for n in (found or []) if n]
    if names:
        return " / ".join(dict.fromkeys(names))
    for prefix, lic in GROUP_LICENCE.items():
        if module.startswith(prefix):
            return lic
    # Gradle may hold only the jar and no POM (cache cleanup); then the licence from the last generated list counts.
    known = KNOWN.get(module.rsplit(":", 1)[0])
    if known:
        return known
    raise SystemExit(f"no licence known for {module}: add it to GROUP_LICENCE")


def known_licences():
    """group:module -> licence from the overview in the committed THIRD-PARTY-NOTICES.txt."""
    try:
        with open(os.path.join(ROOT, "THIRD-PARTY-NOTICES.txt"), encoding="utf-8") as f:
            body = f.read().split("Teil 2: Lizenztexte", 1)[0]
    except OSError:
        return {}
    return {m.group(1).rsplit(":", 1)[0]: m.group(2).strip()
            for m in re.finditer(r"^  ([\w.\-]+:[\w.\-]+:[^\s]+)\s{2,}(.+)$", body, re.M)}


KNOWN = known_licences()


def rows(mods):
    out = []
    for m in mods:
        g, a, v = m.split(":")
        info = pom_info(g, a, v)
        out.append((m, info.get("name") or a, licence(m, info.get("licences"))))
    return out


def runtime_release(path):
    try:
        with open(path, encoding="utf-8") as f:
            return dict(re.findall(r'^(\w+)="([^"]*)"', f.read(), re.M))
    except OSError:
        return {}


def windows_runtime():
    """The Temurin JDK that bereitstellen.sh puts on the Windows build drive (its file name carries the version)."""
    with open(os.path.join(ROOT, "packaging/windows/bereitstellen.sh"), encoding="utf-8") as f:
        m = re.search(r"OpenJDK17U-jdk_x64_windows_hotspot_([\d.]+)_(\d+)\.zip", f.read())
    return {"IMPLEMENTOR": "Eclipse Adoptium", "IMPLEMENTOR_VERSION": f"Temurin-{m.group(1)}+{m.group(2)}"}


def text(name):
    with open(os.path.join(TEXTS, name), encoding="utf-8") as f:
        body = f.read().strip("\n")
    if name.endswith(".md"):  # plain text: no HTML tags, no Markdown heading marks (they would look like our own sections)
        body = re.sub(r"</?pre>\n?", "", body)
        body = re.sub(r"^#+\s*", "", body, flags=re.M)
    return body


def apache_pattern():
    """The Apache 2.0 terms, whitespace-tolerant, to replace repeated copies by a reference to Teil 2."""
    body = text("Apache-2.0.txt")
    core = body[body.index("TERMS AND CONDITIONS"):body.index("END OF TERMS AND CONDITIONS") + len("END OF TERMS AND CONDITIONS")]
    return re.compile(r"\s+".join(re.escape(w) for w in core.split()))


SKIA = [  # Inside Skiko's native library (libskiko-*.so / skiko-windows-x64.dll, icudtl.dat on Windows); versions from the binary.
    ("Skia", "", "BSD-3-Clause", "Skia-BSD-3-Clause.txt"),
    ("HarfBuzz", "", "MIT (Old MIT)", "HarfBuzz.txt"),
    ("FreeType", "", "FreeType License (FTL)", "FreeType-FTL.txt"),
    ("ICU (International Components for Unicode)", "74", "Unicode License V3 (ICU)", "ICU-Unicode.txt"),
    ("libpng", "1.6.56", "libpng License", "libpng.txt"),
    ("libjpeg-turbo", "3.1.0", "IJG / BSD-3-Clause / zlib", "libjpeg-turbo.md"),
    ("libwebp", "", "BSD-3-Clause", "libwebp.txt"),
    ("Expat", "2.7.4", "MIT", "Expat.txt"),
    ("zlib (Chromium)", "1.3.0.1", "zlib", "zlib.md"),
    ("Adobe DNG SDK", "", "Adobe DNG SDK License", "Adobe-DNG-SDK.txt"),
    ("piex", "", APACHE, None),
    ("Wuffs", "", "Apache-2.0 (gewählt; alternativ MIT)", None),
]
FONTS = [("Inter", "OFL-1.1", "Inter-OFL.txt"), ("Noto Serif Display", "OFL-1.1", "NotoSerifDisplay-OFL.txt")]


def table(entries, indent="  "):
    width = max(len(e[0]) for e in entries)
    return "\n".join(f"{indent}{e[0].ljust(width)}  {e[1]}" for e in entries)


def overview(desk, andr, linux_rt, win_rt):
    skiko = next(m for m, _, _ in desk if ":skiko-awt-runtime-linux-x64:" in m).split(":")[2]
    desk = desk + [(f"org.jetbrains.skiko:skiko-awt-runtime-windows-x64:{skiko}", "Skiko JVM Runtime for Windows X64", APACHE)]
    desk.sort()
    lin = f"OpenJDK {linux_rt.get('JAVA_RUNTIME_VERSION') or linux_rt.get('JAVA_VERSION', '17')}"
    win = f"{win_rt.get('IMPLEMENTOR', 'Eclipse Adoptium')} {win_rt.get('IMPLEMENTOR_VERSION', 'Temurin 17')}"
    parts = [
        f"{MARK} (DayWork {version()})",
        "=" * 60,
        "",
        "Format: Gruppe:Modul:Version – Lizenz. Eigene Module (DayWork core, app) gehören nicht dazu.",
        "",
        "A. Windows und Linux",
        "--------------------",
        "",
        "Java-Laufzeit (eingeschränkt per jlink, Lizenztexte in runtime/legal bzw. lib/runtime/legal):",
        f"  Windows: {win} (OpenJDK) – GPL-2.0 mit Classpath Exception",
        f"  Linux:   {lin} (Build von Arch Linux) – GPL-2.0 mit Classpath Exception",
        "  Darin enthaltene Fremdbestandteile (u. a. ICU, CLDR, zlib, Unicode-Daten) sind in runtime/legal einzeln aufgeführt.",
        "  Nur Windows: Microsoft Visual C++ Runtime und Universal C Runtime (vcruntime140, msvcp140, ucrtbase, api-ms-win-*),",
        "  Teil von Eclipse Temurin, weitergegeben nach den Microsoft-Lizenzbedingungen für verteilbaren Code.",
        "",
        "Bibliotheken:",
        table([(m, lic) for m, _, lic in desk]),
        "",
        f"In der Grafikbibliothek Skiko {skiko} (nativer Teil, Skia) enthalten:",
        table([(n + (f" {v}" if v else ""), lic) for n, v, lic, _ in SKIA]),
        "",
        "B. Android",
        "----------",
        "",
        "Bibliotheken:",
        table([(m, lic) for m, _, lic in andr]),
        "",
        "Die Google-Play-Dienste (com.google.android.gms) bringen eigene Fremdbestandteile mit; ihre Hinweise stehen in",
        "THIRD-PARTY-NOTICES.txt, Teil 3.",
        "",
        "C. Alle Plattformen",
        "-------------------",
        "",
        "Schriften:",
        table([(n, lic) for n, lic, _ in FONTS]),
        "",
        "Dienste mit eigenen Bedingungen (nur wenn in den Einstellungen als Sync-Ziel gewählt):",
        "  Google Drive (Drive API, Berechtigung drive.file) und „Mit Google anmelden“:",
        "    Google APIs Terms of Service (https://developers.google.com/terms), Google-Nutzungsbedingungen und",
        "    Datenschutzerklärung (https://policies.google.com). DayWork sieht in Google Drive nur die eigenen Dateien.",
        "  Nextcloud/WebDAV und SMB-Netzfreigaben: Server, die Sie selbst betreiben oder wählen; es gelten deren Bedingungen.",
    ]
    return "\n".join(parts)


def gms_notices(andr):
    """Union of the third_party_licenses of the Play services AARs in the APK."""
    found = {}
    for m, _, _ in andr:
        g, a, v = m.split(":")
        if g != "com.google.android.gms":
            continue
        aar = glob.glob(f"{CACHE}/{g}/{a}/{v}/*/{a}-{v}.aar")
        if not aar:
            raise SystemExit(f"missing {m} in the Gradle cache")
        with zipfile.ZipFile(aar[0]) as z:
            if "third_party_licenses.json" not in z.namelist():
                continue
            index = json.loads(z.read("third_party_licenses.json"))
            body = z.read("third_party_licenses.txt")
            for name, pos in index.items():
                found.setdefault(name, body[pos["start"]:pos["start"] + pos["length"]].decode("utf-8").strip())
    apache = apache_pattern()
    ref = "[Apache License 2.0, Bedingungen siehe Teil 2]"
    return "\n\n".join(f"--- {name} ---\n{apache.sub(ref, found[name])}" for name in sorted(found, key=str.lower))


def main():
    desk = rows(modules("app/build/licenses/desktop-modules.txt"))
    andr = rows(modules("androidApp/build/licenses/android-modules.txt"))
    linux_rt = runtime_release(os.path.join(ROOT, "app/build/compose/binaries/main/app/DayWork/lib/runtime/release")) \
        or runtime_release("/usr/lib/jvm/java-17-openjdk/release")
    win_rt = windows_runtime()
    over = overview(desk, andr, linux_rt, win_rt)

    texts = [
        ("Apache License 2.0", "für alle oben mit Apache-2.0 genannten Komponenten, auch piex und Wuffs", "Apache-2.0.txt"),
        ("GNU General Public License 2.0 mit Classpath Exception", "Java-Laufzeit (OpenJDK)", "OpenJDK-GPL-2.0-with-Classpath-Exception.txt"),
        ("GNU Lesser General Public License 2.1", "JNA (wahlweise statt Apache-2.0)", "LGPL-2.1.txt"),
        ("JNA – Lizenzhinweis", "net.java.dev.jna", "JNA.txt"),
        ("MIT License – SLF4J", "org.slf4j:slf4j-api", "SLF4J-MIT.txt"),
        ("MIT License – dbus-java", "com.github.hypfvieh:dbus-java-*", "dbus-java-MIT.txt"),
        ("MIT License – MBassador", "net.engio:mbassador", "mbassador-MIT.txt"),
        ("Bouncy Castle Licence (MIT)", "org.bouncycastle:bcprov-jdk18on", "BouncyCastle.md"),
    ] + [(f"{n} – {lic}", "Skiko/Skia", f) for n, _, lic, f in SKIA if f] + [
        ("libjpeg-turbo – IJG README", "Skiko/Skia", "libjpeg-turbo-README.ijg"),
    ] + [(f"{n} – SIL Open Font License 1.1", "Schrift", f) for n, _, f in FONTS]

    out = [
        f"DayWork {version()} – Hinweise zu Drittanbieter-Komponenten",
        "=" * 60,
        "",
        "DayWork bündelt eine Java-Laufzeit (nur Windows und Linux) und Bibliotheken Dritter. Diese behalten ihre eigenen",
        "Lizenzen; das Copyright der jeweiligen Urheber bleibt unangetastet. Die Lizenz von DayWork selbst steht in LICENSE.txt.",
        "",
        "Teil 1: Übersicht",
        "",
        over,
        "",
        "",
        "Teil 2: Lizenztexte",
        "=" * 60,
    ]
    for title, scope, f in texts:
        out += ["", "", f"### {title}", f"(gilt für: {scope})", "", text(f)]
    out += ["", "", "Teil 3: Hinweise der Google-Play-Dienste (Android)", "=" * 60, "",
            "Aus den third_party_licenses der eingebauten Play-Dienste-Pakete (Android Software Development Kit License,",
            "https://developer.android.com/studio/terms).", "", gms_notices(andr), ""]
    with open(os.path.join(ROOT, "THIRD-PARTY-NOTICES.txt"), "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(out))

    lic_path = os.path.join(ROOT, "LICENSE.txt")
    with open(lic_path, encoding="utf-8") as f:
        lic = f.read()
    head = lic.split(f"\n\n{MARK}", 1)[0].rstrip("\n")
    with open(lic_path, "w", encoding="utf-8", newline="\n") as f:
        f.write(f"{head}\n\n{over}\n")
    print(f"desktop {len(desk)}, android {len(andr)} modules; wrote THIRD-PARTY-NOTICES.txt and LICENSE.txt")


if __name__ == "__main__":
    main()
