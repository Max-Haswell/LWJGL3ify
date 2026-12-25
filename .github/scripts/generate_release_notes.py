#!/usr/bin/env python3
"""Generate Russian release notes in Markdown table format for LWJGL3ify GitHub Releases."""

import subprocess
import sys


def git_out(args):
    return subprocess.check_output(["git"] + args, text=True, stderr=subprocess.DEVNULL).strip()


def rev_exists(ref):
    return (
        subprocess.run(
            ["git", "rev-parse", "-q", "--verify", ref],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        ).returncode
        == 0
    )


def collect_commits(release_tag, prev_tag, base_ref):
    raw_commits = []
    if prev_tag and prev_tag != release_tag and rev_exists(prev_tag):
        out = git_out(["log", "--no-merges", "--reverse", "--format=%H\t%h\t%s", f"{prev_tag}..HEAD"])
        if out:
            raw_commits = [line.split("\t", 2) for line in out.splitlines() if line.strip()]
    elif base_ref and rev_exists(base_ref):
        out = git_out(["log", "--no-merges", "--reverse", "--format=%H\t%h\t%s", f"{base_ref}..HEAD"])
        if out:
            raw_commits = [line.split("\t", 2) for line in out.splitlines() if line.strip()]

    if not raw_commits:
        out = git_out(["log", "-1", "--format=%H\t%h\t%s", "HEAD"])
        if out:
            raw_commits = [line.split("\t", 2) for line in out.splitlines() if line.strip()]

    seen = set()
    commits = []
    for item in raw_commits:
        if len(item) != 3:
            continue
        full_sha, short_sha, subject = item
        if full_sha in seen:
            continue
        seen.add(full_sha)
        subject = subject.replace("|", "\\|").strip() or short_sha
        commits.append((full_sha, short_sha, subject))
    return commits


def build_notes(release_tag, commits, repo, custom_install_lines=None):
    lines = [
        "## Внесённые изменения",
        "",
        "| # | Описание изменения | Коммит |",
        "| --- | --- | --- |",
    ]
    for idx, (full_sha, short_sha, subject) in enumerate(commits, 1):
        url = f"https://github.com/{repo}/commit/{full_sha}"
        lines.append(f"| {idx} | {subject} | [`{short_sha}`]({url}) |")

    lines += ["", "## Установка", ""]
    if custom_install_lines:
        lines += custom_install_lines
    else:
        lines += [
            "1. Установите Minecraft 1.7.10, совместимый Forge (рекомендуется Forge 10.13.4.1614) и Java 27.",
            f"2. Поместите `LWJGL3ify-{release_tag}.jar` в папку `mods` клиента и сервера. Для запуска на Java 27 требуется RetroFuturaBootstrap (`forgePatches`) и UniMixins — подробная инструкция находится в `README.MD`.",
            "3. Удалите предыдущие версии `lwjgl3ify`, если они имеются.",
            "4. При запуске на Java 27 (в том числе выделенного сервера) используйте флаги из `java9args.txt`: `--enable-native-access ALL-UNNAMED`, `--sun-misc-unsafe-memory-access=allow`, `--enable-final-field-mutation=ALL-UNNAMED` и необходимые `--add-opens`.",
        ]
    lines.append("")
    return "\n".join(lines)


def main():
    if len(sys.argv) < 5:
        print(
            "Usage: generate_release_notes.py <release_tag> <prev_tag> <repo> <out_file> [base_ref]",
            file=sys.stderr,
        )
        sys.exit(1)

    release_tag = sys.argv[1]
    prev_tag = sys.argv[2]
    repo = sys.argv[3]
    out_file = sys.argv[4]
    base_ref = sys.argv[5] if len(sys.argv) > 5 else "origin/v3.1.3"

    commits = collect_commits(release_tag, prev_tag, base_ref)
    text = build_notes(release_tag, commits, repo)
    with open(out_file, "w", encoding="utf-8") as f:
        f.write(text)


if __name__ == "__main__":
    main()
