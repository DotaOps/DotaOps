#!/usr/bin/env python3
"""Checks the Markdown files of the repository: encoding, relative links and heading anchors.

Usage, from anywhere inside the repository:

    python3 .github/scripts/check_markdown_links.py

The script reads the list of files from git (tracked files and new files that are not ignored), so a link is valid
only if its target would exist in a fresh clone, with the same upper and lower case. It checks that

- every Markdown file is valid UTF-8;
- every relative link and image points to a file or folder of the repository;
- every `#anchor` of a link into a Markdown file names a heading of that file.

Links to other sites are not opened. Pages under docs/archive/ are frozen records: their encoding is checked, their
links are not. The exit code is 1 when a problem is found.
"""
import posixpath
import re
import subprocess
import sys
import urllib.parse

SKIP_LINKS_UNDER = ("docs/archive/",)

INLINE_LINK = re.compile(r"!?\[(?:[^\]\[]|\[[^\]]*\])*\]\(\s*<?([^)\s>]+)>?(?:\s+\"[^\"]*\")?\s*\)")
REFERENCE_DEFINITION = re.compile(r"^\s{0,3}\[[^\]]+\]:\s*<?(\S+?)>?(?:\s+\"[^\"]*\")?\s*$")
FENCE = re.compile(r"^\s*(```|~~~)")
HEADING = re.compile(r"^\s{0,3}(#{1,6})\s+(.*?)\s*#*\s*$")
EXPLICIT_ANCHOR = re.compile(r"<a\s+(?:name|id)=\"([^\"]+)\"")
SCHEME = re.compile(r"^[a-zA-Z][a-zA-Z0-9+.-]*:")
LINE_ANCHOR = re.compile(r"^l\d+(-l\d+)?$")


def git(*arguments):
    return subprocess.run(["git", *arguments], capture_output=True, text=True, encoding="utf-8", check=True).stdout


def heading_slug(text):
    """The anchor that GitHub gives a heading."""
    text = re.sub(r"`([^`]*)`", r"\1", text)
    text = re.sub(r"\[([^\]]*)\]\([^)]*\)", r"\1", text)
    text = text.replace("*", "").replace("~", "")
    text = text.strip().lower()
    text = re.sub(r"[^\w\- ]", "", text, flags=re.UNICODE)
    return text.replace(" ", "-")


def unfenced_lines(text):
    """The lines of a Markdown text that are outside code fences, with their line numbers."""
    fenced = False
    for number, line in enumerate(text.split("\n"), 1):
        if FENCE.match(line):
            fenced = not fenced
            continue
        if not fenced:
            yield number, line


def anchors_of(text):
    found, seen = set(), {}
    for _, line in unfenced_lines(text):
        heading = HEADING.match(line)
        if heading:
            slug = heading_slug(heading.group(2))
            count = seen.get(slug, 0)
            seen[slug] = count + 1
            found.add(slug if count == 0 else f"{slug}-{count}")
        found.update(EXPLICIT_ANCHOR.findall(line))
    return found


def main():
    root = git("rev-parse", "--show-toplevel").strip()
    listed = git("-C", root, "-c", "core.quotepath=off", "ls-files", "--cached", "--others", "--exclude-standard")
    files = {path for path in listed.split("\n") if path}
    folders = set()
    for path in files:
        parts = path.split("/")[:-1]
        for depth in range(1, len(parts) + 1):
            folders.add("/".join(parts[:depth]))

    markdown = sorted(path for path in files if path.lower().endswith(".md") and "node_modules/" not in path)
    texts, problems = {}, []
    for path in markdown:
        try:
            with open(posixpath.join(root, path), "rb") as handle:
                texts[path] = handle.read().decode("utf-8").replace("\r\n", "\n")
        except FileNotFoundError:
            continue  # deleted in the working tree and not committed yet
        except UnicodeDecodeError as error:
            problems.append(f"{path}: not valid UTF-8 ({error.reason} at byte {error.start})")

    anchors = {}
    checked = 0
    for path, text in texts.items():
        if path.startswith(SKIP_LINKS_UNDER):
            continue
        for number, line in unfenced_lines(text):
            without_code = re.sub(r"`[^`]*`", "", line)
            targets = INLINE_LINK.findall(without_code) + REFERENCE_DEFINITION.findall(without_code)
            for target in targets:
                if SCHEME.match(target) or target.startswith("//"):
                    continue
                checked += 1
                file_part, _, anchor = target.partition("#")
                file_part = urllib.parse.unquote(file_part)
                if file_part.startswith("/"):
                    destination = posixpath.normpath(file_part.lstrip("/"))
                elif file_part:
                    destination = posixpath.normpath(posixpath.join(posixpath.dirname(path), file_part))
                else:
                    destination = path
                if destination.startswith(".."):
                    problems.append(f"{path}:{number}: {target} points outside the repository")
                    continue
                if destination not in files and destination not in folders and destination != ".":
                    problems.append(f"{path}:{number}: {target} does not exist (check the spelling and the case)")
                    continue
                if anchor and destination in texts:
                    wanted = urllib.parse.unquote(anchor).lower()
                    if LINE_ANCHOR.match(wanted):
                        continue
                    if destination not in anchors:
                        anchors[destination] = anchors_of(texts[destination])
                    if wanted not in anchors[destination]:
                        problems.append(f"{path}:{number}: {target} names a heading that {destination} does not have")

    print(f"Markdown files: {len(texts)} | relative links checked: {checked} | problems: {len(problems)}")
    for problem in problems:
        print(problem)
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
