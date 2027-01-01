"""Drives the real watch app in a Wear OS emulator, with a fake iPhone on its virtual Bluetooth.

Usage: run.py <apk> <folder for screenshots and logs> [everyday|calls]
"""

import asyncio
import pathlib
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ElementTree

import iphone_app
import real_app
from computer import Computer
from fake_iphone import FakeIphone, Notification

PACKAGE = "com.pradotec.wearsync"
PERMISSIONS = ["BLUETOOTH_CONNECT", "BLUETOOTH_ADVERTISE", "POST_NOTIFICATIONS", "READ_PHONE_STATE", "ANSWER_PHONE_CALLS", "CALL_PHONE",
               "ACTIVITY_RECOGNITION", "health.READ_HEART_RATE", "ACCESS_COARSE_LOCATION", "ACCESS_FINE_LOCATION"]
apk, output = sys.argv[1], pathlib.Path(sys.argv[2])
part = sys.argv[3] if len(sys.argv) > 3 else "everyday"
output.mkdir(parents=True, exist_ok=True)
started = time.monotonic()


def log(text):
    print(f"[{time.monotonic() - started:6.1f}] {text}", flush=True)


def adb(*arguments, check=True):
    return subprocess.run(["adb", *arguments], check=check, capture_output=True, timeout=60).stdout


def shell(command, check=True):
    return adb("shell", command, check=check).decode(errors="replace")


async def aside(function, *arguments):
    """adb must not block the Bluetooth side."""
    return await asyncio.to_thread(function, *arguments)


def screenshot(name):
    (output / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p"))


def screen():
    """What is on screen: a list of (text, x, y)."""
    shell("uiautomator dump /data/local/tmp/ui.xml", check=False)
    dump = shell("cat /data/local/tmp/ui.xml", check=False)
    try:
        root = ElementTree.fromstring(dump)
    except ElementTree.ParseError:
        return []
    found = []
    for node in root.iter("node"):
        # Non-breaking spaces of the French text, written as plain ones in this script.
        text = (node.get("text") or node.get("content-desc") or "").replace("\u00a0", " ")
        if text:
            left, top, right, bottom = map(int, re.findall(r"-?\d+", node.get("bounds")))
            found.append((text, (left + right) // 2, (top + bottom) // 2))
    return found


def alive():
    return shell(f"pidof {PACKAGE}", check=False).strip()


async def until(what, condition, timeout=30):
    """Waits for a condition, which may be a plain function run beside the event loop."""
    end = time.monotonic() + timeout
    while True:
        result = await aside(condition)
        if result:
            log(f"ok: {what}")
            return result
        if time.monotonic() > end:
            await aside(screenshot, "failure")
            raise AssertionError(f"not reached: {what}. On screen: {[text for text, *_ in await aside(screen)]}")
        await asyncio.sleep(0.5)


async def see(text, timeout=30):
    return await until(f"« {text} » on screen", lambda: next((s for s in screen() if text in s[0]), None), timeout)


async def scroll_to(text, scrolls=6):
    for _ in range(scrolls):
        if any(text in shown and y < 380 for shown, _, y in await aside(screen)):
            return
        await aside(shell, "input swipe 227 320 227 170 400")
        await asyncio.sleep(1)
    await see(text, 1)


async def tap(text, scrolls=6, exact=False):
    for _ in range(scrolls):
        found = [s for s in await aside(screen) if (text == s[0] if exact else text in s[0])]
        # An exact text is a key: the number typed so far, above the keys, may be the same.
        target = found[-1 if exact else 0] if found else None
        if target and (exact or 40 < target[2] < 414):
            log(f"tap « {text} »")
            await aside(shell, f"input tap {target[1]} {target[2]}")
            await asyncio.sleep(1)
            return
        await aside(shell, "input swipe 227 320 227 170 400")
        await asyncio.sleep(1)
    await aside(screenshot, "failure")
    raise AssertionError(f"no « {text} » to tap. On screen: {[t for t, *_ in await aside(screen)]}")


async def open_home():
    """A new start of the app's screen, whatever was open. The service goes on."""
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity")


async def accept_bonding():
    """The watch's own Bluetooth dialog, as the user sees it."""
    await until("the watch asks to accept the bond", lambda: "BluetoothPairing" in shell("dumpsys activity activities | grep -m1 topResumedActivity", False), 40)
    await asyncio.sleep(1)
    await aside(screenshot, "bonding")
    for _ in range(4):
        shown = await aside(screen)
        log(f"dialog: {shown}")
        accept = next((s for s in shown if re.fullmatch(r"(?i)(pair|ok|yes|accept|allow|confirm|done).*", s[0])), None)
        if accept:
            await aside(shell, f"input tap {accept[1]} {accept[2]}")
            return
        await aside(shell, "input swipe 227 320 227 170 300")
        await asyncio.sleep(0.5)
    raise AssertionError("no way to accept the bond")


def posted():
    """The app's notifications, as Android holds them."""
    dump = shell("dumpsys notification --noredact", check=False).replace("\u00a0", " ")
    return [part for part in dump.split("NotificationRecord(")[1:] if f"pkg={PACKAGE}" in part[:300]]


def is_posted(text):
    return any(text in part for part in posted())


def vibrations():
    """Those for the app's notifications. On Wear OS the system's interface makes them, and logs each one."""
    return {line for line in shell("logcat -d -s SysUI:I", False).splitlines() if "HapticEventLogger" in line and f"sp={PACKAGE}," in line}


def has_line():
    """Whether Android's phone system can call through the iPhone."""
    return "HfpClientConnectionService" in shell("dumpsys telecom", False)


async def pair(phone):
    # The app opens, in French.
    await aside(adb, "install", "-r", apk)
    for permission in PERMISSIONS:
        await aside(shell, f"pm grant {PACKAGE} android.permission.{permission}")
    await aside(shell, f"cmd locale set-app-locales {PACKAGE} --locales fr-FR", False)
    # The emulator sometimes starts without Bluetooth.
    await aside(shell, "cmd bluetooth_manager enable", False)
    await until("Bluetooth is on", lambda: shell("settings get global bluetooth_on").strip() == "1", 60)
    await aside(shell, "input keyevent KEYCODE_WAKEUP")
    await aside(shell, f"am start -W -n {PACKAGE}/.ui.MainActivity")
    await see("Non associé", 60)
    await aside(screenshot, "1-home")

    # Pairing without the iPhone app.
    await tap("Associer l’iPhone")
    await tap("Sans l’app iPhone")
    await phone.connect()
    await accept_bonding()
    await asyncio.wait_for(phone.subscribed.wait(), 60)
    log("ok: the watch bonded and subscribed to the notifications")
    await see("Connecté", 30)
    await aside(screenshot, "2-paired")


def watch_time():
    return int(shell("date +%s"))


async def answers(phone, app):
    """The user's own short answers, set on the iPhone."""
    await app.send(iphone_app.QUICK_REPLIES, iphone_app.strings(["Je pars du bureau", "Bisous"]))
    before = await aside(vibrations)
    message = await phone.post(Notification("com.apple.MobileSMS", "Hugo Petit", "Tu rentres quand ?"))
    await until("the question is posted", lambda: is_posted("Hugo Petit"))
    await until("it vibrates", lambda: vibrations() - before, 10)
    # The app's name replaces its identifier three seconds later.
    await asyncio.sleep(5)
    assert len(made := await aside(vibrations) - before) == 1, f"one message vibrates {len(made)} times"
    log("ok: only once")
    await open_home()
    await tap("Notifications")
    await tap("Hugo Petit")
    await tap("Répondre")
    await scroll_to("Je pars du bureau")
    await aside(screenshot, "18-answers")
    await open_home()
    await tap("Notifications")
    await tap("Hugo Petit")
    await tap("Silence 1 h")
    await see("ne vibre pas jusqu", 10)
    before = await aside(vibrations)
    muted = await phone.post(Notification("com.apple.MobileSMS", "Lina Morel", "Et moi ?"))
    await until("a message of the muted app is posted", lambda: is_posted("Lina Morel"))
    await asyncio.sleep(3)
    assert not (extra := await aside(vibrations) - before), f"a muted app vibrates: {extra}"
    log("ok: it does not vibrate")
    await phone.remove(muted)
    await phone.remove(message)


async def reminder(app):
    """A reminder made on the watch."""
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.AGENDA")
    await tap("Ajouter un rappel")
    await tap("Dicter ou écrire")
    await asyncio.sleep(2)
    await aside(screenshot, "23-input")
    # The first button is the keyboard, whose place depends on the watch.
    keyboard = next((s for s in await aside(screen) if re.search(r"(?i)keyboard|clavier", s[0])), None)
    log(f"input: {await aside(screen)}")
    assert keyboard, "no keyboard to write with"
    # Injected text first, then the keys on screen, as a finger does. The log tells which one the watch accepts.
    keys = [f"input tap {x} {y}" for x, y in ((417, 200), (43, 268), (333, 200), (322, 335))]
    for way, typing in (("text", ["input text Pain"]), ("keys", keys)):
        await aside(shell, f"input tap {keyboard[1]} {keyboard[2]}")
        await asyncio.sleep(3)
        for command in typing:
            await aside(shell, command)
        await asyncio.sleep(1)
        await aside(screenshot, f"24-keyboard-{way}")
        # The arrow that sends, which the screen reader of this script does not see.
        await aside(shell, "input tap 377 132")
        await asyncio.sleep(3)
        texts = [text for text, *_ in await aside(screen)]
        log(f"after typing with {way}: {texts}")
        if "Keyboard input" not in texts:
            break
    await tap("Demain à 9 h")
    title = b"\0\4Pain"
    sent = await until("the iPhone is asked to add the reminder", lambda: next((p for t, p in app.received if t == iphone_app.REMINDER_ADD), None), 10)
    assert sent[8:] == title and int.from_bytes(sent[:8]) > time.time() * 1000, sent
    await app.send(iphone_app.REMINDER_ADDED, b"\1")
    await see("Ajouté dans Rappels", 10)


async def low_battery(app):
    await app.send(iphone_app.BATTERY, bytes([20, 1]))
    await until("the watch warns of the iPhone's low battery", lambda: is_posted("Batterie de l’iPhone faible"), 10)
    await app.send(iphone_app.BATTERY, bytes([20, 2]))
    await until("charging takes the warning away", lambda: not is_posted("Batterie de l’iPhone faible"), 10)


async def heart():
    """With the measurements that Health Services invents."""
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.HEART")
    await until("the watch measures the heart", lambda: next((text for text, *_ in screen() if re.fullmatch(r"\d+ BPM", text)), None), 30)
    await aside(screenshot, "25-heart")


async def camera(app):
    """The iPhone's camera, seen and controlled from the watch."""
    def asked(command):
        return lambda: (iphone_app.CAMERA_COMMAND, command) in app.received

    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.CAMERA")
    await until("the watch asks for the camera", asked(b"\1\0"), 15)
    await app.send(iphone_app.CAMERA_STATUS, b"\0\0\0")
    await see("Ouvrez WearSync sur l’iPhone")
    await app.send(iphone_app.CAMERA_STATUS, b"\1\0\0")
    await until("the watch asks for a picture", lambda: any(type == iphone_app.CAMERA_FRAME_REQUEST for type, _ in app.received), 10)
    before = sum(type == iphone_app.CAMERA_FRAME_REQUEST for type, _ in app.received)
    await app.send(iphone_app.CAMERA_FRAME, iphone_app.picture())
    await see("Ce que voit l’appareil photo")
    await until("the watch asks for the next picture", lambda: sum(type == iphone_app.CAMERA_FRAME_REQUEST for type, _ in app.received) > before, 10)
    await aside(screenshot, "19-camera")
    await tap("Dans 3 secondes")
    await until("the iPhone is told to take a photo in 3 seconds", asked(b"\2\3"), 10)
    await app.send(iphone_app.CAMERA_STATUS, b"\1\0\1")
    await until("the watch says that the photo is saved", lambda: any("Photo enregistrée" in text for text, *_ in screen()), 10)
    await open_home()
    await until("the camera closes with the screen", asked(b"\4\0"), 10)


async def breathing():
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.BREATHE")
    await tap("1 min")
    await until("the session guides", lambda: any(text in ("Inspirez", "Expirez") for text, *_ in screen()), 15)
    await aside(screenshot, "20-breathe")
    await see("Bravo", 80)


async def sitting():
    """The clock jumps to the next day at 11:00, long after the last steps."""
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.HEALTH")
    await tap("Rappels de santé")
    await tap("Se lever")
    await aside(screenshot, "21-reminders")
    await aside(shell, "settings put global auto_time 0")
    now = await aside(watch_time)
    zone = await aside(shell, "date +%z")
    offset = int(zone.strip()[:3]) * 3600
    target = ((now + offset) // 86400 + 1) * 86400 + 11 * 3600 - offset
    assert not await aside(is_posted, "moment de bouger"), "reminded too early"
    log(await aside(shell, f"cmd alarm set-time {target}000", False))
    if abs(await aside(watch_time) - target) > 60:
        log(await aside(shell, f"su 0 date @{target}", False))
    await until("the watch's clock jumped", lambda: abs(watch_time() - target) < 120, 10)
    await until("the watch reminds to stand up", lambda: is_posted("moment de bouger"), 90)
    await aside(screenshot, "22-stand")


def own_vibrations():
    """What became of the vibrations that the app makes itself, oldest first."""
    lines = (line for line in shell("dumpsys vibrator_manager", False).splitlines() if PACKAGE in line and "usage:" in line)
    return [f"{fields[1].strip()}: {fields[2].strip()}, {re.search(r'usage: *([A-Z_]+)', line)[1]}" for line in lines if len(fields := line.split("|")) > 3]


def system_vibrations():
    """Those that Wear OS made for notifications, whoever posted them, also with the screen off."""
    return {line for line in shell("logcat -d -s VibratorManagerService:D", False).splitlines() if "Bypassing DND for vibrate" in line}


async def watch_face():
    """The home button opens the list of apps when the watch face is already there."""
    for _ in range(4):
        if any(text.startswith("Watch face") for text, *_ in await aside(screen)):
            return
        await aside(shell, "input keyevent KEYCODE_HOME")
        await asyncio.sleep(2)
    raise AssertionError(f"no watch face: {await aside(screen)}")


async def sleeping_call(phone, caller, rest):
    await aside(shell, "input keyevent KEYCODE_SLEEP")
    await until("the screen is off", lambda: "mWakefulness=Awake" not in shell("dumpsys power"), 10)
    await asyncio.sleep(rest)
    call = await phone.post(Notification("com.apple.mobilephone", caller, "Appel entrant", category=1, positive="Accepter", negative="Refuser"))
    await see(caller, 15)
    await phone.remove(call)
    await until("the call is gone", lambda: not is_posted(caller), 10)
    own = await aside(own_vibrations)
    log(f"vibration of the call: {own[-1:]}")
    assert own and "RINGTONE" in own[-1] and "ignored" not in own[-1], "the call did not vibrate"


async def recorded_seconds(least):
    """The screen is read too slowly to see every second."""
    times = lambda: (re.fullmatch(r"(\d+):(\d\d)", text) for text, *_ in screen())
    await until(f"{least} seconds are recorded", lambda: any(int(t[1]) * 60 + int(t[2]) >= least for t in times() if t), 20)


async def record(name):
    """A voice note of a few seconds, and the audio file once the iPhone has it."""
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.NOTES")
    await tap("Nouvelle note")
    await recorded_seconds(3)
    await aside(screenshot, name)
    await tap("Arrêter")
    await until("the note is kept", lambda: any(" · " in text for text, *_ in screen()), 10)


async def received_note(app, count):
    await until(f"the iPhone has {count} voice note(s)", lambda: sum(line.startswith("got note ") for line in app.events) == count, 30)
    duration, path = app.last("got note ")[9:].split(" ", 1)
    audio = pathlib.Path(path).read_bytes()
    (output / f"note-{count}.m4a").write_bytes(audio)
    log(f"voice note {count}: {duration} ms, {len(audio)} bytes")
    assert int(duration) >= 3000 and audio[4:8] == b"ftyp" and b"moov" in audio, audio[:40]


async def real_iphone_code(phone):
    """The iPhone app's own code pairs with the watch, shares everything, renews its keys and comes back."""
    app = real_app.RealApp(log)
    await app.launch()
    await open_home()
    await tap("Réglages", scrolls=12)
    await tap("Associer un autre iPhone")
    await app.connect(phone.connection)
    code = (await until("the iPhone shows a code", lambda: app.last("code "), 20))[5:]
    await see(f"{code[:3]} {code[3:]}")
    app.command("approve")
    await tap("Oui, associer")
    await until("both trust each other", lambda: app.last("open new"), 20)
    app.command("share")
    await until("the watch sent its check", lambda: app.last("got report"), 30)
    await until("everything is written", lambda: app.outgoing.empty(), 30)
    log(f"{app.sent} bytes to the watch")
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.AGENDA")
    await see("Rendez-vous 0", 15)
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.WEATHER")
    await see("Ressenti 11°", 15)
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.CARDS")
    await see("Marché", 15)
    # The home: what is touched reaches the iPhone, whose answer lights the button.
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.HOME")
    await see("Éteint", 15)
    await aside(screenshot, "70-home")
    await tap("Salon")
    await until("the iPhone got the command", lambda: app.last("got home light.salon main"), 10)
    await see("Allumé", 10)
    await scroll_to("Dehors", 6)
    await aside(screenshot, "71-home")
    await tap("Volet, Ouvrir")
    await until("the iPhone got the other one", lambda: app.last("got home cover.volet up"), 10)
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.WORKOUT")
    await tap("Itinéraire")
    await tap("Tour du lac")
    await see("Tour du lac", 10)
    await aside(screenshot, "72-route")
    # An assistant: a question among those offered, its answer, then one that fails.
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.ASSISTANTS")
    await see("ChatGPT", 10)
    await aside(screenshot, "90-assistants")
    await tap("Claude")
    await tap("Quel temps fera-t-il demain")
    await until("the iPhone got the question", lambda: app.last("got question Claude true Quel temps"), 15)
    await see("Oui, il fera beau demain", 10)
    await aside(screenshot, "91-answer")
    await tap("Dicter ou écrire")
    await tap("Une idée pour le dîner")
    await until("it goes on with the same conversation", lambda: app.last("got question Claude false Une idée"), 15)
    await see("plus de crédit", 10)
    await aside(screenshot, "92-no-credit")
    # Mail: read, answered, then archived.
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.MAIL")
    await see("La Banque", 15)
    await aside(screenshot, "93-mails")
    await tap("Camille Roux")
    await see("Le colis arrive demain", 10)
    await aside(screenshot, "94-mail")
    await tap("Répondre", exact=True)
    await tap("J'arrive")
    await until("the iPhone sends the answer", lambda: app.last("got mail reply gmail:1 J'arrive"), 15)
    await scroll_to("Archiver", 10)
    await aside(screenshot, "95-actions")
    await tap("Archiver")
    await until("the iPhone archives it", lambda: app.last("got mail action gmail:1 archive"), 10)
    await see("La Banque", 10)
    # A voice note, copied at once, then played.
    await aside(shell, f"pm grant {PACKAGE} android.permission.RECORD_AUDIO")
    await record("73-recording")
    await received_note(app, 1)
    await see("sur l’iPhone", 10)
    await aside(screenshot, "74-notes")
    await tap("sur l’iPhone")
    await tap("Écouter")
    await see("Arrêter", 5)
    await until("it was played to its end", lambda: any("Écouter" in text for text, *_ in screen()), 20)
    await aside(screenshot, "75-note")
    # The second factors: hidden without a lock, then the same as the iPhone's for the same moment.
    codes = f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.LOGIN_CODES"
    await aside(shell, codes)
    await see("Mettez un verrouillage", 15)
    log((await aside(shell, "locksettings set-pin 1357")).strip())
    try:
        await see("Exemple", 15)
        for _ in range(3):  # a code may change between the two readings
            shown = next(text for text, *_ in await aside(screen) if re.fullmatch(r"\d{3} \d{3}", text))
            app.command(f"login {await aside(watch_time)}")
            await asyncio.sleep(1)
            if same := app.last("login ")[6:] == shown.replace(" ", ""):
                break
        assert same, f"the watch shows {shown}, the iPhone {app.last('login ')}"
        log("ok: the watch and the iPhone give the same login code")
    finally:
        await aside(shell, "locksettings clear --old 1357")
    app.command("rotate")
    await until("the keys were renewed", lambda: app.events.count("open known") == 1, 20)
    app.command("ping 0102")
    await until("the watch still answers", lambda: app.last("got pong 0102"), 10)

    # Out of range, then back: without any code this time.
    await phone.disconnect()
    await asyncio.sleep(3)
    # Recorded far from the iPhone, and ended by leaving the screen.
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.NOTES")
    await tap("Nouvelle note")
    await recorded_seconds(3)
    await open_home()
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.NOTES")
    await see("attend l’iPhone", 10)
    await aside(screenshot, "76-waiting")
    phone.subscribed.clear()
    await phone.connect()
    await asyncio.wait_for(phone.subscribed.wait(), 60)
    await app.connect(phone.connection)
    await until("they know each other again", lambda: app.events.count("open known") == 2, 30)
    app.command("ping 0304")
    await until("the watch answers", lambda: app.last("got pong 0304"), 10)
    await received_note(app, 2)
    assert not (wrong := [line for line in app.events if line.startswith(("error", "failed"))]), wrong


async def strength(phone):
    """Sets, and the rest between them, whose end is announced with the screen off."""
    for action in ("USE_SYNTHETIC_PROVIDERS", "synthetic.user.START_RUNNING"):
        await aside(shell, f"am broadcast -a whs.{action} com.google.android.wearable.healthservices", False)
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.WORKOUT")
    await tap("Musculation", scrolls=12)
    await until("the workout runs", lambda: any(text == "Pause" for text, *_ in screen()), 30)
    await tap("Série terminée")
    await see("Repos 0", 10)
    await aside(screenshot, "35-rest")
    before = await aside(system_vibrations)
    await aside(shell, "input keyevent KEYCODE_SLEEP")
    await until("the rest is over", lambda: is_posted("Repos terminé"), 110)
    await until("it vibrates", lambda: system_vibrations() - before, 10)
    await aside(shell, "input keyevent KEYCODE_WAKEUP")
    await see("Séries : 1", 20)
    log(f"on screen: {[text for text, *_ in await aside(screen)]}")
    await aside(screenshot, "36-sets")


async def everyday_apps(phone):
    """Mail and other apps: iOS sends them all the same way, and mail puts its subject in a field of its own."""
    samples = [
        Notification("com.apple.mobilemail", "Camille Roux", "Bonjour, voici le compte rendu de lundi.", subtitle="Compte rendu", category=6, positive="Marquer comme lu", negative="Archiver"),
        Notification("com.microsoft.Office.Outlook", "Service RH", "Votre bulletin est disponible.", subtitle="Bulletin de paie", category=6),
        Notification("com.google.Gmail", "La Poste", "Votre colis arrive demain.", subtitle="Livraison", category=6),
        Notification("com.anthropic.claude", "Claude Code", "La tâche est terminée."),
        Notification("com.apple.Passbook", "Boulangerie", "4,20 €", category=9),
    ]
    for sample in samples:
        identifier = await phone.post(sample)
        await until(f"« {sample.title} » is posted", lambda: is_posted(sample.title) and is_posted(sample.message) and is_posted(sample.subtitle), 15)
        await asyncio.sleep(3)
        await open_home()
        await tap("Notifications")
        await tap(sample.title)
        await see(sample.message, 10)
        texts = [text for text, *_ in await aside(screen)]
        log(f"{sample.app}: {texts}")
        await aside(screenshot, f"40-{sample.app.split('.')[-1]}")
        if sample.positive:
            await tap(sample.negative)
            await until("the iPhone got the action", lambda: (identifier, False) in phone.actions, 10)
        else:
            await phone.remove(identifier)
        await until("it is gone", lambda: not is_posted(sample.title), 10)

    # Someone who never clears anything: Android keeps 50 notifications of an app, and refuses the next ones.
    pile = [await phone.post(Notification("com.apple.MobileSMS", f"Message {number}", "Rien d’urgent")) for number in range(60)]
    await until("the last of 60 messages is posted", lambda: is_posted("Message 59"), 60)
    assert not await aside(is_posted, "Message 0"), "the oldest did not make room"
    call = await phone.post(Notification("com.apple.mobilephone", "Élodie Martin", "Appel entrant", category=1, positive="Répondre", negative="Refuser"))
    await until("a call still gets through", lambda: is_posted("Élodie Martin"), 15)
    await phone.remove(call)
    for identifier in pile:
        await phone.remove(identifier)
    await until("all are gone", lambda: not is_posted("Message "), 30)


async def announced_calls(phone):
    """Received calls, at rest and over other apps."""
    await asyncio.sleep(5)
    await aside(shell, "input keyevent KEYCODE_WAKEUP")
    # Wear OS may lose a call that arrives as its ambient mode starts or ends, so at several moments.
    for number, rest in enumerate((0, 0.2, 0.5, 1, 4)):
        await watch_face()
        await sleeping_call(phone, f"Appelant {number}", rest)

    # A message on screen gives way to a call that comes just after it, whether or not older ones are there too.
    for older in (False, True):
        await watch_face()
        messages = [await phone.post(Notification("com.apple.MobileSMS", "Ancien", "Plus tôt"))] if older else []
        if older:
            await asyncio.sleep(16)
            await watch_face()
        messages.append(await phone.post(Notification("com.apple.MobileSMS", "Bavard", "Un message qui reste à l’écran")))
        await see("Bavard", 15)
        call = await phone.post(Notification("com.apple.mobilephone", "Après message", "Appel entrant", category=1, positive="Accepter", negative="Refuser"))
        await see("Après message", 15)
        await aside(screenshot, f"3-after-message-{older}")
        await phone.remove(call)
        await until("the message is back", lambda: is_posted("Bavard"), 10)
        for message in messages:
            await phone.remove(message)
        await until("all are gone", lambda: not is_posted("Après message") and not is_posted("Bavard"), 10)

    # Over another app, what Wear OS shows by itself is measured. With the permission to cover other apps, which only
    # adb can give on Wear OS, WearSync opens its call screen.
    for allowed in (False, True):
        await aside(shell, f"appops set {PACKAGE} SYSTEM_ALERT_WINDOW {'allow' if allowed else 'default'}")
        for place in ("list", "settings"):
            for asleep in (False, True):
                await aside(shell, "input keyevent KEYCODE_WAKEUP")
                await watch_face()
                await aside(shell, "input keyevent KEYCODE_HOME" if place == "list" else "am start -W -a android.settings.SETTINGS")
                await asyncio.sleep(1)
                if asleep:
                    await aside(shell, "input keyevent KEYCODE_SLEEP")
                    await asyncio.sleep(4)
                call = await phone.post(Notification("com.apple.mobilephone", "Dessus", "Appel entrant", category=1, positive="Accepter", negative="Refuser"))
                name = f"{place}{', at rest' if asleep else ''}{', allowed' if allowed else ''}"
                if allowed:
                    await see("Dessus", 15)
                else:
                    await asyncio.sleep(4)
                    await aside(screenshot, f"3-over-{name.replace(', ', '-').replace(' ', '-')}-early")
                    log(f"over {name}: {[text for text, *_ in await aside(screen)][:4]}")
                await aside(screenshot, f"3-over-{name.replace(', ', '-').replace(' ', '-')}")
                if not allowed and not asleep:
                    # The only trace Wear OS shows is the icon of the app at the bottom, for some seconds.
                    await phone.remove(call)
                    await until("the call is gone", lambda: not is_posted("Dessus"), 10)
                    call = await phone.post(Notification("com.apple.mobilephone", "Dessus", "Appel entrant", category=1, positive="Accepter", negative="Refuser"))
                    await asyncio.sleep(2)
                    await aside(shell, "input tap 227 405")
                    await asyncio.sleep(3)
                    log(f"after a tap on the icon over {name}: {[text for text, *_ in await aside(screen)][:6]}")
                    await aside(screenshot, f"3-over-{place}-icon")
                if allowed and asleep:
                    await tap("Refuser")
                    await until("the iPhone got the refusal", lambda: (call, False) in phone.actions, 10)
                else:
                    await phone.remove(call)
                await until("the call is gone", lambda: not any("Dessus" in text for text, *_ in screen()), 10)
    await watch_face()
    await sleeping_call(phone, "Permis", 0.2)
    await sleeping_call(phone, "Permis", 4)
    await aside(shell, f"appops set {PACKAGE} SYSTEM_ALERT_WINDOW default")


async def long_workout(phone):
    """A run of more than a kilometre, with the heart zones."""
    for action in ("USE_SYNTHETIC_PROVIDERS", "synthetic.user.START_RUNNING"):
        await aside(shell, f"am broadcast -a whs.{action} com.google.android.wearable.healthservices", False)
    await aside(shell, f"am start -W -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.ACTIVITY")
    await tap("Objectifs")
    await tap("Régler mon maximum", scrolls=14)
    await see("Maximum : 185", 10)
    await aside(screenshot, "30-zones")
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.ACTIVITY")
    await tap("Objectifs")
    await scroll_to("Kilomètres annoncés", 12)
    if spoken := not any("pas de voix" in text for text, *_ in await aside(screen)):
        await tap("Kilomètres annoncés")
    log(f"the watch has a voice: {spoken}")
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.WORKOUT")
    await tap("Course")
    await until("the workout runs", lambda: any(text == "Pause" for text, *_ in screen()), 30)
    await asyncio.sleep(10)
    await aside(screenshot, "31-running")
    log(f"on screen: {[text for text, *_ in await aside(screen)]}")
    before = await aside(system_vibrations)
    # As on a wrist: the screen off for most of it.
    await aside(shell, "input keyevent KEYCODE_SLEEP")
    await until("the first kilometre", lambda: "workout: split 1" in shell("logcat -d -s WearSync:I"), 600)
    await until("it is announced", lambda: is_posted("Km 1"), 10)
    felt = await until("it vibrates", lambda: system_vibrations() - before, 10)
    log(f"vibration of the kilometre: {[line[:200] for line in felt]}")
    await aside(shell, "input keyevent KEYCODE_WAKEUP")
    await aside(screenshot, "31-again")
    await scroll_to("Km 1", 8)
    await aside(screenshot, "32-split")
    if spoken:
        await until("the voice spoke", lambda: "workout: spoken" in shell("logcat -d -s WearSync:I"), 20)
    log(f"on screen: {[text for text, *_ in await aside(screen)]}")
    # Back to the top, where the button is.
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.WORKOUT")
    for _ in range(4):  # the figures above the button move it
        await tap("Pause")
        await asyncio.sleep(3)
        if not any(text == "Pause" for text, *_ in await aside(screen)):
            break
    for _ in range(4):
        await tap("Terminer")
        await asyncio.sleep(4)
        if not any(text == "Terminer" for text, *_ in await aside(screen)):
            break
    await aside(screenshot, "33-zones")
    log(f"the end: {[text for text, *_ in await aside(screen)]}")
    await scroll_to("Km 1", 12)
    await aside(screenshot, "33-summary")
    log(f"the end: {[text for text, *_ in await aside(screen)]}")
    await tap("Terminé")
    # It is still there afterwards, and when the app starts again.
    await aside(shell, f"am force-stop {PACKAGE}")
    await aside(shell, f"am start -W -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.ACTIVITY")
    await tap("Ma semaine")
    await scroll_to("Course", 12)
    await tap("Course")
    await see("en moyenne", 10)
    await aside(screenshot, "34-past-workout")
    await scroll_to("Zone 2", 8)
    await scroll_to("Km 1", 8)
    await aside(screenshot, "35-past-details")


async def everyday(phone):
    opened = time.monotonic()
    # A message arrives, with several packets of text, and leaves.
    long = "Tu viens ce soir ? " + "Voici un long message. " * 30
    began = time.monotonic()
    message = await phone.post(Notification("com.apple.MobileSMS", "Élodie Martin", long))
    await until("the message is posted", lambda: is_posted("Élodie Martin"))
    log(f"after about {time.monotonic() - began:.1f} s, adb included")
    whatsapp = await phone.post(Notification("net.whatsapp.WhatsApp", "Paul", "Salut"))
    await until("a second app is posted", lambda: is_posted("Salut"))
    assert await aside(is_posted, "Répondre"), "a message has no reply action"
    phone.oversized = True
    oversized = await phone.post(Notification("net.whatsapp.WhatsApp", "Nora", "Début du message. " * 60))
    await until("a message in packets that Android discards is posted", lambda: is_posted("Nora") and is_posted("Début du message"))
    phone.oversized = False
    # Wear OS 7.1 keeps showing a message that goes away while its screen opens.
    await asyncio.sleep(4)
    await phone.remove(oversized)
    await phone.remove(whatsapp)
    await until("the cleared one is gone", lambda: not is_posted("Salut"))

    # A call while the watch shows its face: Android only announces it. The caller hangs up.
    await aside(shell, "input keyevent KEYCODE_HOME")
    await asyncio.sleep(2)
    call = await phone.post(Notification("com.apple.mobilephone", "Tante Jeanne", "Appel entrant", category=1, positive="Accepter", negative="Refuser"))
    for step in range(3):
        await asyncio.sleep(0.7)
        await aside(screenshot, f"3-call-in-use-{step}")
    await phone.remove(call)
    await until("the call is gone", lambda: not is_posted("Tante Jeanne"), 10)

    # At rest, it wakes the watch and takes the screen, and declining reaches the iPhone.
    await aside(shell, "input keyevent KEYCODE_SLEEP")
    await until("the screen is off", lambda: "mWakefulness=Awake" not in shell("dumpsys power"), 10)
    call = await phone.post(Notification("com.apple.mobilephone", "Maman", "Appel entrant", category=1, positive="Accepter", negative="Refuser"))
    for step in range(5):
        await asyncio.sleep(0.5)
        await aside(screenshot, f"3-call-at-rest-{step}")
    log((await aside(shell, "dumpsys power | grep -m1 mWakefulness=")).strip())
    await see("Maman", 20)
    await aside(screenshot, "3-call")
    log(f"the call: {await aside(screen)}")
    await tap("Refuser")
    await until("the iPhone got the refusal", lambda: (call, False) in phone.actions, 10)
    await until("the call screen closed", lambda: not any("Maman" in text for text, *_ in screen()), 10)
    await until("the message that gave way is back", lambda: is_posted("Élodie Martin"), 10)

    # The same while the app is open, for an app that only sends a notification. The caller hangs up.
    await aside(shell, "input keyevent KEYCODE_WAKEUP")
    await aside(shell, f"am start -W -n {PACKAGE}/.ui.MainActivity")
    call = await phone.post(Notification("net.whatsapp.WhatsApp", "Papa", "Appel vocal entrant"))
    await see("Papa", 20)
    await phone.remove(call)
    await until("the call screen closed", lambda: not any("Papa" in text for text, *_ in screen()), 10)

    # Music.
    await asyncio.wait_for(phone.media_registered.wait(), 20)
    await phone.play("Daft Punk", "Voyager")
    await aside(shell, f"am start -n {PACKAGE}/.ui.MainActivity -a com.pradotec.wearsync.MUSIC")
    await see("Voyager")
    await aside(screenshot, "4-music")
    await tap("Suivant")
    await until("the iPhone got « next track »", lambda: 3 in phone.media_commands, 10)

    # Out of range, then back: what was missed arrives, what was cleared leaves.
    await phone.disconnect()
    await phone.remove(message)
    await phone.post(Notification("net.whatsapp.WhatsApp", "Léa", "Manqué hors de portée"))
    await asyncio.sleep(3)
    await phone.connect()
    await asyncio.wait_for(phone.subscribed.wait(), 60)
    await until("the missed one is posted", lambda: is_posted("Manqué hors de portée"))
    await until("the one cleared meanwhile is gone", lambda: not is_posted("Élodie Martin"))

    # The iPhone app pairs as well, on the same link, and shares the agenda.
    app = iphone_app.IphoneApp(log)
    await open_home()
    await tap("Réglages", scrolls=12)
    await tap("Associer un autre iPhone")
    code = await app.open(phone.connection)
    await see(f"{code[:3]} {code[3:]}")
    await aside(screenshot, "5-code")
    await app.approve()
    await tap("Oui, associer")
    await until("the watch app trusts the iPhone app", lambda: any(type == 0x20 for type, _ in app.received), 15)
    now = time.time()
    await app.send(iphone_app.AGENDA, iphone_app.agenda([
        (False, True, now - 7200, now - 7200, "r1", "Rappeler le garage", ""),
        (False, False, now + 1800, now + 5400, "", "Dentiste", "12 rue des Lilas"),
        (False, False, now + 90000, now + 93600, "", "Réunion d’équipe", ""),
    ]))
    await aside(shell, f"am start -W -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.AGENDA")
    await see("Rappeler le garage")
    await aside(screenshot, "6-agenda")
    await tap("Fait")
    await until("the iPhone was told to complete the reminder", lambda: (iphone_app.REMINDER_DONE, b"\0\2r1") in app.received, 10)
    await until("the reminder left the watch", lambda: not any("garage" in text for text, *_ in screen()), 10)
    log(await aside(shell, f"am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE --es operation add-tile --ecn component {PACKAGE}/.PhoneTile", False))
    await aside(shell, "am broadcast -a com.google.android.wearable.app.DEBUG_SYSUI --es operation show-tile --ei index 0", False)
    await see("Dentiste")
    await aside(screenshot, "7-tile")

    await answers(phone, app)
    await reminder(app)
    await low_battery(app)
    await camera(app)
    await breathing()
    await sitting()

    # A run, with the measurements that Health Services invents for tests.
    for action in ("USE_SYNTHETIC_PROVIDERS", "synthetic.user.START_RUNNING"):
        log(await aside(shell, f"am broadcast -a whs.{action} com.google.android.wearable.healthservices", False))
    await heart()
    # Its runner always goes straight north-east; this route turns west after half a minute.
    await app.send(iphone_app.ROUTES, iphone_app.route("Tour du lac", [(37.4219, -122.08439), (37.42254, -122.08375), (37.42254, -122.088)]))
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.WORKOUT")
    await tap("Itinéraire")
    await tap("Tour du lac")
    await tap("Course")
    await until("the workout runs", lambda: any(text == "Pause" for text, *_ in screen()), 30)
    await see("km restants", 40)
    await aside(screenshot, "80-guided")
    await asyncio.sleep(20)
    await aside(screenshot, "8-workout")
    log(f"on screen: {[text for text, *_ in await aside(screen)]}")
    await tap("Pause")
    await see("En pause", 15)
    await tap("Reprendre")
    await until("the workout runs again", lambda: any(text == "Pause" for text, *_ in screen()), 15)
    await until("the watch says that the runner left the route", lambda: "workout: route OFF" in shell("logcat -d -s WearSync:I"), 60)
    await see("Hors tracé", 20)
    await aside(screenshot, "81-off-route")
    await asyncio.sleep(20)
    log(f"on screen: {[text for text, *_ in await aside(screen)]}")
    await scroll_to("en moyenne", 8)
    await aside(screenshot, "82-map")
    # Back to the top, where the button is.
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.WORKOUT")
    await tap("Pause")
    await tap("Terminer")
    await scroll_to("app Santé", 10)
    await aside(screenshot, "9-workout-saved")
    await app.send(iphone_app.HEALTH_REQUEST, (1 << 9).to_bytes(4))
    batch = await until("the iPhone received the workout", lambda: next((p for t, p in app.received if t == iphone_app.HEALTH_BATCH), None), 20)
    workout = iphone_app.workout(batch)
    log(f"workout: {workout}")
    assert 60 <= workout["active"] < 180 and workout["pauses"] >= 1 and workout["heart rates"] > 0, "the workout is incomplete"
    await app.send(iphone_app.HEALTH_ACK, batch[:8])
    await aside(shell, "am broadcast -a whs.synthetic.user.STOP_EXERCISE com.google.android.wearable.healthservices", False)
    await tap("Terminé")
    await aside(shell, f"am start -W -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.ACTIVITY")
    await asyncio.sleep(3)
    await aside(screenshot, "10-rings")
    rings = " ".join(text for text, *_ in await aside(screen))
    log(f"rings: {rings}")
    # The emulator's wearer walks briskly all the time: the run must not count on top of its own steps.
    active, connected = int(re.search(r"(\d+) min actives", rings).group(1)), (time.monotonic() - opened) / 60
    assert 1 <= active <= connected, f"{active} active minutes in {connected:.1f}"
    await tap("Ma semaine")
    await see("min actives", 10)
    await aside(screenshot, "27-week")
    await scroll_to("Course", 12)
    await aside(screenshot, "28-workouts")

    # The day in Apple Health, asked for when the screen opens.
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.HEALTH")
    await see("Afficher sur la montre")
    await until("the watch asked for the health summary", lambda: any(type == iphone_app.HEALTH_SUMMARY_REQUEST for type, _ in app.received), 10)
    now = await aside(watch_time)
    await app.send(iphone_app.HEALTH_SUMMARY, iphone_app.health_summary(now, 8123, 5240, 312, 64, 55, (now - 30000, now - 3000, 432, 65, 98)))
    await see("5,24 km", 15)
    await aside(screenshot, "16-health")
    await scroll_to("Profond 1 h 05, paradoxal 1 h 38")
    await see("7 h 12", 5)
    await aside(screenshot, "17-sleep")
    log(f"health: {[text for text, *_ in await aside(screen)]}")
    await app.send(iphone_app.HEALTH_SUMMARY, b"\0")
    await until("the watch erased it", lambda: not any("7 h 12" in text for text, *_ in screen()), 10)

    # The weather, asked for when its screen opens, kept, then erased.
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.WEATHER")
    await see("Météo sur la montre")
    await until("the watch asked for the weather", lambda: any(type == iphone_app.WEATHER_REQUEST for type, _ in app.received), 10)
    await app.send(iphone_app.WEATHER, iphone_app.weather(await aside(watch_time)))
    await see("Ressenti 4°", 15)
    await aside(screenshot, "41-weather")
    log(f"weather: {[text for text, *_ in await aside(screen)]}")
    await scroll_to("Prochains jours", 12)
    await aside(screenshot, "42-days")
    log(f"weather: {[text for text, *_ in await aside(screen)]}")
    await open_home()
    await scroll_to("8° · Pluie", 8)
    await aside(screenshot, "43-home")
    await app.send(iphone_app.WEATHER, b"\0")
    await until("the watch erased the weather", lambda: not any("Pluie" in text for text, *_ in screen()), 10)

    # Loyalty cards and tickets. Their codes are read back from the pictures.
    samples = [(1, "Boulangerie", "CLIENT-42"), (6, "Supermarché", "4006381333931"), (5, "Piscine", "ABC-1234"), (3, "Train", "BILLET 7788 PARIS"), (6, "Faux numéro", "4006381333932"), (5, "Trop long", "A1-" * 26)]
    await app.send(iphone_app.CARDS, iphone_app.cards(samples))
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.CARDS")
    await see("Boulangerie", 15)
    await aside(screenshot, "50-cards")
    log(f"cards: {[text for text, *_ in await aside(screen)]}")
    for index, (_, name, _) in enumerate(samples):
        await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.CARDS")
        await asyncio.sleep(1)
        await tap(name)
        await asyncio.sleep(2)
        await aside(screenshot, f"51-card-{index}")
    await app.send(iphone_app.CARDS, iphone_app.cards([]))

    # The watch checks itself, and tells the iPhone when asked.
    await app.send(iphone_app.WATCH_REPORT_REQUEST, b"")
    found = iphone_app.report(await until("the iPhone got the check of the watch", lambda: next((p for t, p in app.received if t == iphone_app.WATCH_REPORT), None), 10))
    for grade, title, text in found:
        log(f"check: {grade} {title}: {text}")
    grades = {title: grade for grade, title, _ in found}
    assert len(found) == 10 and grades["Bluetooth"] == 1 and grades["Notifications"] == 1, "the check is wrong"
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.CHECK")
    await see("Bluetooth", 10)
    await aside(screenshot, "60-check")
    await scroll_to("Paiement", 10)
    await aside(screenshot, "61-check")

    # The iPhone stays behind, then is found again. On its charger, as the emulator pretends to be, the watch would not mind.
    await aside(shell, "dumpsys battery unplug")
    await open_home()
    await tap("Réglages", scrolls=12)
    await tap("iPhone oublié", scrolls=12)
    await phone.disconnect()
    await asyncio.sleep(20)
    assert not await aside(is_posted, "Avez-vous votre iPhone"), "warned too early"
    await until("the watch warns that the iPhone is away", lambda: is_posted("Avez-vous votre iPhone"), 60)
    await phone.connect()
    await asyncio.wait_for(phone.subscribed.wait(), 60)
    await until("the warning is gone", lambda: not is_posted("Avez-vous votre iPhone"))

    # The app dies while connected, and comes back by itself.
    before = await aside(alive)
    phone.subscribed.clear()
    await aside(shell, f"am crash {PACKAGE}")
    await until("Android restarted the app", lambda: alive() not in ("", before), 60)


def save_log(name):
    (output / f"{name}.txt").write_bytes(adb("logcat", "-d", check=False))


async def reboot(phone):
    """The watch restarts, and the app with it."""
    phone.subscribed.clear()
    await aside(adb, "reboot")
    await asyncio.sleep(15)
    await until("the watch restarted", lambda: shell("getprop sys.boot_completed", False).strip() == "1", 180)
    await asyncio.sleep(20)
    await aside(shell, "dumpsys battery unplug")
    await aside(shell, "input keyevent KEYCODE_WAKEUP")
    await until("the app is back by itself", lambda: alive() != "", 60)
    await phone.connect()
    await asyncio.wait_for(phone.subscribed.wait(), 90)


async def placed_calls(phone):
    # Calls placed from the watch: from the contacts, the history and the keypad.
    calls = phone.calls
    await calls.connect(phone.known)
    # When it starts, Wear OS does or does not run its service for calls. Only another start helps: neither a new link
    # nor switching Bluetooth off and on does.
    newer = int(await aside(shell, "getprop ro.build.version.sdk")) >= 37
    for restarts in range(1 if newer else 7):
        if restarts:
            await aside(save_log, f"before-restart-{restarts}")
            log("restarting the watch, as the app advises")
            await reboot(phone)
            await calls.connect(phone.known)
        await asyncio.sleep(5)
        offered = await aside(has_line)
        log(f"Wear OS offers the iPhone as a line after {restarts} restarts: {offered}")
        if offered:
            break
    if not offered and int(await aside(shell, "getprop ro.build.version.sdk")) >= 37:
        # Its own service refuses: "Companion account is enabled". The app must say so, and messages must still work.
        await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.CALLS")
        await see("peut réserver", 20)
        await aside(screenshot, "11-reserved")
        return await written_messages(phone)
    assert offered, "the iPhone never became a line"
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.CALLS")
    await see("Clavier", 30)
    await aside(screenshot, "11-calls")
    await tap("Contacts")
    await tap("Élodie Martin")
    await see("+33 (0)6 12 34 56 78")
    await aside(screenshot, "12-callee")
    await tap("Appeler")
    await until("the iPhone dials the contact", lambda: calls.dialled == ["+33612345678"], 15)
    await asyncio.sleep(4)
    log(f"during the call: {[text for text, *_ in await aside(screen)]}")
    await aside(screenshot, "13-call")
    assert await aside(is_posted, "Appel en cours"), "the call is not shown"
    # Wear OS shows the call with its own screen, in the language of the watch.
    await tap("End Call")
    await until("the iPhone hung up", lambda: calls.hung_up == 1, 10)
    await until("the call left the watch", lambda: not is_posted("Appel en cours"), 15)
    await see("Ajouter aux favoris", 20)
    await tap("Ajouter aux favoris")

    missed = await phone.post(Notification("com.apple.mobilephone", "Tante Jeanne", "Appel manqué", category=2))
    await until("the missed call is posted", lambda: is_posted("Appel manqué"))
    await open_home()
    await tap("Notifications")
    await tap("Tante Jeanne")
    await tap("Rappeler")
    await tap("Tante Jeanne")
    await see("0611223344")
    await tap("Appeler")
    await until("the iPhone dials the missed caller", lambda: calls.dialled[1:] == ["0611223344"], 15)
    await asyncio.sleep(4)
    calls.end()
    await until("the other side ended the call", lambda: not is_posted("Appel en cours"), 15)
    await phone.remove(missed)

    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.CALLS")
    await see("Élodie Martin")
    await tap("Clavier")
    for key in "112":
        await tap(key, exact=True)
    await aside(screenshot, "14-keypad")
    await tap("Appeler", exact=True)
    await see("Pour une urgence")
    await aside(screenshot, "15-emergency")
    assert len(calls.dialled) == 2, "an emergency number was dialled"
    await written_messages(phone)


async def written_messages(phone):
    """An answer to a message, then a new one, sent by the iPhone."""
    calls = phone.calls
    message = await phone.post(Notification("com.apple.MobileSMS", "Élodie Martin", "Tu viens ?"))
    await until("the message is posted", lambda: is_posted("Tu viens ?"))
    await open_home()
    await tap("Notifications")
    await tap("Élodie Martin")
    await tap("Répondre")
    await tap("Oui", exact=True)
    await until("the iPhone sends the answer", lambda: calls.messages == [("+33 (0)6 12 34 56 78", "Oui")], 40)
    await see("Envoyé par l’iPhone", 15)
    await phone.remove(message)
    await open_home()
    await tap("Nouveau message", scrolls=12)
    await tap("Paul Durand", scrolls=12)
    await tap("Écrire")
    await tap("OK", exact=True)
    await until("the iPhone sends the new message", lambda: calls.messages[1:] == [("0155555555", "OK")], 40)
    await see("Envoyé par l’iPhone", 15)
    await aside(screenshot, "26-written")


async def outing(phone):
    """The watch notices by itself that its wearer runs, and offers to record it."""
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.HEALTH")
    await tap("Rappels de santé")
    await tap("Remarquer mes sorties", scrolls=12)
    await aside(screenshot, "80-outings")
    await aside(shell, f"pm grant {PACKAGE} android.permission.health.READ_VO2_MAX", False)
    for action in ("USE_SYNTHETIC_PROVIDERS", "synthetic.user.START_RUNNING"):
        await aside(shell, f"am broadcast -a whs.{action} com.google.android.wearable.healthservices", False)
    await open_home()
    await until("the watch noticed the outing", lambda: is_posted("Vous courez") or is_posted("Vous marchez"), 700)
    await aside(screenshot, "81-noticed")
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.WORKOUT")
    await tap("Course")
    await until("the workout runs", lambda: any(text == "Pause" for text, *_ in screen()), 30)


async def accept_dialog(what, words, needed=lambda: True):
    """A dialog of the system, whose text depends on the version of Wear OS."""
    for _ in range(20):
        if not needed():
            return False
        shown = await aside(screen)
        if accept := next((s for s in shown if re.fullmatch(words, s[0])), None):
            log(f"{what}: {[text for text, *_ in shown]}")
            await aside(shell, f"input tap {accept[1]} {accept[2]}")
            return True
        await asyncio.sleep(1)
    log(f"{what}: nothing to accept in {[text for text, *_ in shown]}")
    await aside(screenshot, f"no-{what}")
    return False


async def computer_remote(phone):
    """A computer pairs with the watch, which then turns its slides and moves its pointer."""
    computer = Computer(log)
    await computer.start("android-netsim:name=pc")
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.REMOTE")
    await until("the watch answers", lambda: any("Ajouter un ordinateur" in text or "ne laisse pas" in text for text, *_ in screen()), 30)
    await aside(screenshot, "85-remote")
    log(f"profile: {(await aside(shell, 'getprop bluetooth.profile.hid.device.enabled')).strip()!r}")
    await tap("Ajouter un ordinateur")
    await accept_dialog("visible", r"(?i)(allow|ok|yes|accept|autoriser|oui).*")
    address = await computer.find_watch()
    pairing = asyncio.ensure_future(computer.pair(address))
    await accept_dialog("pairing", r"(?i)(pair|ok|yes|accept|allow|confirm|done).*", lambda: not pairing.done())
    await asyncio.wait_for(pairing, 60)
    await aside(shell, f"am start -W -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.REMOTE")
    await computer.use_keyboard()
    await see("Pavé tactile", 20)
    await aside(screenshot, "86-connected")

    async def pressed(what, report):
        await until(f"the computer gets « {what} »", lambda: report in computer.reports, 10)
        computer.reports.clear()

    await tap("Suivant", exact=True)
    await pressed("next slide", bytes([1, 0, 0, 0x4F, 0, 0, 0, 0, 0]))
    await tap("Lecture ou pause")
    await pressed("play", bytes([2, 0xCD, 0]))
    await aside(screenshot, "87-keys")
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.REMOTE")
    await tap("Pavé tactile")
    await see("Glissez pour bouger", 10)
    await aside(screenshot, "88-pad")
    await aside(shell, "input swipe 150 227 330 227 500")
    await until("the pointer moves right", lambda: sum(int.from_bytes(r[2:3], signed=True) for r in computer.reports if r[0] == 3) > 100, 10)
    computer.reports.clear()
    await aside(shell, "input tap 227 227")
    await pressed("click", bytes([3, 1, 0, 0, 0]))
    # The iPhone's link never suffered from it.
    message = await phone.post(Notification("com.apple.MobileSMS", "Hugo Petit", "Toujours là ?"))
    await until("notifications still arrive", lambda: is_posted("Hugo Petit"), 15)
    await phone.remove(message)


def memory():
    """Of the app, in megabytes."""
    return int(re.search(r"TOTAL PSS: +(\d+)", shell(f"dumpsys meminfo {PACKAGE}"))[1]) // 1024


async def load(phone):
    """Hundreds of notifications, then a link that is lost again and again: the same process must hold, without growing."""
    await open_home()
    process, before = await aside(alive), await aside(memory)
    log(f"process {process}, {before} MB")
    shown = []
    for burst in range(6):
        began = time.monotonic()
        for number in range(50):
            text = "Un message assez long pour prendre plusieurs paquets. " * (1 + number % 8)
            shown.append(await phone.post(Notification(f"org.example.app{number % 12}", f"Rafale {burst}-{number}", text)))
        await until(f"burst {burst} is shown to its end", lambda: is_posted(f"Rafale {burst}-49"), 90)
        log(f"50 notifications in {time.monotonic() - began:.1f} s, {await aside(memory)} MB")
        while len(shown) > 60:
            await phone.remove(shown.pop(0))
    for loss in range(10):
        await phone.disconnect()
        await asyncio.sleep(1 + loss % 3)
        # What happens meanwhile must be true on the watch afterwards.
        await phone.remove(shown.pop())
        shown.append(await phone.post(Notification("org.example.app1", f"Pendant la coupure {loss}", "…")))
        phone.subscribed.clear()
        await phone.connect()
        await asyncio.wait_for(phone.subscribed.wait(), 60)
        await until(f"after loss {loss}, the watch is up to date", lambda: is_posted(f"Pendant la coupure {loss}"), 60)
    call = await phone.post(Notification("com.apple.mobilephone", "Élodie Martin", "Appel entrant", category=1, positive="Répondre", negative="Refuser"))
    await until("a call still rings", lambda: is_posted("Élodie Martin"), 15)
    await phone.remove(call)
    for identifier in shown:
        await phone.remove(identifier)
    await until("nothing is left", lambda: not is_posted("Rafale") and not is_posted("Pendant la coupure"), 60)
    await asyncio.sleep(10)
    after = await aside(memory)
    log(f"{before} MB before, {after} MB after")
    assert await aside(alive) == process, "the app was restarted"
    assert after < before + 60, "the app keeps memory"
    trouble = [line for line in (await aside(shell, "logcat -d -b crash,main,system", False)).splitlines() if f"ANR in {PACKAGE}" in line or f"Process: {PACKAGE}" in line]
    assert not trouble, trouble


async def set_clock(target):
    await aside(shell, "settings put global auto_time 0")
    await aside(shell, f"cmd alarm set-time {target}000", False)
    if abs(await aside(watch_time) - target) > 60:
        log(await aside(shell, f"su 0 date @{target}", False))
    await until("the watch's clock jumped", lambda: abs(watch_time() - target) < 60, 10)


async def clock(phone):
    """Timers and alarms, with the screen off and with a clock that jumps."""
    screen_of = lambda name: f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.{name}"
    ringing = lambda: any(text == "Arrêter" for text, *_ in screen())
    await aside(shell, screen_of("TIMER"))
    await tap("1 min", exact=True)
    started = time.monotonic()
    await see("sur 01:00", 10)
    await aside(screenshot, "100-timer")
    await watch_face()
    await aside(shell, "input keyevent KEYCODE_SLEEP")
    before = await aside(system_vibrations)
    await until("the timer rings", lambda: is_posted("Minuteur terminé"), 75)
    late = time.monotonic() - started - 60
    log(f"about {late:.1f} s after its time")
    assert late > -2, "it rang too early"
    await until("it vibrates", lambda: system_vibrations() - before, 10)
    await until("its screen is shown", ringing, 15)
    await aside(screenshot, "101-ringing")
    await tap("Arrêter", exact=True)
    await until("it stopped", lambda: not is_posted("Minuteur terminé") and not ringing(), 10)

    # The clock moves by two hours in the middle: the timer still lasts a minute.
    await aside(shell, "input keyevent KEYCODE_WAKEUP")
    await aside(shell, screen_of("TIMER"))
    await tap("1 min", exact=True)
    started = time.monotonic()
    await asyncio.sleep(5)
    await set_clock(await aside(watch_time) + 7200)
    await asyncio.sleep(3)
    assert not await aside(is_posted, "Minuteur terminé"), "the new clock ended the timer"
    await until("the timer rings all the same", lambda: is_posted("Minuteur terminé"), 75)
    assert time.monotonic() - started > 57, "it rang too early"
    # The app is in use: its screen comes by itself.
    await until("its screen is shown", ringing, 15)
    await tap("+ 1 min", exact=True)
    await until("it goes on for a minute", lambda: not is_posted("Minuteur terminé"), 10)

    # An alarm, whose time the watch reaches at rest.
    await aside(shell, screen_of("ALARMS"))
    await tap("Nouveau réveil")
    await asyncio.sleep(1)
    await aside(screenshot, "102-picker")
    for _ in range(3):  # hours, minutes, then done
        shown = await aside(screen)
        log(f"picker: {shown}")
        if any("Activé" in text for text, *_ in shown):
            break
        await aside(shell, "input tap 227 405")
        await asyncio.sleep(1.5)
    await see("Une fois", 10)
    await aside(screenshot, "103-alarm")
    now, zone = await aside(watch_time), (await aside(shell, "date +%z")).strip()
    offset = int(zone[:3]) * 3600
    await watch_face()
    await aside(shell, "input keyevent KEYCODE_SLEEP")
    # The next 7:00, and not the one after: the watch would rightly say that it missed the first.
    seven = (now + offset) // 86400 * 86400 + 7 * 3600 - offset
    await set_clock((seven if seven > now + 60 else seven + 86400) - 20)
    await until("the alarm rings", lambda: is_posted("Rappel dans 9 min"), 60)
    await until("its screen is shown", ringing, 15)
    await aside(screenshot, "104-alarm-ringing")
    await tap("Rappel dans 9 min", exact=True)
    await until("it stopped", lambda: not ringing(), 10)
    await aside(shell, screen_of("TIMER"))
    await see("Réveil reporté", 10)


async def locked(phone):
    """The watch restarts at night, and nobody unlocks it: what must ring rings all the same, once."""
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.TIMER")
    await tap("5 min", exact=True)
    started = time.monotonic()
    await see("sur 05:00", 10)
    log((await aside(shell, "locksettings set-pin 1357")).strip())
    await aside(adb, "reboot")
    await asyncio.sleep(15)
    await until("the watch restarted", lambda: shell("getprop sys.boot_completed", False).strip() == "1", 180)
    state = (await aside(shell, "dumpsys user | grep -m1 State:", False)).strip()
    log(f"after {time.monotonic() - started:.0f} s, the user is {state}")
    assert "LOCKED" in state and "UNLOCKED" not in state, "the watch is not locked"
    await until("it rings although locked", lambda: is_posted("Déverrouillez la montre") or is_posted("Unlock the watch"), 330)
    log(f"after {time.monotonic() - started:.0f} s instead of 300")
    await aside(screenshot, "120-locked")
    await aside(shell, "locksettings verify --old 1357", False)
    await aside(shell, "input keyevent KEYCODE_WAKEUP")
    await aside(shell, "wm dismiss-keyguard")
    await asyncio.sleep(2)
    await aside(shell, "input text 1357 && input keyevent KEYCODE_ENTER")
    await until("the watch is unlocked", lambda: "RUNNING_UNLOCKED" in shell("dumpsys user | grep -m1 State:", False), 60)
    await asyncio.sleep(20)
    assert not await aside(is_posted, "Minuteur terminé"), "it rang a second time"
    await aside(shell, "locksettings clear --old 1357")

async def surfaces(phone):
    """The watch face, installed from the app, then the tiles."""
    app = f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}."
    await aside(shell, app + "FACE")
    await until("the watch says whether it takes faces", lambda: any(text == "Toucher pour l’utiliser" or "Wear OS 6" in text for text, *_ in screen()), 30)
    await aside(screenshot, "110-face")
    await tap("Essentiel")
    await accept_dialog("face", r"(?i)(allow|ok|yes|accept|autoriser|oui)", lambda: not any(text == "Sur votre montre" or "choisissez WearSync" in text or "accepté" in text for text, *_ in screen()))
    await until("the face is installed", lambda: any(text == "Sur votre montre" or "choisissez WearSync" in text for text, *_ in screen()), 40)
    log(f"on screen: {[text for text, *_ in await aside(screen)]}")
    await aside(screenshot, "111-installed")
    await aside(shell, "input keyevent KEYCODE_HOME")
    await asyncio.sleep(6)
    log(f"the face: {[text for text, *_ in await aside(screen)]}")
    await aside(screenshot, "112-on-the-watch")
    await aside(shell, "input keyevent KEYCODE_SLEEP")
    await asyncio.sleep(5)
    await aside(screenshot, "113-ambient")
    await aside(shell, "input keyevent KEYCODE_WAKEUP")
    # The one just added comes first.
    for tile, words in (("PhoneTile", "Rien de prévu"), ("FitnessTile", "Sport"), ("ShortcutsTile", "Trouver")):
        log((await aside(shell, f"am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE --es operation add-tile --ecn component {PACKAGE}/.{tile}", False)).strip()[-120:])
        await asyncio.sleep(3)
        # The one shown before would stay.
        await aside(shell, "input keyevent KEYCODE_HOME")
        await asyncio.sleep(2)
        await aside(shell, "am broadcast -a com.google.android.wearable.app.DEBUG_SYSUI --es operation show-tile --ei index 0", False)
        await see(words, 20)
        await asyncio.sleep(1)
        missing = await aside(shell, "logcat -d -s ProtoLayoutInflater:W", False)
        assert "Could not get drawable" not in missing, f"{tile} has no icons"
        await aside(screenshot, f"114-tile-{tile}")
    # Every new screen opens on the watch itself.
    for name, words in (("LISTS", "Listes"), ("WATER", "Eau"), ("FLASHLIGHT", "Lampe torche"), ("CLOCK", "Chronomètre")):
        await aside(shell, app + name)
        await see(words, 10)
        await aside(screenshot, f"115-{name.lower()}")


async def faces(phone):
    """Each watch face takes the place of the one before, asked for by the iPhone, and is drawn by Wear OS."""
    app = iphone_app.IphoneApp(log)
    await aside(shell, f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}.FACE")
    await until("the faces are listed", lambda: any(text == "Toucher pour l’utiliser" for text, *_ in screen()), 30)
    await tap("Essentiel")
    await accept_dialog("face", r"(?i)(allow|ok|yes|accept|autoriser|oui)", lambda: not any(text == "Sur votre montre" for text, *_ in screen()))
    await until("the first one is in use", lambda: any(text == "Sur votre montre" for text, *_ in screen()), 40)
    await aside(screenshot, "140-list")
    await open_home()
    await tap("Réglages", scrolls=12)
    await tap("Associer un autre iPhone")
    await app.open(phone.connection)
    await asyncio.sleep(1)
    await app.approve()
    await tap("Oui, associer")
    await until("the watch app trusts the iPhone app", lambda: any(type == 0x20 for type, _ in app.received), 15)
    await aside(shell, "input keyevent KEYCODE_HOME")
    answers = lambda: [payload for type, payload in app.received if type == iphone_app.WATCH_FACE]
    for face in (pathlib.Path(__file__).parents[2] / "wear-os/watchface/faces.txt").read_text().split():
        count, name = len(answers()), face.encode()
        await app.send(iphone_app.WATCH_FACE_SELECT, len(name).to_bytes(2) + name)
        await until(f"{face} is in use", lambda: len(answers()) > count, 40)
        assert answers()[-1] == b"\x03" + len(name).to_bytes(2) + name, answers()[-1]
        await asyncio.sleep(3)
        await aside(shell, "input keyevent KEYCODE_WAKEUP")
        await asyncio.sleep(1)
        await aside(screenshot, f"141-{face}")
    # The emulators run without the always-on display, which the watch may use all day.
    for setting in ("global ambient_enabled 1", "secure doze_always_on 1"):
        await aside(shell, f"settings put {setting}")
    for face in ("essential", "bold", "analog", "rings", "nightred", "aurora", "spectrum", "orbit", "lcd", "diver", "bauhaus", "roman"):
        await app.send(iphone_app.WATCH_FACE_SELECT, len(face).to_bytes(2) + face.encode())
        await asyncio.sleep(6)
        await aside(shell, "input keyevent KEYCODE_SLEEP")
        await asyncio.sleep(5)
        await aside(screenshot, f"142-{face}-ambient")
        await aside(shell, "input keyevent KEYCODE_WAKEUP")


async def icons(phone):
    """The real icon of an app: asked for once, shown in the notification and in the lists, and erased when the user wants."""
    app = iphone_app.IphoneApp(log)
    await open_home()
    await tap("Réglages", scrolls=12)
    await tap("Associer un autre iPhone")
    await app.open(phone.connection)
    await asyncio.sleep(1)
    await app.approve()
    await tap("Oui, associer")
    await until("the watch app trusts the iPhone app", lambda: any(type == 0x20 for type, _ in app.received), 15)
    asked = lambda: [payload[2:].decode() for type, payload in app.received if type == iphone_app.APP_ICON_REQUEST]
    await watch_face()
    first = await phone.post(Notification("net.whatsapp.WhatsApp", "Élodie Martin", "On se retrouve à 19 h ?"))
    await until("the watch asks for the icon", lambda: "net.whatsapp.WhatsApp" in asked(), 15)
    await aside(screenshot, "130-before")
    name = b"net.whatsapp.WhatsApp"
    await app.send(iphone_app.APP_ICON, len(name).to_bytes(2) + name + pathlib.Path(__file__).with_name("icon.png").read_bytes())
    await asyncio.sleep(4)
    await watch_face()
    await asyncio.sleep(8)  # the first one leaves the screen
    second = await phone.post(Notification("net.whatsapp.WhatsApp", "Paul Durand", "Bien reçu, merci !"))
    for step in range(6):
        await asyncio.sleep(0.6)
        await aside(screenshot, f"131-arrives-{step}")
    await aside(shell, "input keyevent KEYCODE_WAKEUP")
    # The list of apps keeps WearSync's own icon.
    await aside(shell, "input keyevent KEYCODE_HOME")
    await asyncio.sleep(2)
    await aside(shell, "input keyevent KEYCODE_HOME")
    await asyncio.sleep(2)
    for step in range(8):
        found = [s for s in await aside(screen) if s[0] == "WearSync"]
        if found and found[0][2] < 400:
            break
        await aside(shell, "input swipe 227 320 227 170 400")
        await asyncio.sleep(1)
    await aside(screenshot, "134-apps")
    await open_home()
    await tap("Notifications")
    await aside(screenshot, "132-list")
    await asyncio.sleep(3)
    assert asked().count("net.whatsapp.WhatsApp") == 1, asked()
    log(f"ok: asked once, {asked()}")
    await app.send(iphone_app.APP_ICON, b"\0\0")
    await asyncio.sleep(2)
    await aside(screenshot, "133-erased")
    await phone.remove(first)
    await phone.remove(second)
    await until("all are gone", lambda: not is_posted("Paul Durand"), 10)

def app_cpu():
    """Seconds of processor the app used since it started."""
    fields = shell(f"cat /proc/{alive()}/stat").rsplit(")", 1)[1].split()
    return (int(fields[11]) + int(fields[12])) / 100


async def idle(phone):
    """A quiet quarter of an hour on the wrist, connected: what WearSync costs when nothing happens."""
    await watch_face()
    await aside(shell, "dumpsys battery unplug")
    await aside(shell, "input keyevent KEYCODE_SLEEP")
    await asyncio.sleep(60)  # the first import of health data, and what follows a connection
    await aside(shell, "dumpsys batterystats --reset", False)
    before, process = await aside(app_cpu), await aside(alive)
    began = time.monotonic()
    await asyncio.sleep(600)
    minutes = (time.monotonic() - began) / 60
    used = await aside(app_cpu) - before
    assert await aside(alive) == process, "the app was restarted"
    stats = await aside(shell, f"dumpsys batterystats {PACKAGE}", False)
    (output / "batterystats.txt").write_text(stats)
    held = [line.strip() for line in stats.splitlines() if "Wake lock" in line or "wakeups" in line.lower() or "Sensor " in line]
    log(f"{used:.2f} s of processor in {minutes:.0f} min; {held[:12]}")
    assert used < 6, "the app works while nothing happens"
    message = await phone.post(Notification("com.apple.MobileSMS", "Hugo Petit", "Toujours là ?"))
    await until("a message still arrives at once", lambda: is_posted("Hugo Petit"), 10)
    await phone.remove(message)


async def updated(phone):
    """A new version is installed over the app: everything stays, and the watch face as well."""
    app = f"am start -W -f 0x10008000 -n {PACKAGE}/.ui.MainActivity -a {PACKAGE}."
    await aside(shell, app + "FACE")
    await tap("Essentiel")
    await accept_dialog("face", r"(?i)(allow|ok|yes|accept|autoriser|oui)")
    await see("Sur votre montre", 40)
    await aside(shell, app + "TIMER")
    await tap("3 min", exact=True)
    started = time.monotonic()
    await see("sur 03:00", 10)
    before = await aside(alive)
    phone.subscribed.clear()
    await aside(adb, "install", "-r", apk)
    await until("the app is back by itself", lambda: alive() not in ("", before), 60)
    # The new version takes over the link to the iPhone if Android kept it. Otherwise iOS connects again by itself.
    try:
        await asyncio.wait_for(phone.subscribed.wait(), 20)
        log("the link was kept")
    except TimeoutError:
        await phone.connect()
        await asyncio.wait_for(phone.subscribed.wait(), 90)
        log("the link was made again")
    log("ok: it knows the iPhone again, without pairing")
    await asyncio.sleep(10)
    lines = [line for line in (await aside(shell, "logcat -d -s WearSync:I", False)).splitlines() if "watch face" in line]
    log(f"watch face: {lines}")
    assert not lines, "the face was not updated"
    await aside(shell, app + "FACE")
    await see("Sur votre montre", 30)
    await until("the timer survived", lambda: is_posted("Minuteur terminé"), 200)
    log(f"it rang after {time.monotonic() - started:.0f} s instead of 180")

PARTS = {"icons": icons, "faces": faces, "idle": idle, "updated": updated, "locked": locked, "surfaces": surfaces, "clock": clock, "load": load, "outing": outing, "computer": computer_remote, "everyday": everyday, "announced": announced_calls, "workout": long_workout, "apps": everyday_apps, "peer": real_iphone_code, "strength": strength, "calls": placed_calls}


async def main():
    phone = FakeIphone(log)
    await phone.start("android-netsim:name=iphone")
    await pair(phone)
    await PARTS[part](phone)


adb("logcat", "-c", check=False)
failed = None
try:
    asyncio.run(asyncio.wait_for(main(), 900))
except (Exception, KeyboardInterrupt) as error:
    failed = error
save_log("logcat")
(output / "notifications.txt").write_text("\n---\n".join(posted()))
if failed:
    print("\n".join(line for line in (output / "logcat.txt").read_text(errors="replace").splitlines() if " WearSync: " in line or "AndroidRuntime: " in line and " E " in line))
    raise failed
log("everything passed")
