"""The raw payload cache shared with the backend's CachedMatchPayloadSource.

Layout (a contract, keep it in step with CachedMatchPayloadSource.java):

    <cache>/matches/<match_id>.json.gz   gzip of the exact OpenDota /matches/{id} response body
    <cache>/index.jsonl                  one JSON object per fetch; the last line per match_id wins:
                                         match_id, sha256 (hex, of the uncompressed body), bytes,
                                         fetched_at (ISO 8601, UTC), version (OpenDota parse version or null),
                                         league_id
"""

from __future__ import annotations

import gzip
import hashlib
import json
import os
from datetime import datetime, timezone
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_CACHE = REPO_ROOT / "replay-cache"


class RawCache:
    def __init__(self, root: Path = DEFAULT_CACHE):
        self.root = Path(root)
        self.matches = self.root / "matches"
        self.index_file = self.root / "index.jsonl"

    def path(self, match_id: int) -> Path:
        return self.matches / f"{match_id}.json.gz"

    def index(self) -> dict[int, dict]:
        entries: dict[int, dict] = {}
        if not self.index_file.exists():
            return entries
        with self.index_file.open(encoding="utf-8") as handle:
            for line in handle:
                line = line.strip()
                if line:
                    entry = json.loads(line)
                    entries[int(entry["match_id"])] = entry
        return entries

    def has(self, match_id: int, index: dict[int, dict]) -> bool:
        return match_id in index and self.path(match_id).exists()

    def put(self, match_id: int, body: bytes, league_id: int | None) -> dict:
        """Writes the gzip atomically, then appends its index line."""
        self.matches.mkdir(parents=True, exist_ok=True)
        payload = json.loads(body)
        target = self.path(match_id)
        partial = target.with_suffix(".gz.partial")
        with gzip.open(partial, "wb", compresslevel=9) as handle:
            handle.write(body)
        os.replace(partial, target)
        entry = {
            "match_id": match_id,
            "sha256": hashlib.sha256(body).hexdigest(),
            "bytes": len(body),
            "fetched_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
            "version": payload.get("version"),
            "league_id": league_id,
        }
        with self.index_file.open("a", encoding="utf-8") as handle:
            handle.write(json.dumps(entry) + "\n")
        return entry

    def read(self, match_id: int, index: dict[int, dict] | None = None) -> dict:
        """Reads a cached payload and verifies it against the index."""
        index = self.index() if index is None else index
        body = gzip.decompress(self.path(match_id).read_bytes())
        expected = index.get(match_id, {}).get("sha256")
        if expected != hashlib.sha256(body).hexdigest():
            raise ValueError(f"cached game {match_id} does not match its index checksum")
        return json.loads(body)
