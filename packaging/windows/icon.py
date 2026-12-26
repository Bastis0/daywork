#!/usr/bin/env python3
"""daywork.ico from the app's own drawing (goldTrayIcon), each size drawn for itself.

  mkdir /tmp/icons && DAYWORK_ICONS=/tmp/icons ./gradlew :app:jvmTest --tests '*TrayLogicTest.writeIcons' --rerun
  packaging/windows/icon.py /tmp/icons
"""
import pathlib, struct, sys

src = pathlib.Path(sys.argv[1])
sizes = [16, 20, 24, 32, 40, 48, 64, 256]
pngs = [(src / f"{s}.png").read_bytes() for s in sizes]
out = struct.pack("<HHH", 0, 1, len(sizes))
offset = 6 + 16 * len(sizes)
for s, p in zip(sizes, pngs):
    out += struct.pack("<BBBBHHII", s % 256, s % 256, 0, 0, 1, 32, len(p), offset)
    offset += len(p)
(pathlib.Path(__file__).parent / "daywork.ico").write_bytes(out + b"".join(pngs))
