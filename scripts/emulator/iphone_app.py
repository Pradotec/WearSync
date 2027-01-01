"""The WearSync iPhone app's side of protocol/specification.md, to test the watch app without an iPhone."""

import asyncio
import hashlib
import hmac
import os
import struct
import zlib

from bumble.core import UUID
from bumble.device import Peer
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.kdf.hkdf import HKDF
from cryptography.hazmat.primitives.serialization import Encoding, PublicFormat

SERVICE, INFO, RX, TX = (UUID(f"5753000{n}-6B1F-4E0B-9C5A-2D7E8F3A1C40") for n in range(1, 5))
CLIENT_HELLO, SERVER_HELLO, CLIENT_REVEAL, SERVER_FINISHED, REJECT, SEALED = 1, 2, 3, 4, 5, 0x10
PAIRING_DECISION, AGENDA, REMINDER_DONE, REMINDER_ADD, REMINDER_ADDED = 0x10, 0x80, 0x81, 0x82, 0x83
BATTERY = 0x30
HEALTH_REQUEST, HEALTH_BATCH, HEALTH_ACK = 0x70, 0x71, 0x72
HEALTH_SUMMARY, HEALTH_SUMMARY_REQUEST = 0x74, 0x75
WEATHER, WEATHER_REQUEST = 0x84, 0x85
CARDS = 0x86
ROUTES = 0x8B
WATCH_REPORT, WATCH_REPORT_REQUEST = 0x61, 0x62
APP_ICON_REQUEST, APP_ICON = 0x55, 0x56
WATCH_FACE, WATCH_FACE_SELECT = 0x57, 0x58
QUICK_REPLIES = 0x52
CAMERA_STATUS, CAMERA_FRAME, CAMERA_FRAME_REQUEST, CAMERA_COMMAND = 0x90, 0x91, 0x92, 0x93


def public(key):
    return key.public_key().public_bytes(Encoding.X962, PublicFormat.UncompressedPoint)


def agree(key, peer):
    return key.exchange(ec.ECDH(), ec.EllipticCurvePublicKey.from_encoded_point(ec.SECP256R1(), peer))


def packet(kind, body):
    head = bytes([1, kind]) + body
    return head + struct.pack(">I", zlib.crc32(head))


def string(text):
    return struct.pack(">H", len(text.encode())) + text.encode()


def report(payload):
    """[(grade, title, text)] of the watch's own check: 0 unknown, 1 good, 2 partial, 3 missing."""
    lines, at = [], 1
    for _ in range(payload[0]):
        grade, at, texts = payload[at], at + 1, []
        for _ in range(2):
            size = struct.unpack_from(">H", payload, at)[0]
            texts.append(payload[at + 2:at + 2 + size].decode())
            at += 2 + size
        lines.append((grade, *texts))
    return lines


def cards(items):
    """[(format, name, value)], with the format numbers of the protocol."""
    text = lambda value: struct.pack(">H", len(value.encode())) + value.encode()
    return struct.pack(">H", len(items)) + b"".join(bytes([format]) + text(name) + text(value) for format, name, value in items)


def weather(at):
    """Rain now, then clear and freezing: a sample with negative temperatures and an unknown chance of rain."""
    ms = lambda seconds: int(seconds * 1000)
    hour = at - at % 3600
    hours = [(ms(hour + 3600 * i), 80 - 20 * i, 61 if i < 3 else 0x80, 70 if i < 3 else 0xFF) for i in range(12)]
    days = [(ms(at + 86400 * i), 71 if i else 61, -30 - i, 85 - i, 90) for i in range(7)]
    return (struct.pack(">BQhhBB", 1, ms(at), 78, 41, 61, 1) + bytes([len(hours)]) + b"".join(struct.pack(">QhBB", *h) for h in hours)
            + bytes([len(days)]) + b"".join(struct.pack(">QBhhB", *d) for d in days))


def health_summary(at, steps, metres, kilocalories, beats, resting, night):
    """Every value present. [night] is (start, end, minutes asleep, deep, REM)."""
    ms = lambda seconds: int(seconds * 1000)
    return struct.pack(">BQIIIHQHQQHHH", 0x7F, ms(at), steps, metres, kilocalories, beats, ms(at), resting, ms(night[0]), ms(night[1]), *night[2:])


def strings(texts):
    return struct.pack(">H", len(texts)) + b"".join(map(string, texts))


def picture(width=200, height=150):
    """A PNG of a gradient, which Android reads like the JPEG of a real iPhone."""
    def chunk(name, data):
        return struct.pack(">I", len(data)) + name + data + struct.pack(">I", zlib.crc32(name + data))

    rows = b"".join(b"\0" + bytes(v for x in range(width) for v in (30, 90 + x // 2, 255 - y)) for y in range(height))
    head = struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", head) + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b"")


def agenda(items):
    """Items are (all day, reminder, start, end, id, title, location), with times in seconds."""
    return struct.pack(">H", len(items)) + b"".join(
        struct.pack(">BQQ", all_day | reminder << 1, int(start * 1000), int(end * 1000)) + string(id) + string(title) + string(location)
        for all_day, reminder, start, end, id, title, location in items)


def route(name, places):
    """The contents of ROUTES with one route."""
    return struct.pack(">H", 1) + string(name) + struct.pack(">H", len(places)) + b"".join(struct.pack(">ii", round(a * 1e6), round(b * 1e6)) for a, b in places)


def workout(batch):
    """The contents of a HEALTH_BATCH with a recorded workout, in short."""
    assert batch[8:11] == b"\x0a\0\1", f"not a recorded workout: {batch[:16].hex()}"
    at = 13 + struct.unpack_from(">H", batch, 11)[0]
    activity, flags, start, end = struct.unpack_from(">BBQQ", batch, at)
    at += 18
    lists = []
    for record in (">II", ">IIf", ">IIf", ">If", ">Iiiff"):
        count = struct.unpack_from(">H", batch, at)[0]
        size = struct.calcsize(record)
        lists.append([struct.unpack_from(record, batch, at + 2 + i * size) for i in range(count)])
        at += 2 + count * size
    ascent, at = struct.unpack_from(">f", batch, at)[0], at + 4
    assert at == len(batch), "unread bytes"
    pauses, energy, distance, beats, route = lists
    return {
        "activity": activity, "active": (end - start - sum(b - a for a, b in pauses)) / 1000, "pauses": len(pauses),
        "kcal": round(sum(e[2] for e in energy), 1), "metres": round(sum(d[2] for d in distance)), "heart rates": len(beats),
        "places": len(route), "way": [tuple(round(part, 5) if isinstance(part, float) else part for part in place) for place in route[::5]], "climbed": round(ascent),
    }


class Handshake:
    def __init__(self, identity, ephemeral, nonce):
        self.identity, self.ephemeral, self.nonce = identity, ephemeral, nonce
        keys = public(identity) + public(ephemeral)
        self.hello = keys + hashlib.sha256(b"WearSync v1 commit" + nonce + keys).digest()

    def reveal(self, reply):
        """Derives the keys from the watch's answer, and returns the CLIENT_REVEAL body."""
        watch, watch_ephemeral = reply[:65], reply[65:130]
        secret = agree(self.ephemeral, watch_ephemeral) + agree(self.identity, watch_ephemeral) + agree(self.ephemeral, watch)
        self.transcript = hashlib.sha256(b"WearSync v1 transcript" + self.hello + reply + self.nonce).digest()

        def key(label, size=32):
            return HKDF(hashes.SHA256(), size, self.transcript, f"WearSync v1 {label}".encode()).derive(secret)

        self.sending, self.receiving = AESGCM(key("i2w key")), AESGCM(key("w2i key"))
        self.watch_confirm = key("w2i confirm")
        self.code = f"{int.from_bytes(key('pairing code', 4)) % 1_000_000:06}"
        return self.nonce + b"\x01" + hmac.digest(key("i2w confirm"), self.transcript + b"\x01", "sha256")

    def check(self, finished):
        assert hmac.compare_digest(finished[1:], hmac.digest(self.watch_confirm, self.transcript + finished[:1], "sha256"))


class IphoneApp:
    def __init__(self, log):
        self.log = log
        self.received = []  # (type, payload)
        self.packets = asyncio.Queue()
        self.sequence = self.counter = self.next_id = 0
        self.buffer, self.expected = b"", 0

    async def open(self, connection):
        """Connects as far as the code to compare, which it returns."""
        self.peer = Peer(connection)
        service = (await self.peer.discover_service(SERVICE))[0]
        await self.peer.discover_characteristics(service=service)
        found = {characteristic.uuid: characteristic for characteristic in service.characteristics}
        assert bytes(await found[INFO].read_value())[:2] == b"\x01\x01"
        self.rx = found[RX]
        self.size = min(connection.att_mtu - 3, 512)
        await found[TX].subscribe(self._on_fragment)

        self.session = Handshake(ec.generate_private_key(ec.SECP256R1()), ec.generate_private_key(ec.SECP256R1()), os.urandom(32))
        await self._write(CLIENT_HELLO, self.session.hello)
        await self._write(CLIENT_REVEAL, self.session.reveal(await self._expect(SERVER_HELLO)))
        self.session.check(await self._expect(SERVER_FINISHED))
        self.reader = asyncio.ensure_future(self._read())
        return self.session.code

    async def approve(self):
        await self.send(PAIRING_DECISION, b"\x01")

    async def send(self, type, payload=b""):
        self.counter += 1
        self.next_id += 1
        plain = struct.pack(">BBHII", 1, 0, type, self.next_id, len(payload)) + payload
        counter = struct.pack(">Q", self.counter)
        await self._write(SEALED, counter + self.session.sending.encrypt(b"I2W " + counter, plain, bytes([1, SEALED])))

    async def _expect(self, kind):
        data = await asyncio.wait_for(self.packets.get(), 15)
        assert data[1] == kind, f"expected packet {kind}, got {data.hex()}"
        return data[2:-4]

    async def _read(self):
        while True:
            data = await self.packets.get()
            if data[1] != SEALED:
                self.log(f"unexpected packet {data[1]}")
                continue
            plain = self.session.receiving.decrypt(b"W2I " + data[2:10], data[10:-4], data[:2])
            type, payload = struct.unpack_from(">H", plain, 2)[0], plain[12 + 8 * (plain[1] & 1):]
            self.received.append((type, payload))

    async def _write(self, kind, body):
        data, at, index = packet(kind, body), 0, 0
        while at < len(data):
            head = b"" if index else struct.pack(">I", len(data))
            part = data[at:at + self.size - 4 - len(head)]
            at += len(part)
            flags = (index == 0) | (at == len(data)) << 1
            await self.rx.write_value(struct.pack(">BBH", 0x10 | flags, self.sequence, index) + head + part, with_response=True)
            index += 1
        self.sequence = (self.sequence + 1) & 0xFF

    def _on_fragment(self, value):
        value = bytes(value)
        flags, body = value[0], value[4:]
        if flags & 1:
            self.expected, self.buffer, body = struct.unpack_from(">I", body)[0], b"", body[4:]
        self.buffer += body
        if flags & 2:
            assert len(self.buffer) == self.expected and struct.unpack(">I", self.buffer[-4:])[0] == zlib.crc32(self.buffer[:-4])
            self.packets.put_nowait(self.buffer)
