"""The classic Bluetooth side of an iPhone: phone calls for a hands-free device, the phone book, and messages.

As with the rest of the fake iPhone, this follows the public profiles (HFP, PBAP and MAP). It carries no sound.
"""

import asyncio
import re
import struct

from bumble import hfp, rfcomm
from bumble.core import BT_BR_EDR_TRANSPORT, UUID

PHONE_BOOK = UUID.from_16_bits(0x112F)
MESSAGES = UUID.from_16_bits(0x1132)
CONTACTS = """BEGIN:VCARD
VERSION:3.0
FN:Élodie Martin
N:Martin;Élodie;;;
TEL;TYPE=CELL:+33 (0)6 12 34 56 78
TEL;TYPE=WORK:01 44 55 66 77
END:VCARD
BEGIN:VCARD
VERSION:3.0
FN:Paul Durand
N:Durand;Paul;;;
TEL;TYPE=HOME:0155555555
END:VCARD
"""
RECENTS = """BEGIN:VCARD
VERSION:3.0
FN:Tante Jeanne
N:Jeanne;Tante;;;
TEL;TYPE=CELL:0611223344
X-IRMC-CALL-DATETIME;TYPE=MISSED:20261223T120000
END:VCARD
"""


class IphoneCalls:
    def __init__(self, device, log):
        self.device = device
        self.log = log
        self.dialled = []
        self.hung_up = 0
        self.read = []
        self.messages = []  # (address, text)
        self.outgoing = b""
        self.ready = asyncio.Event()
        device.on("connection", self._on_connection)
        self.server = server = rfcomm.Server(device)
        book = server.listen(self._on_book)
        gateway = server.listen(self._on_gateway)
        messages = server.listen(self._on_book)
        device.sdp_service_records = {
            0x10001: rfcomm.make_service_sdp_records(0x10001, book, PHONE_BOOK),
            0x10002: hfp.make_ag_sdp_records(0x10002, gateway, self._configuration()),
            0x10003: rfcomm.make_service_sdp_records(0x10003, messages, MESSAGES),
        }

    @staticmethod
    def _configuration():
        state = hfp.AgIndicatorState
        service = state.service()
        service.current_status = 1
        return hfp.AgConfiguration(
            supported_ag_features=[hfp.AgFeature.ENHANCED_CALL_STATUS, hfp.AgFeature.REJECT_CALL],
            supported_ag_indicators=[state.call(), state.callsetup(), state.callheld(), service, state.signal(), state.roam(), state.battchg()],
            supported_hf_indicators=[], supported_ag_call_hold_operations=[], supported_audio_codecs=[hfp.AudioCodec.CVSD],
        )

    async def connect(self, watch):
        """What a tap on the watch does in the iPhone's Bluetooth settings."""
        try:
            await asyncio.wait_for(self.ready.wait(), 8)
            self.log("the watch connected by itself for calls")
            return
        except TimeoutError:
            pass
        connection = self._classic() or await self.device.connect(watch, transport=BT_BR_EDR_TRANSPORT)
        self.log("classic link open")
        await connection.authenticate()
        await connection.encrypt()
        self.log("classic link encrypted, with the key made from the Bluetooth LE bond")
        # The watch may connect by itself once the link is there.
        try:
            await asyncio.wait_for(self.ready.wait(), 5)
            return
        except TimeoutError:
            pass
        record = await hfp.find_hf_sdp_record(connection)
        if not record:
            raise AssertionError("the watch is not a hands-free device")
        self.log(f"the watch is a hands-free device: {record}")
        multiplexer = await rfcomm.Client(connection).start()
        self._serve(multiplexer)
        self._on_gateway(await multiplexer.open_dlc(record[0]))
        await asyncio.wait_for(self.ready.wait(), 20)

    def _serve(self, multiplexer):
        """The watch opens the phone book on the link that the iPhone made for calls. Bumble only serves the links made to it."""
        others = multiplexer.on_mcc_pn

        def on_mcc_pn(command, pn):
            channel = pn.dlci >> 1
            if not command or not pn.dlci & 1 or not (parameters := self.server.accept_dlc(channel)):
                return others(command, pn)
            dlc = rfcomm.DLC(multiplexer, pn.dlci, pn.max_frame_size, pn.initial_credits, *parameters)
            multiplexer.dlcs[pn.dlci] = dlc
            dlc.on(dlc.EVENT_OPEN, lambda: self.server.acceptors[channel](dlc))
            dlc.accept()

        multiplexer.on_mcc_pn = on_mcc_pn

    def _classic(self):
        return next((c for c in self.device.connections.values() if c.transport == BT_BR_EDR_TRANSPORT), None)

    def _on_connection(self, connection):
        if connection.transport == BT_BR_EDR_TRANSPORT:
            connection.on("disconnection", self._on_disconnection)

    def _on_disconnection(self, reason):
        self.log(f"classic disconnected: {reason:#x}")
        self.ready.clear()

    # Calls

    def _on_gateway(self, channel):
        self.log("hands-free channel open")
        self.gateway = gateway = hfp.AgProtocol(channel, self._configuration())
        gateway.on("slc_complete", self._on_ready)
        gateway.on("dial", self._on_dial)
        gateway.on("hang_up", self._on_hang_up)

    def _on_ready(self):
        self.log("hands-free ready")
        self.ready.set()

    def _on_dial(self, number):
        self.log(f"the watch dials {number}")
        self.dialled.append(number.rstrip(";"))
        asyncio.ensure_future(self._call(number.rstrip(";")))

    async def _call(self, number):
        def status(value):
            self.gateway.calls = [hfp.CallInfo(1, hfp.CallInfoDirection.MOBILE_ORIGINATED_CALL, value, hfp.CallInfoMode.VOICE,
                                               hfp.CallInfoMultiParty.NOT_IN_CONFERENCE, number, 129)]

        status(hfp.CallInfoStatus.DIALING)
        self.gateway.update_ag_indicator(hfp.AgIndicator.CALL_SETUP, 2)
        await asyncio.sleep(1)
        status(hfp.CallInfoStatus.ALERTING)
        self.gateway.update_ag_indicator(hfp.AgIndicator.CALL_SETUP, 3)
        await asyncio.sleep(2)
        status(hfp.CallInfoStatus.ACTIVE)
        self.gateway.update_ag_indicator(hfp.AgIndicator.CALL, 1)
        self.gateway.update_ag_indicator(hfp.AgIndicator.CALL_SETUP, 0)

    def _on_hang_up(self):
        self.log("the watch hangs up")
        self.hung_up += 1
        self.end()

    def end(self):
        self.gateway.calls = []
        self.gateway.update_ag_indicator(hfp.AgIndicator.CALL, 0)
        self.gateway.update_ag_indicator(hfp.AgIndicator.CALL_SETUP, 0)

    # Phone book and messages, over OBEX

    def _on_book(self, channel):
        received = bytearray()

        def on_data(data):
            received.extend(data)
            while len(received) >= 3 and len(received) >= (length := struct.unpack_from(">H", received, 1)[0]):
                packet = bytes(received[:length])
                del received[:length]
                channel.write(self._answer(packet))

        channel.sink = on_data

    @staticmethod
    def _body(packet):
        at = 3
        while at < len(packet):
            kind = packet[at]
            size = {0x80: 2, 0xC0: 5}.get(kind & 0xC0) or struct.unpack_from(">H", packet, at + 1)[0]
            if kind in (0x48, 0x49):
                return packet[at + 3:at + size]
            at += size
        return b""

    def _answer(self, packet):
        def answer(code, content=b""):
            return struct.pack(">BH", code, 3 + len(content)) + content

        if packet[0] == 0x80:
            return answer(0xA0, bytes([0x10, 0]) + struct.pack(">H", 0x3FFE) + b"\xcb\0\0\0\1")
        if packet[0] in (0x02, 0x82):
            self.outgoing += self._body(packet)
            if packet[0] == 0x02:
                return answer(0x90)
            message, self.outgoing = self.outgoing.decode(), b""
            sent = re.search(r"(?:TEL|EMAIL):(.*?)\r\n.*BEGIN:MSG\r\n(.*)\r\nEND:MSG", message, re.DOTALL)
            self.log(f"the watch sends {sent.groups()}")
            self.messages.append(sent.groups())
            return answer(0xA0)
        if packet[0] != 0x83:
            return answer(0xA0)
        name = "cch.vcf" if "cch.vcf".encode("utf-16-be") in packet else "pb.vcf"
        self.log(f"the watch reads {name}")
        self.read.append(name)
        body = (RECENTS if name == "cch.vcf" else CONTACTS).replace("\n", "\r\n").encode()
        return answer(0xA0, struct.pack(">BH", 0x49, 3 + len(body)) + body)
