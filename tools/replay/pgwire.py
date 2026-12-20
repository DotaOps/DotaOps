"""A minimal PostgreSQL client in the standard library: startup, SCRAM-SHA-256 / MD5 / trust authentication and the
simple query protocol with text results. Enough for read-only checks and explicit BEGIN ... ROLLBACK blocks.

It has no TLS, so it is meant for the local Supabase stack only; `connect` refuses any other host unless told
otherwise, like the backend's replay command.
"""

from __future__ import annotations

import base64
import hashlib
import hmac
import secrets
import socket
import struct
import urllib.parse
from dataclasses import dataclass
from decimal import Decimal

LOCAL_HOSTS = {"localhost", "127.0.0.1", "::1", "[::1]", "host.docker.internal"}
DEFAULT_URL = "jdbc:postgresql://127.0.0.1:54322/postgres"

_INT_TYPES = {20, 21, 23, 26}  # int8, int2, int4, oid
_FLOAT_TYPES = {700, 701}
_NUMERIC = 1700
_BOOL = 16


class PgError(Exception):
    """An ErrorResponse from the server; `fields` holds its code letters (S, C, M, D, ...)."""

    def __init__(self, fields: dict[str, str]):
        self.fields = fields
        super().__init__(f"{fields.get('S', 'ERROR')} {fields.get('C', '')}: {fields.get('M', '')}".strip())


class RemoteDatabaseRefused(Exception):
    pass


@dataclass(frozen=True)
class Target:
    host: str
    port: int
    database: str

    @staticmethod
    def parse(url: str) -> "Target":
        """`jdbc:postgresql://host:port/db` or `postgresql://host:port/db` (user and password are taken separately)."""
        text = url[len("jdbc:"):] if url.startswith("jdbc:") else url
        parsed = urllib.parse.urlsplit(text)
        if parsed.scheme not in ("postgresql", "postgres") or not parsed.hostname:
            raise ValueError(f"not a PostgreSQL URL: {url!r}")
        return Target(parsed.hostname.lower(), parsed.port or 5432, parsed.path.lstrip("/") or "postgres")

    @property
    def is_local(self) -> bool:
        return self.host in LOCAL_HOSTS


def _cstring(text: str) -> bytes:
    return text.encode("utf-8") + b"\0"


def _parse_value(raw: bytes | None, type_oid: int):
    if raw is None:
        return None
    text = raw.decode("utf-8")
    if type_oid in _INT_TYPES:
        return int(text)
    if type_oid == _NUMERIC:
        return Decimal(text)
    if type_oid in _FLOAT_TYPES:
        return float(text)
    if type_oid == _BOOL:
        return text == "t"
    return text


def _column_types(body: bytes) -> list[tuple[str, int]]:
    count = struct.unpack("!H", body[:2])[0]
    columns, offset = [], 2
    for _ in range(count):
        end = body.index(b"\0", offset)
        name = body[offset:end].decode("utf-8")
        type_oid = struct.unpack("!I", body[end + 7:end + 11])[0]
        columns.append((name, type_oid))
        offset = end + 19
    return columns


def _data_row(body: bytes, columns: list[tuple[str, int]]) -> dict:
    count = struct.unpack("!H", body[:2])[0]
    offset, row = 2, {}
    for index in range(count):
        length = struct.unpack("!i", body[offset:offset + 4])[0]
        offset += 4
        raw = None if length < 0 else body[offset:offset + length]
        offset += max(length, 0)
        name, type_oid = columns[index]
        row[name] = _parse_value(raw, type_oid)
    return row


class Connection:
    def __init__(self, sock: socket.socket):
        self._sock = sock
        self._buffer = b""

    # -- framing --------------------------------------------------------------------------------------------------
    def _send(self, kind: bytes, body: bytes) -> None:
        self._sock.sendall(kind + struct.pack("!I", len(body) + 4) + body)

    def _read_exact(self, count: int) -> bytes:
        while len(self._buffer) < count:
            chunk = self._sock.recv(65536)
            if not chunk:
                raise ConnectionError("the server closed the connection")
            self._buffer += chunk
        data, self._buffer = self._buffer[:count], self._buffer[count:]
        return data

    def _receive(self) -> tuple[bytes, bytes]:
        header = self._read_exact(5)
        length = struct.unpack("!I", header[1:])[0]
        return header[:1], self._read_exact(length - 4)

    @staticmethod
    def _error_fields(body: bytes) -> dict[str, str]:
        fields = {}
        for part in body.split(b"\0"):
            if part:
                fields[chr(part[0])] = part[1:].decode("utf-8", "replace")
        return fields

    # -- startup and authentication --------------------------------------------------------------------------------
    def _startup(self, user: str, password: str, database: str) -> None:
        params = b"".join(_cstring(x) for x in (
            "user", user, "database", database, "application_name", "dotaops-recompute", "client_encoding", "UTF8"))
        body = struct.pack("!I", 196608) + params + b"\0"
        self._sock.sendall(struct.pack("!I", len(body) + 4) + body)

        scram = None
        while True:
            kind, body = self._receive()
            if kind == b"E":
                raise PgError(self._error_fields(body))
            if kind == b"R":
                scram = self._authenticate(body, password, scram)
            elif kind == b"Z":
                return
            # S (parameter status), K (backend key) and N (notice) need no action.

    def _authenticate(self, body: bytes, password: str, scram):
        code = struct.unpack("!I", body[:4])[0]
        if code == 0:
            return scram
        if code == 3:
            self._send(b"p", _cstring(password))
        elif code == 5:
            # MD5 password auth is deprecated in PostgreSQL and weak; Supabase (local and hosted) uses SCRAM.
            raise ConnectionError("the server asked for MD5 password authentication, which this client does "
                                  "not support; use SCRAM-SHA-256")
        elif code == 10:
            mechanisms = [m.decode() for m in body[4:].split(b"\0") if m]
            if "SCRAM-SHA-256" not in mechanisms:
                raise ConnectionError(f"unsupported SASL mechanisms: {mechanisms}")
            scram = _Scram(password)
            first = scram.client_first().encode("utf-8")
            self._send(b"p", _cstring("SCRAM-SHA-256") + struct.pack("!I", len(first)) + first)
        elif code == 11:
            self._send(b"p", scram.client_final(body[4:].decode("utf-8")).encode("utf-8"))
        elif code == 12:
            scram.verify_server(body[4:].decode("utf-8"))
        else:
            raise ConnectionError(f"unsupported authentication request {code}")
        return scram

    # -- queries ---------------------------------------------------------------------------------------------------
    def query(self, sql: str) -> list[dict]:
        """Runs one or more statements; returns the rows of the last statement that returned rows."""
        self._send(b"Q", _cstring(sql))
        rows: list[dict] = []
        columns: list[tuple[str, int]] = []
        error = None
        while True:
            kind, body = self._receive()
            if kind == b"T":
                columns = _column_types(body)
                rows = []
            elif kind == b"D":
                rows.append(_data_row(body, columns))
            elif kind == b"E":
                error = PgError(self._error_fields(body))
            elif kind == b"Z":
                if error is not None:
                    raise error
                return rows
            # C (command complete), I (empty query), N (notice), S (parameter status) need no action.

    def close(self) -> None:
        try:
            self._send(b"X", b"")
        except OSError:
            pass
        self._sock.close()

    def __enter__(self) -> "Connection":
        return self

    def __exit__(self, *exc) -> None:
        self.close()


def _attributes(message: str) -> dict[str, str]:
    pairs = (part.split("=", 1) for part in message.split(","))
    return {key: value for key, value in pairs}


class _Scram:
    def __init__(self, password: str):
        self.password = password.encode("utf-8")
        self.nonce = base64.b64encode(secrets.token_bytes(18)).decode("ascii")
        self.first_bare = f"n=,r={self.nonce}"
        self.server_signature = b""

    def client_first(self) -> str:
        return "n,," + self.first_bare

    def client_final(self, server_first: str) -> str:
        attrs = _attributes(server_first)
        if not attrs["r"].startswith(self.nonce):
            raise ConnectionError("SCRAM: the server nonce does not extend the client nonce")
        salted = hashlib.pbkdf2_hmac("sha256", self.password, base64.b64decode(attrs["s"]), int(attrs["i"]))
        client_key = hmac.new(salted, b"Client Key", hashlib.sha256).digest()
        stored_key = hashlib.sha256(client_key).digest()
        without_proof = f"c=biws,r={attrs['r']}"
        auth_message = f"{self.first_bare},{server_first},{without_proof}".encode("utf-8")
        signature = hmac.new(stored_key, auth_message, hashlib.sha256).digest()
        proof = bytes(a ^ b for a, b in zip(client_key, signature))
        server_key = hmac.new(salted, b"Server Key", hashlib.sha256).digest()
        self.server_signature = hmac.new(server_key, auth_message, hashlib.sha256).digest()
        return f"{without_proof},p={base64.b64encode(proof).decode('ascii')}"

    def verify_server(self, server_final: str) -> None:
        attrs = _attributes(server_final)
        if "v" not in attrs or not hmac.compare_digest(base64.b64decode(attrs["v"]), self.server_signature):
            raise ConnectionError("SCRAM: the server signature does not verify")


def connect(url: str, user: str, password: str, allow_remote: bool = False, timeout: float = 30) -> Connection:
    target = Target.parse(url)
    if not target.is_local and not allow_remote:
        raise RemoteDatabaseRefused(
            f"Refusing the database on '{target.host}'. The recompute targets the local Supabase stack "
            f"({DEFAULT_URL}); pass --allow-remote-database on purpose. This client has no TLS.")
    sock = socket.create_connection((target.host.strip("[]"), target.port), timeout=timeout)
    connection = Connection(sock)
    try:
        connection._startup(user, password, target.database)
    except BaseException:
        sock.close()
        raise
    return connection
