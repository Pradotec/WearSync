"""The Bluetooth side of an iPhone, for testing the watch app: it connects to the watch, bonds, and offers ANCS and AMS.

It runs on Bumble, against the virtual radio of the Android emulator. It behaves as Apple documents ANCS and AMS, which
is not a proof that a real iPhone behaves the same.
"""

import asyncio
import struct
from dataclasses import dataclass

from bumble.att import ATT_Error
from bumble.core import AdvertisingData
from bumble.device import Device, DeviceConfiguration
from bumble.gatt import Characteristic, CharacteristicValue, Service
from bumble.hci import Address
from bumble.keys import MemoryKeyStore
from bumble.pairing import PairingConfig, PairingDelegate
from bumble.transport import open_transport

from iphone_calls import IphoneCalls

WEARSYNC = bytes.fromhex("575300016B1F4E0B9C5A2D7E8F3A1C40")[::-1]
ANCS = "7905F431-B5CE-4E99-A40F-4B1E122D00D0"
AMS = "89D3502B-0F36-433A-8EF4-C502AD55F8DC"
APP_NAMES = {"com.apple.MobileSMS": "Messages", "com.apple.mobilephone": "Téléphone", "net.whatsapp.WhatsApp": "WhatsApp",
             "com.apple.mobilemail": "Mail", "com.microsoft.Office.Outlook": "Outlook", "com.google.Gmail": "Gmail",
             "com.anthropic.claude": "Claude", "com.apple.Passbook": "Cartes"}

NOTIFY = Characteristic.Properties.NOTIFY
WRITE = Characteristic.Properties.WRITE
READ = Characteristic.Properties.READ
ENCRYPTED = Characteristic.READ_REQUIRES_ENCRYPTION | Characteristic.WRITE_REQUIRES_ENCRYPTION
ACCESS = Characteristic.READABLE | Characteristic.WRITEABLE | ENCRYPTED


@dataclass
class Notification:
    app: str
    title: str
    message: str
    subtitle: str = ""
    category: int = 4
    positive: str | None = None
    negative: str | None = "Effacer"
    pre_existing: bool = False

    @property
    def flags(self):
        return (0x04 if self.pre_existing else 0) | (0x08 if self.positive else 0) | (0x10 if self.negative else 0)

    def attribute(self, identifier):
        return {
            0: self.app, 1: self.title, 2: self.subtitle, 3: self.message, 4: str(len(self.message.encode())),
            5: "20261223T120000", 6: self.positive or "", 7: self.negative or "",
        }.get(identifier, "")


class FakeIphone:
    def __init__(self, log):
        self.log = log
        self.connection = None
        self.shown: dict[int, Notification] = {}
        self.actions = []  # (uid, positive)
        self.media_commands = []
        self.media = {}
        self.media_choice = None
        self.next_uid = 1
        self.oversized = False
        self.subscribed = asyncio.Event()
        self.media_registered = asyncio.Event()
        self.known = None

    async def start(self, transport):
        self.transport = await open_transport(transport)
        config = DeviceConfiguration(name="iPhone de test", address=Address("F0:12:34:56:78:9A"), le_privacy_enabled=True,
                                     irk=bytes(range(1, 17)), classic_enabled=True, class_of_device=0x5A020C)
        self.device = Device.from_config_with_hci(config, self.transport.source, self.transport.sink)
        self.device.keystore = MemoryKeyStore()
        # An iPhone shows its permanent address once bonded, and random ones in the air.
        # The bond also makes the key of the classic link, for calls.
        keys = PairingDelegate.DEFAULT_KEY_DISTRIBUTION | PairingDelegate.KeyDistribution.DISTRIBUTE_LINK_KEY
        self.device.pairing_config_factory = lambda connection: PairingConfig(
            sc=True, mitm=False, bonding=True, delegate=PairingDelegate(PairingDelegate.IoCapability.NO_OUTPUT_NO_INPUT, keys, keys),
            identity_address_type=PairingConfig.AddressType.PUBLIC,
        )
        self._add_services()
        self.calls = IphoneCalls(self.device, self.log)
        await self.device.power_on()

    def _add_services(self):
        def value(write):
            return CharacteristicValue(read=lambda connection: b"", write=write)

        self.notification_source = Characteristic("9FBF120D-6301-42D9-8C58-25E699A21DBD", NOTIFY, ACCESS, b"")
        self.data_source = Characteristic("22EAC6E9-24D6-4BB5-BE44-B36ACE7C7BFB", NOTIFY, ACCESS, b"")
        control = Characteristic("69D1D8F3-45E1-49A8-9821-9BBDFDAAD9D9", WRITE, ACCESS, value(self._on_control))
        self.notification_source.on("subscription", self._on_subscription)

        self.media_command = Characteristic("9B3C81D8-57B1-4A8A-B8DF-0E56F7CA51C2", WRITE | NOTIFY, ACCESS, value(self._on_media))
        self.entity_update = Characteristic("2F7CABCE-808D-411F-9A0C-BB92BA96C102", WRITE | NOTIFY, ACCESS, value(self._on_entity))
        entity_attribute = Characteristic("C6B2F38C-23AB-46D8-A6AB-A3A870BBD5D7", WRITE | READ, ACCESS, CharacteristicValue(read=self._read_media, write=self._choose_media))

        self.battery = Characteristic("2A19", READ | NOTIFY, ACCESS, bytes([77]))
        self.device.add_services([
            Service(ANCS, [self.notification_source, control, self.data_source]),
            Service(AMS, [self.media_command, self.entity_update, entity_attribute]),
            Service("180F", [self.battery]),
        ])

    # Connecting

    async def find_watch(self, timeout=30):
        found = asyncio.get_running_loop().create_future()

        def on_advertisement(advertisement):
            data = bytes(advertisement.data)
            if (WEARSYNC in data or bytes.fromhex(ANCS.replace("-", ""))[::-1] in data) and not found.done():
                found.set_result((advertisement.address, advertisement.data.get(AdvertisingData.COMPLETE_LOCAL_NAME)))

        self.device.on("advertisement", on_advertisement)
        await self.device.start_scanning(active=True)
        try:
            return await asyncio.wait_for(found, timeout)
        finally:
            await self.device.stop_scanning()
            self.device.remove_listener("advertisement", on_advertisement)

    async def connect(self):
        address, name = await self.find_watch()
        self.log(f"watch found, name={name}")
        self.subscribed.clear()
        self.media_registered.clear()
        connection = await self.device.connect(address)
        self.connection = connection
        connection.on("disconnection", lambda reason: self.log(f"disconnected: {reason:#x}"))
        connection.on("pairing", lambda keys: self.log("bonded"))
        connection.on("pairing_failure", lambda reason: self.log(f"bonding failed: {reason}"))
        connection.on("security_request", lambda _: asyncio.ensure_future(self._secure("the watch asked")))
        if self.known:
            connection.peer_address = self.known
            await self._secure("known watch")

    async def _secure(self, why):
        self.log(f"securing the link: {why}")
        if self.known:
            await self.connection.encrypt()
        else:
            await self.connection.pair()
            self.known = Address((await self.device.keystore.get_all())[0][0])

    async def disconnect(self):
        await self.connection.disconnect()
        self.connection = None

    # ANCS

    def _on_subscription(self, connection, notify, indicate):
        if not notify:
            return
        self.log("notifications subscribed")
        self.subscribed.set()
        asyncio.ensure_future(self._replay())

    async def _replay(self):
        for uid, notification in list(self.shown.items()):
            notification.pre_existing = True
            await self._announce(0, uid, notification)

    async def _announce(self, event, uid, notification):
        value = struct.pack("<BBBBI", event, notification.flags, notification.category, 1, uid)
        await self.device.notify_subscriber(self.connection, self.notification_source, value)

    async def post(self, notification):
        uid = self.next_uid
        self.next_uid += 1
        self.shown[uid] = notification
        if self.connection:
            await self._announce(0, uid, notification)
        return uid

    async def remove(self, uid):
        notification = self.shown.pop(uid)
        if self.connection:
            await self._announce(2, uid, notification)

    def _on_control(self, connection, value):
        command = value[0]
        if command == 0:
            uid = struct.unpack_from("<I", value, 1)[0]
            notification = self.shown.get(uid)
            if notification is None:
                raise ATT_Error(0xA2)
            response = bytearray(value[:5])
            at = 5
            while at < len(value):
                identifier = value[at]
                at += 1
                text = notification.attribute(identifier).encode()
                if identifier in (1, 2, 3):
                    text = text[: struct.unpack_from("<H", value, at)[0]]
                    at += 2
                response += struct.pack("<BH", identifier, len(text)) + text
        elif command == 1:
            app = value[1:value.index(0, 1)].decode()
            name = APP_NAMES.get(app, app).encode()
            response = value[: len(app) + 2] + struct.pack("<BH", 0, len(name)) + name
        elif command == 2:
            uid, action = struct.unpack_from("<IB", value, 1)
            self.log(f"action {action} on {uid}")
            self.actions.append((uid, action == 0))
            if uid in self.shown:
                asyncio.ensure_future(self.remove(uid))
            return
        else:
            raise ATT_Error(0xA0)
        asyncio.ensure_future(self._respond(bytes(response)))

    async def _respond(self, response):
        # Whether iOS goes beyond 512 bytes, the longest value Bluetooth allows and Android accepts, is not known.
        size = self.connection.att_mtu - 3 if self.oversized else min(self.connection.att_mtu - 3, 512)
        for at in range(0, len(response), size):
            await self.device.notify_subscriber(self.connection, self.data_source, response[at:at + size])

    # AMS

    def _on_media(self, connection, value):
        self.log(f"media command {value[0]}")
        self.media_commands.append(value[0])

    def _on_entity(self, connection, value):
        self.log(f"media entity {value[0]} registered")
        if value[0] == 2:
            self.media_registered.set()

    def _choose_media(self, connection, value):
        self.media_choice = tuple(value[:2])

    def _read_media(self, connection):
        return self.media.get(self.media_choice, "").encode()

    async def play(self, artist, title):
        await self.device.notify_subscriber(self.connection, self.media_command, bytes(range(7)))
        for entity, attribute, text in ((0, 0, "Musique"), (0, 1, "1,1.0,12.5"), (2, 0, artist), (2, 2, title), (2, 3, "200.0")):
            self.media[entity, attribute] = text
            await self.device.notify_subscriber(self.connection, self.entity_update, bytes([entity, attribute, 0]) + text.encode())
