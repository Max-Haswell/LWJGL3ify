#!/usr/bin/env python3
"""Check the mod version inside a built LWJGL3ify jar.

Usage: verify_mod_version.py <jar> <expected_version>

The version must be numeric semver (X.Y.Z), equal to the "version" field in mcmod.info,
and present in the jar classes (Tags.VERSION is inlined into its users). The report is printed
to stdout; the exit code is 1 when a check fails.
"""

import pathlib
import re
import sys
import zipfile


def main() -> int:
    jar_path, expected = sys.argv[1], sys.argv[2]
    release_tag = sys.argv[3] if len(sys.argv) > 3 else None
    report = []
    ok = True

    semver = re.fullmatch(r"\d+\.\d+\.\d+", expected) is not None
    report.append(f"expected version: {expected} (numeric semver: {semver})")
    ok = ok and semver

    with zipfile.ZipFile(jar_path) as jar:
        mcmod = jar.read("mcmod.info").decode("utf-8", "replace")
        match = re.search(r'"version"\s*:\s*"([^"]*)"', mcmod)
        mcmod_version = match.group(1) if match else None
        report.append(f"mcmod.info version: {mcmod_version}")
        ok = ok and mcmod_version == expected
        if release_tag:
            tag_shown = f"Release {release_tag}" in mcmod
            report.append(f"mcmod.info description shows '{release_tag}': {tag_shown}")
            ok = ok and tag_shown

        # Tags.VERSION is a compile-time constant: javac inlines it, so the value must appear in the Tags class
        # when that class is shipped, and in the classes that read it (the constant is inlined there).
        tags_name = "me/eigenraven/lwjgl3ify/Tags.class"
        names = jar.namelist()
        if tags_name in names:
            tags_ok = expected.encode() in jar.read(tags_name)
            report.append(f"{tags_name} present, contains {expected}: {tags_ok}")
            ok = ok and tags_ok
        else:
            report.append(f"{tags_name} is not shipped (constant inlined)")

        holders = [n for n in names if n.endswith(".class") and expected.encode() in jar.read(n)]
        report.append(f"classes containing {expected}: {len(holders)}")
        report.extend(f"  {n}" for n in holders[:20])
        ok = ok and len(holders) > 0

    report.append("result: " + ("OK" if ok else "FAILED"))
    text = "\n".join(report)
    print(text)
    pathlib.Path("version-check.txt").write_text(text + "\n", encoding="utf-8")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
