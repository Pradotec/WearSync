"""Fills a real mail server, then lets the iPhone app's own code (the program given, see scripts/emulator/peer) use it."""

import imaplib
import secrets
import smtplib
import subprocess
import sys
import time
from email.message import EmailMessage

IMAP, SMTP = 3143, 3025
password = secrets.token_hex(8)
users = ",".join(f"{name}:{password}@example.org" for name in ("camille", "elodie"))
options = f"-Dgreenmail.setup.test.imap -Dgreenmail.setup.test.smtp -Dgreenmail.hostname=0.0.0.0 -Dgreenmail.users={users} -Dgreenmail.users.login=email"
subprocess.run(["docker", "run", "-d", "--name", "mail", "-p", f"{IMAP}:3143", "-p", f"{SMTP}:3025", "-e", f"GREENMAIL_OPTS={options}", "greenmail/standalone:2.1.9"], check=True)
for _ in range(60):
    try:
        box = imaplib.IMAP4("127.0.0.1", IMAP)
        break
    except (OSError, imaplib.IMAP4.abort):  # Docker answers before the server is ready
        time.sleep(1)
box.login("camille@example.org", password)
print(box.capability())
for folder in ("Archive", "Trash"):
    print(box.create(folder))


def message(subject):
    mail = EmailMessage()
    mail["From"] = "Élodie Martin <elodie@example.org>"
    mail["To"] = "camille@example.org"
    mail["Subject"] = subject
    mail["Message-ID"] = f"<{secrets.token_hex(4)}@example.org>"
    return mail


meeting = message("Réunion d’été")
meeting.set_content("On se voit à 9 h ?\n.\nÉlodie\n")
meeting.add_attachment(secrets.token_bytes(300_000), maintype="application", subtype="pdf", filename="plan.pdf")
letter = message("Lettre")
letter.set_content("<html><style>p{color:red}</style><p>Bonjour&nbsp;<b>Camille</b></p><p>Prix : 5 &euro;</p></html>", subtype="html")
long = message("Long")
long.set_content("mot " * 200_000)
with smtplib.SMTP("127.0.0.1", SMTP) as server:
    for mail in (meeting, letter, long):
        server.send_message(mail)
try:
    subprocess.run([sys.argv[1], "mail", password, str(IMAP), str(SMTP)], check=True, timeout=120)
except (subprocess.CalledProcessError, subprocess.TimeoutExpired):
    print(subprocess.run(["docker", "logs", "mail"], capture_output=True, text=True).stdout[-4000:])
    raise
