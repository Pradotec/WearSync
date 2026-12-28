"""Writes the watch face, in Google's Watch Face Format, and its preview. Run it after a change, with the path of a font for the preview,
then build.sh."""
import pathlib
import sys
from PIL import Image, ImageDraw, ImageFont

here = pathlib.Path(__file__).parent / "src/main/res"
ACCENT, SOFT = "[CONFIGURATION.accent.0]", "[CONFIGURATION.accent.1]"
COLORS = {"blue": ("#ff1E90FF", "#ff5CB3FF"), "green": ("#ff22C38A", "#ff6FE3BB"), "orange": ("#ffFF8A2B", "#ffFFB273"), "pink": ("#ffFF5C8A", "#ffFF9BB7"), "violet": ("#ff9C7BFF", "#ffC4B2FF"), "white": ("#ffE6EDF7", "#ffA9B4C6")}
SLOTS = [("1", "slot_left", "left", 62, "PhoneBatteryComplication", "RANGED_VALUE", "WATCH_BATTERY", "RANGED_VALUE"),
         ("2", "slot_middle", "middle", 176, "StepsComplication", "RANGED_VALUE", "STEP_COUNT", "SHORT_TEXT"),
         ("3", "slot_right", "right", 290, "WeatherComplication", "SHORT_TEXT", "SUNRISE_SUNSET", "SHORT_TEXT")]
SIZE, TOP = 98, 296


def font(size, color, weight="MEDIUM"):
    return f'<Font family="SYNC_TO_DEVICE" size="{size}" weight="{weight}" color="{color}">'


def text(x, y, width, height, size, color, value, weight="MEDIUM"):
    return f'''<PartText x="{x}" y="{y}" width="{width}" height="{height}">
          <Text align="CENTER" ellipsis="TRUE" maxLines="1">{font(size, color, weight)}<Template>%s<Parameter expression="{value}" /></Template></Font></Text>
        </PartText>'''


def icon(x, y, size):
    return f'''<PartImage x="{x}" y="{y}" width="{size}" height="{size}" tintColor="{SOFT}"><Image resource="[COMPLICATION.MONOCHROMATIC_IMAGE]" /></PartImage>'''


def ring(sweep):
    middle = SIZE // 2
    arc = lambda color, end, inner="": f'<Arc centerX="{middle}" centerY="{middle}" width="{SIZE - 8}" height="{SIZE - 8}" startAngle="-135" endAngle="{end}">{inner}<Stroke color="{color}" thickness="6" cap="ROUND" /></Arc>'
    progress = arc(ACCENT, "135", f'<Transform target="endAngle" value="-135 + 270 * {sweep}" />') if sweep else ""
    return f'<PartDraw x="0" y="0" width="{SIZE}" height="{SIZE}">{arc("#ff1C2533", "135")}{progress}</PartDraw>'


def small(slot):
    identifier, name, _, x, provider, kind, system, system_kind = slot
    share = "clamp(([COMPLICATION.RANGED_VALUE_VALUE] - [COMPLICATION.RANGED_VALUE_MIN]) / ([COMPLICATION.RANGED_VALUE_MAX] - [COMPLICATION.RANGED_VALUE_MIN]), 0, 1)"
    label = text(8, 50, SIZE - 16, 30, 24, "#ffE6EDF7", "[COMPLICATION.TEXT]")
    return f'''    <ComplicationSlot slotId="{identifier}" name="{name}" displayName="{name}" supportedTypes="RANGED_VALUE SHORT_TEXT MONOCHROMATIC_IMAGE EMPTY" x="{x}" y="{TOP}" width="{SIZE}" height="{SIZE}">
      <DefaultProviderPolicy primaryProvider="com.pradotec.wearsync/com.pradotec.wearsync.{provider}" primaryProviderType="{kind}" defaultSystemProvider="{system}" defaultSystemProviderType="{system_kind}" />
      <BoundingOval x="0" y="0" width="{SIZE}" height="{SIZE}" outlinePadding="4" />
      <Variant mode="AMBIENT" target="alpha" value="0" />
      <Complication type="RANGED_VALUE">
        {ring(share)}
        {icon(35, 18, 28)}
        {label}
      </Complication>
      <Complication type="SHORT_TEXT">
        {ring(None)}
        {icon(35, 18, 28)}
        {label}
      </Complication>
      <Complication type="MONOCHROMATIC_IMAGE">
        {ring(None)}
        {icon(29, 29, 40)}
      </Complication>
    </ComplicationSlot>
'''


def clock(size, weight, alpha, ambient, color):
    return f'''      <TimeText format="hh:mm" hourFormat="SYNC_TO_DEVICE" align="CENTER" x="0" y="0" width="450" height="160" alpha="{alpha}">
        <Variant mode="AMBIENT" target="alpha" value="{ambient}" />
        {font(size, color, weight)}</Font>
      </TimeText>
'''


face = f'''<?xml version="1.0" encoding="utf-8"?>
<!-- Written by face.py. -->
<WatchFace width="450" height="450" clipShape="CIRCLE">
  <Metadata key="CLOCK_TYPE" value="DIGITAL" />
  <Metadata key="PREVIEW_TIME" value="10:08:32" />
  <Metadata key="STEP_GOAL" value="8000" />
  <UserConfigurations>
    <ColorConfiguration id="accent" displayName="accent" defaultValue="blue">
{"".join(f'      <ColorOption id="{name}" displayName="{name}" colors="{a} {b}" />{chr(10)}' for name, (a, b) in COLORS.items())}    </ColorConfiguration>
    <BooleanConfiguration id="seconds" displayName="seconds" defaultValue="TRUE" />
  </UserConfigurations>
  <Scene backgroundColor="#ff000000">
    <BooleanConfiguration id="seconds">
      <BooleanOption id="TRUE">
        <Group name="secondsRing" x="0" y="0" width="450" height="450">
          <Variant mode="AMBIENT" target="alpha" value="0" />
          <PartDraw x="0" y="0" width="450" height="450">
            <Arc centerX="225" centerY="225" width="440" height="440" startAngle="0" endAngle="6">
              <Transform target="endAngle" value="[SECOND] * 6 + 1" />
              <Stroke color="{ACCENT}" thickness="4" cap="ROUND" />
            </Arc>
          </PartDraw>
        </Group>
      </BooleanOption>
    </BooleanConfiguration>
    <PartText x="75" y="66" width="300" height="34">
      <Text align="CENTER" maxLines="1">{font(26, SOFT)}<Template>%s %s %s<Parameter expression="[DAY_OF_WEEK_S]" /><Parameter expression="[DAY]" /><Parameter expression="[MONTH_S]" /></Template></Font></Text>
    </PartText>
    <DigitalClock x="0" y="92" width="450" height="160">
{clock(136, "MEDIUM", 255, 0, "#ffFFFFFF")}{clock(136, "THIN", 0, 255, "#ffA9B4C6")}    </DigitalClock>
    <ComplicationSlot slotId="0" name="slot_text" displayName="slot_text" supportedTypes="LONG_TEXT SHORT_TEXT EMPTY" x="70" y="246" width="310" height="44">
      <DefaultProviderPolicy primaryProvider="com.pradotec.wearsync/com.pradotec.wearsync.NextEventComplication" primaryProviderType="LONG_TEXT" defaultSystemProvider="NEXT_EVENT" defaultSystemProviderType="LONG_TEXT" />
      <BoundingRoundBox x="0" y="0" width="310" height="44" cornerRadius="22" outlinePadding="2" />
      <Variant mode="AMBIENT" target="alpha" value="0" />
      <Complication type="LONG_TEXT">
        <PartText x="6" y="4" width="298" height="36">
          <Text align="CENTER" ellipsis="TRUE" maxLines="1">{font(25, "#ffE6EDF7")}<Template>%s %s<Parameter expression="[COMPLICATION.TITLE]" /><Parameter expression="[COMPLICATION.TEXT]" /></Template></Font></Text>
        </PartText>
      </Complication>
      <Complication type="SHORT_TEXT">
        {text(6, 4, 298, 36, 25, "#ffE6EDF7", "[COMPLICATION.TEXT]")}
      </Complication>
    </ComplicationSlot>
{"".join(map(small, SLOTS))}  </Scene>
</WatchFace>
'''
(here / "raw/watchface.xml").write_text(face)

strings = {"face_name": ("WearSync", "WearSync"), "accent": ("Color", "Couleur"), "seconds": ("Seconds ring", "Anneau des secondes"), "slot_text": ("Middle line", "Ligne du milieu"), "slot_left": ("Left", "Gauche"), "slot_middle": ("Middle", "Milieu"), "slot_right": ("Right", "Droite"),
           "blue": ("Blue", "Bleu"), "green": ("Green", "Vert"), "orange": ("Orange", "Orange"), "pink": ("Pink", "Rose"), "violet": ("Violet", "Violet"), "white": ("White", "Blanc")}
for index, folder in enumerate(("values", "values-fr")):
    lines = "".join(f'    <string name="{name}">{value[index]}</string>\n' for name, value in strings.items())
    (here / folder / "strings.xml").write_text(f'<?xml version="1.0" encoding="utf-8"?>\n<resources>\n{lines}</resources>\n')

# The preview: drawn here, as the format cannot draw itself.
scale = 2
image = Image.new("RGB", (450 * scale, 450 * scale), "black")
draw = ImageDraw.Draw(image)
roboto = lambda size: ImageFont.truetype(sys.argv[1], size * scale)
middle = lambda x, y, value, size, color: draw.text((x * scale, y * scale), value, font=roboto(size), fill=color, anchor="mm")
arc = lambda box, start, end, color, width: draw.arc([v * scale for v in box], start - 90, end - 90, fill=color, width=width * scale)
arc((3, 3, 447, 447), 0, 193, "#1E90FF", 4)
middle(225, 83, "Mon 28 Dec", 26, "#5CB3FF")
middle(225, 172, "10:08", 136, "white")
middle(225, 268, "14:30 Dentist", 25, "#E6EDF7")
for (_, _, _, x, *_), label, part in zip(SLOTS, ("77%", "5240", "8°"), (0.77, 0.65, 0)):
    arc((x + 4, TOP + 4, x + SIZE - 4, TOP + SIZE - 4), -135, 135, "#1C2533", 6)
    if part:
        arc((x + 4, TOP + 4, x + SIZE - 4, TOP + SIZE - 4), -135, -135 + 270 * part, "#1E90FF", 6)
    middle(x + SIZE / 2, TOP + 58, label, 24, "#E6EDF7")
image.resize((450, 450), Image.LANCZOS).save(here / "drawable-nodpi/preview.png", optimize=True)
