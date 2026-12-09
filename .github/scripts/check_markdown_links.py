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

LINK_TEXT = re.compile(r"!?\[(?:[^\]\[]|\[[^\]]*\])*\]\(")
LINK_TARGET = re.compile(r"\s*<?([^)\s>]+)>?(?:\s+\"[^\"]*\")?\s*\)")
REFERENCE_DEFINITION = re.compile(r"^\s{0,3}\[[^\]]+\]:\s*<?(\S+?)>?(?:\s+\"[^\"]*\")?\s*$")
FENCE = re.compile(r"^\s*(```|~~~)")
HEADING = re.compile(r"^\s{0,3}#{1,6}\s(.*)$")
EXPLICIT_ANCHOR = re.compile(r"<a\s+(?:name|id)=\"([^\"]+)\"")
SCHEME = re.compile(r"^[a-zA-Z][a-zA-Z0-9+.-]*:")
LINE_ANCHOR = re.compile(r"^l\d+(-l\d+)?$")


def git(*arguments):
    return subprocess.run(["git", *arguments], capture_output=True, text=True, encoding="utf-8", check=True).stdout


def inline_link_targets(line):
    """The targets of the inline links and images of a line, in order."""
    targets, position = [], 0
    while text := LINK_TEXT.search(line, position):
        target = LINK_TARGET.match(line, text.end())
        if target:
            targets.append(target.group(1))
            position = target.end()
        else:
            position = text.start() + 1
    return targets


def heading_text(line):
    """The text of an ATX heading without its closing hashes, or None when the line is not a heading."""
    heading = HEADING.match(line)
    if not heading:
        return None
    return heading.group(1).strip().rstrip("#").rstrip()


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
        text = heading_text(line)
        if text is not None:
            slug = heading_slug(text)
            count = seen.get(slug, 0)
            seen[slug] = count + 1
            found.add(slug if count == 0 else f"{slug}-{count}")
        found.update(EXPLICIT_ANCHOR.findall(line))
    return found


def repository_paths(root):
    """The files git knows about, and every folder that holds one of them."""
    listed = git("-C", root, "-c", "core.quotepath=off", "ls-files", "--cached", "--others", "--exclude-standard")
    files = {path for path in listed.split("\n") if path}
    folders = set()
    for path in files:
        parts = path.split("/")[:-1]
        for depth in range(1, len(parts) + 1):
            folders.add("/".join(parts[:depth]))
    return files, folders


def read_markdown(root, files, problems):
    """The text of every Markdown file, with line endings normalized. Files that are not UTF-8 become problems."""
    texts = {}
    for path in sorted(path for path in files if path.lower().endswith(".md") and "node_modules/" not in path):
        try:
            with open(posixpath.join(root, path), "rb") as handle:
                texts[path] = handle.read().decode("utf-8").replace("\r\n", "\n")
        except FileNotFoundError:
            continue  # deleted in the working tree and not committed yet
        except UnicodeDecodeError as error:
            problems.append(f"{path}: not valid UTF-8 ({error.reason} at byte {error.start})")
    return texts


def link_destination(path, file_part):
    """The repository path a link from `path` points at."""
    if file_part.startswith("/"):
        return posixpath.normpath(file_part.lstrip("/"))
    if file_part:
        return posixpath.normpath(posixpath.join(posixpath.dirname(path), file_part))
    return path


class LinkChecker:
    def __init__(self, files, folders, texts):
        self.files, self.folders, self.texts = files, folders, texts
        self.anchors = {}
        self.checked = 0

    def anchors_of(self, path):
        if path not in self.anchors:
            self.anchors[path] = anchors_of(self.texts[path])
        return self.anchors[path]

    def problem(self, path, target):
        """What is wrong with one relative link target, or None when it is fine."""
        file_part, _, anchor = target.partition("#")
        destination = link_destination(path, urllib.parse.unquote(file_part))
        if destination.startswith(".."):
            return f"{target} points outside the repository"
        if destination not in self.files and destination not in self.folders and destination != ".":
            return f"{target} does not exist (check the spelling and the case)"
        if not anchor or destination not in self.texts:
            return None
        wanted = urllib.parse.unquote(anchor).lower()
        if LINE_ANCHOR.match(wanted) or wanted in self.anchors_of(destination):
            return None
        return f"{target} names a heading that {destination} does not have"

    def check_file(self, path):
        problems = []
        for number, line in unfenced_lines(self.texts[path]):
            without_code = re.sub(r"`[^`]*`", "", line)
            for target in inline_link_targets(without_code) + REFERENCE_DEFINITION.findall(without_code):
                if SCHEME.match(target) or target.startswith("//"):
                    continue
                self.checked += 1
                problem = self.problem(path, target)
                if problem:
                    problems.append(f"{path}:{number}: {problem}")
        return problems


def main():
    root = git("rev-parse", "--show-toplevel").strip()
    files, folders = repository_paths(root)
    problems = []
    texts = read_markdown(root, files, problems)
    checker = LinkChecker(files, folders, texts)
    for path in texts:
        if not path.startswith(SKIP_LINKS_UNDER):
            problems.extend(checker.check_file(path))

    print(f"Markdown files: {len(texts)} | relative links checked: {checker.checked} | problems: {len(problems)}")
    for problem in problems:
        print(problem)
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
