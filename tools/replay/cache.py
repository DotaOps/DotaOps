"""The raw payload cache shared with the backend's CachedMatchPayloadSource.

Layout (a contract, keep it in step with CachedMatchPayloadSource.java):

    <cache>/matches/<match_id>.json.gz   gzip of the exact OpenDota /matches/{id} response body
    <cache>/index.jsonl                  one JSON object per fetch; the last line per match_id wins:
                                         match_id, sha256 (hex, of the uncompressed body), bytes,
                                         fetched_at (ISO 8601, UTC), version (OpenDota parse version or null),
                                         league_id
    <cache>/heroes.json                  the exact OpenDota /heroes response body
    <cache>/constants/<name>.json        the exact /constants/<name> response body, for each name in CONSTANTS
    <cache>/constants/index.json         {name: {sha256, bytes, fetched_at}}, rewritten on every store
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

# OpenDota constants the importer's catalogs need (public analytics plan, section 6). Keep in step with
# OpenDotaConstantsCache.java.
CONSTANTS = ("items", "item_ids", "abilities", "ability_ids", "patch")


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

    # Constants -------------------------------------------------------------------------------------------------

    @property
    def constants(self) -> Path:
        return self.root / "constants"

    def constants_index(self) -> dict[str, dict]:
        index_file = self.constants / "index.json"
        if not index_file.exists():
            return {}
        with index_file.open(encoding="utf-8") as handle:
            return json.load(handle)

    def has_constant(self, name: str) -> bool:
        return name in self.constants_index() and (self.constants / f"{name}.json").exists()

    def put_constant(self, name: str, body: bytes) -> dict:
        """Stores one constants body unchanged (atomically), then rewrites the constants index."""
        if name not in CONSTANTS:
            raise ValueError(f"unknown constants name {name!r}")
        json.loads(body)  # refuse a body that is not JSON
        self.constants.mkdir(parents=True, exist_ok=True)
        target = self.constants / f"{name}.json"
        partial = target.with_suffix(".json.partial")
        partial.write_bytes(body)
        os.replace(partial, target)
        index = self.constants_index()
        index[name] = {
            "sha256": hashlib.sha256(body).hexdigest(),
            "bytes": len(body),
            "fetched_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        }
        index_file = self.constants / "index.json"
        partial_index = index_file.with_suffix(".json.partial")
        partial_index.write_text(json.dumps(index, indent=2, sort_keys=True) + "\n", encoding="utf-8")
        os.replace(partial_index, index_file)
        return index[name]

    def read_constant(self, name: str):
        """Reads one constants file and verifies it against the constants index."""
        body = (self.constants / f"{name}.json").read_bytes()
        expected = self.constants_index().get(name, {}).get("sha256")
        if expected != hashlib.sha256(body).hexdigest():
            raise ValueError(f"constants file {name}.json does not match its index checksum")
        return json.loads(body)
