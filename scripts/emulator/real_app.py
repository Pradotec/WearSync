"""The iPhone app's own Swift code (see peer/), with this script in the place of CoreBluetooth."""

import asyncio

from bumble.device import Peer

from iphone_app import INFO, RX, SERVICE, TX


class RealApp:
    def __init__(self, log, program="/tmp/peer"):
        self.log, self.program = log, program
        self.events = []  # every line but the packets
        self.outgoing = asyncio.Queue()
        self.sent = 0

    async def launch(self):
        self.process = await asyncio.create_subprocess_exec(
            self.program, stdin=asyncio.subprocess.PIPE, stdout=asyncio.subprocess.PIPE, limit=1 << 20)
        self.tasks = [asyncio.ensure_future(self._read()), asyncio.ensure_future(self._write())]

    async def connect(self, connection):
        """The order of WatchLink: discover, read INFO, subscribe, then the handshake."""
        while not self.outgoing.empty():
            self.outgoing.get_nowait()
        peer = Peer(connection)
        service = (await peer.discover_service(SERVICE))[0]
        await peer.discover_characteristics(service=service)
        found = {characteristic.uuid: characteristic for characteristic in service.characteristics}
        assert bytes(await found[INFO].read_value())[:2] == b"\x01\x01"
        self.rx = found[RX]
        await found[TX].subscribe(lambda value: self.command(f"rx {bytes(value).hex()}"))
        # What iOS answers for maximumWriteValueLength: beyond 512 here, which the app itself must bound.
        self.command(f"start {connection.att_mtu - 3}")

    def command(self, line):
        self.process.stdin.write(line.encode() + b"\n")

    def last(self, word):
        return next((line for line in reversed(self.events) if line.startswith(word)), None)

    async def _read(self):
        while line := (await self.process.stdout.readline()).decode().strip():
            if line.startswith("tx "):
                self.outgoing.put_nowait(bytes.fromhex(line[3:]))
            else:
                self.log(f"iPhone code: {line[:300]}")
                self.events.append(line)

    async def _write(self):
        while True:
            fragment = await self.outgoing.get()
            assert len(fragment) <= 512, "longer than Bluetooth allows"
            try:
                await self.rx.write_value(fragment, with_response=True)
                self.sent += len(fragment)
            except Exception as error:  # the link was cut
                self.log(f"not written: {type(error).__name__}")
