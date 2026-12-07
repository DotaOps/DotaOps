"""Small OpenDota HTTP client shared by the replay tools.

Standard library only. Requests are spaced at least ``min_interval`` seconds apart, 429 and 5xx answers are
retried with backoff, and an optional API key is read from the OPENDOTA_API_KEY environment variable (never
from a file in the repository).
"""

from __future__ import annotations

import json
import os
import time
import urllib.error
import urllib.parse
import urllib.request

BASE_URL = "https://api.opendota.com/api"
USER_AGENT = "dotaops-replay-tools"


class OpenDotaError(RuntimeError):
    def __init__(self, message: str, status: int | None = None):
        super().__init__(message)
        self.status = status


class OpenDota:
    def __init__(self, min_interval: float = 1.0, max_attempts: int = 6, base_url: str = BASE_URL):
        self.min_interval = min_interval
        self.max_attempts = max_attempts
        self.base_url = base_url.rstrip("/")
        self.api_key = os.environ.get("OPENDOTA_API_KEY", "").strip()
        self.requests_made = 0
        self._next_allowed = 0.0

    def get_json(self, path: str):
        return json.loads(self.get_bytes(path))

    def get_bytes(self, path: str) -> bytes:
        """Returns the exact response body, so callers can hash and cache it unchanged."""
        url = self.base_url + path
        if self.api_key:
            url += ("&" if "?" in url else "?") + urllib.parse.urlencode({"api_key": self.api_key})

        delay = 5.0
        for attempt in range(1, self.max_attempts + 1):
            self._wait_turn()
            request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept": "application/json"})
            try:
                with urllib.request.urlopen(request, timeout=60) as response:
                    self.requests_made += 1
                    return response.read()
            except urllib.error.HTTPError as error:
                self.requests_made += 1
                if error.code == 404:
                    raise OpenDotaError(f"{path}: not found", 404) from error
                if error.code == 429:
                    wait = 60.0
                elif 500 <= error.code < 600:
                    wait = delay
                else:
                    raise OpenDotaError(f"{path}: HTTP {error.code}", error.code) from error
                status = error.code
            except (urllib.error.URLError, TimeoutError) as error:
                wait, status = delay, None
                last = error
            if attempt == self.max_attempts:
                raise OpenDotaError(f"{path}: gave up after {attempt} attempts", status)
            print(f"  {path}: {'HTTP ' + str(status) if status else 'network error'}, retrying in {wait:.0f} s")
            time.sleep(wait)
            delay = min(delay * 2, 120.0)
        raise AssertionError("unreachable")

    def _wait_turn(self) -> None:
        now = time.monotonic()
        if now < self._next_allowed:
            time.sleep(self._next_allowed - now)
        self._next_allowed = max(now, self._next_allowed) + self.min_interval
