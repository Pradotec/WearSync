"""A computer that pairs with the watch and takes it as its Bluetooth keyboard and mouse."""

import asyncio

from bumble import hid
from bumble.core import BT_BR_EDR_TRANSPORT, BT_HUMAN_INTERFACE_DEVICE_SERVICE
from bumble.device import Device, DeviceConfiguration
from bumble.hci import Address
from bumble.keys import MemoryKeyStore
from bumble.pairing import PairingConfig, PairingDelegate
from bumble.sdp import SDP_ALL_ATTRIBUTES_RANGE, Client
from bumble.transport import open_transport

IPHONE = 0x5A020C  # the class of the fake iPhone, which is visible as well


class Computer:
    def __init__(self, log):
        self.log = log
        self.reports = []  # without the header of the transport

    async def start(self, transport):
        self.transport = await open_transport(transport)
        config = DeviceConfiguration(name="PC de test", address=Address("F0:AA:BB:CC:DD:01"), classic_enabled=True, le_enabled=False, class_of_device=0x2A010C)
        self.device = Device.from_config_with_hci(config, self.transport.source, self.transport.sink)
        self.device.keystore = MemoryKeyStore()
        self.device.pairing_config_factory = lambda connection: PairingConfig(
            sc=True, mitm=False, bonding=True, delegate=PairingDelegate(PairingDelegate.IoCapability.NO_OUTPUT_NO_INPUT))
        self.host = hid.Host(self.device)
        self.host.on("interrupt_data", self._on_report)
        await self.device.power_on()

    def _on_report(self, data):
        assert data[0] == 0xA1, data.hex()  # an input report
        self.reports.append(bytes(data[1:]))

    async def find_watch(self, timeout=60):
        found = asyncio.get_running_loop().create_future()

        def on_result(address, class_of_device, data, rssi):
            self.log(f"the computer sees a device of class {class_of_device:#x}")
            if class_of_device != IPHONE and not found.done():
                found.set_result(address)

        self.device.on("inquiry_result", on_result)
        await self.device.start_discovery()
        try:
            return await asyncio.wait_for(found, timeout)
        finally:
            await self.device.stop_discovery()

    async def pair(self, address):
        self.connection = await self.device.connect(address, transport=BT_BR_EDR_TRANSPORT)
        self.log("computer connected")
        await self.connection.authenticate()
        await self.connection.encrypt()
        self.log("computer paired")

    async def use_keyboard(self):
        client = Client(self.connection)
        await client.connect()
        found = await client.search_attributes([BT_HUMAN_INTERFACE_DEVICE_SERVICE], [SDP_ALL_ATTRIBUTES_RANGE])
        await client.disconnect()
        assert found, "the watch offers no keyboard"
        await self.host.connect_control_channel()
        await self.host.connect_interrupt_channel()
        self.log("the computer uses the watch as a keyboard")
