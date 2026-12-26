"""Print a GitHub Actions error annotation containing the tail of a failed Gradle log.

Usage: annotate_gradle_failure.py <summary-file> <title>
"""

import sys


def main() -> None:
    summary_path = sys.argv[1]
    title = sys.argv[2]
    with open(summary_path, encoding="utf-8", errors="replace") as handle:
        text = handle.read()[-3500:]
    # Escape characters that terminate or corrupt a workflow command message.
    text = text.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
    print(f"::error title={title}::{text}")


if __name__ == "__main__":
    main()
