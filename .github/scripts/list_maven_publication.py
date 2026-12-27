#!/usr/bin/env python3
"""Print the files of the Gradle Maven publication that were just published.

Reads build/publications/maven/module.json (Gradle module metadata) and reports every artifact file with its
classifier, plus whether the POM is present. Output goes to stdout; the caller puts it into the diagnostics report.
Exit code is 0 even when files are missing: this is a report, the publish step itself decides success.
"""

import json
import pathlib
import sys

PUB_DIR = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "build/publications/maven")


def main() -> int:
    if not PUB_DIR.is_dir():
        print(f"publication directory not found: {PUB_DIR}")
        return 0
    print("files: " + ", ".join(sorted(p.name for p in PUB_DIR.iterdir() if p.is_file())))
    pom = PUB_DIR / "pom-default.xml"
    print(f"pom-default.xml present: {pom.is_file()}")
    module = PUB_DIR / "module.json"
    if not module.is_file():
        print("module.json not found: artifact list unavailable")
        return 0
    data = json.loads(module.read_text(encoding="utf-8"))
    seen = []
    for variant in data.get("variants", []):
        for f in variant.get("files", []):
            name = f.get("name", "")
            if name and name not in seen:
                seen.append(name)
    for name in seen:
        print(f"artifact: {name}")
    print(f"dev classifier present: {any(n.endswith('-dev.jar') for n in seen)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
