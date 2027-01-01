"""Writes the watch faces, in Google's Watch Face Format, and their previews. Run it after a change, with the path of a font for the preview,
then build.sh."""
import math
import pathlib
import sys
from PIL import Image, ImageDraw, ImageFont
import art

here = pathlib.Path(__file__).parent / "src"
ACCENT, SOFT = "[CONFIGURATION.accent.0]", "[CONFIGURATION.accent.1]"
COLORS = {"blue": ("#ff1E90FF", "#ff5CB3FF"), "green": ("#ff22C38A", "#ff6FE3BB"), "orange": ("#ffFF8A2B", "#ffFFB273"), "pink": ("#ffFF5C8A", "#ffFF9BB7"), "violet": ("#ff9C7BFF", "#ffC4B2FF"), "white": ("#ffE6EDF7", "#ffA9B4C6"),
          "red": ("#ffFF3B3B", "#ffFF8A80"), "gold": ("#ffE0B354", "#ffF0D08A"), "mint": ("#ff7DF0C0", "#ffB8FFDF"), "cyan": ("#ff29D8FF", "#ff9AEFFF"), "black": ("#ff1B1B1B", "#ff3A3F4A")}
SLOTS = [("1", "slot_left", "left", 62, "PhoneBatteryComplication", "RANGED_VALUE", "WATCH_BATTERY", "RANGED_VALUE"),
         ("2", "slot_middle", "middle", 176, "StepsComplication", "RANGED_VALUE", "STEP_COUNT", "SHORT_TEXT"),
         ("3", "slot_right", "right", 290, "WeatherComplication", "SHORT_TEXT", "SUNRISE_SUNSET", "SHORT_TEXT")]
# For faces with two more.
MORE = [("4", "slot_top_left", "top left", 127, "", "", "WATCH_BATTERY", "RANGED_VALUE"), ("5", "slot_top_right", "top right", 225, "", "", "SUNRISE_SUNSET", "SHORT_TEXT")]
SIZE, TOP = 98, 296


def font(size, color, weight="MEDIUM"):
    return f'<Font family="SYNC_TO_DEVICE" size="{size}" weight="{weight}" color="{color}">'


def text(x, y, width, height, size, color, value, weight="MEDIUM"):
    return f'''<PartText x="{x}" y="{y}" width="{width}" height="{height}">
          <Text align="CENTER" ellipsis="TRUE" maxLines="1">{font(size, color, weight)}<Template>%s<Parameter expression="{value}" /></Template></Font></Text>
        </PartText>'''


def icon(x, y, size):
    return f'''<PartImage x="{x}" y="{y}" width="{size}" height="{size}" tintColor="{SOFT}"><Image resource="[COMPLICATION.MONOCHROMATIC_IMAGE]" /></PartImage>'''


def ring(sweep, plate=""):
    middle = SIZE // 2
    back = f'<Ellipse x="2" y="2" width="{SIZE - 4}" height="{SIZE - 4}"><Fill color="{plate}" /></Ellipse>' if plate else ""
    arc = lambda color, end, inner="": f'<Arc centerX="{middle}" centerY="{middle}" width="{SIZE - 8}" height="{SIZE - 8}" startAngle="-135" endAngle="{end}">{inner}<Stroke color="{color}" thickness="6" cap="ROUND" /></Arc>'
    progress = arc(ACCENT, "135", f'<Transform target="endAngle" value="-135 + 270 * {sweep}" />') if sweep else ""
    return f'<PartDraw x="0" y="0" width="{SIZE}" height="{SIZE}">{back}{arc("#40FFFFFF" if plate else "#ff1C2533", "135")}{progress}</PartDraw>'


def small(slot, x, y, plate="", ink="#ffE6EDF7"):
    identifier, name, _, _, provider, kind, system, system_kind = slot
    share = "clamp(([COMPLICATION.RANGED_VALUE_VALUE] - [COMPLICATION.RANGED_VALUE_MIN]) / ([COMPLICATION.RANGED_VALUE_MAX] - [COMPLICATION.RANGED_VALUE_MIN]), 0, 1)"
    label = text(8, 50, SIZE - 16, 30, 24, ink, "[COMPLICATION.TEXT]")
    own = f'primaryProvider="com.pradotec.wearsync/com.pradotec.wearsync.{provider}" primaryProviderType="{kind}" ' if provider else ""
    return f'''    <ComplicationSlot slotId="{identifier}" name="{name}" displayName="{name}" supportedTypes="RANGED_VALUE SHORT_TEXT MONOCHROMATIC_IMAGE EMPTY" x="{x}" y="{y}" width="{SIZE}" height="{SIZE}">
      <DefaultProviderPolicy {own}defaultSystemProvider="{system}" defaultSystemProviderType="{system_kind}" />
      <BoundingOval x="0" y="0" width="{SIZE}" height="{SIZE}" outlinePadding="4" />
      <Variant mode="AMBIENT" target="alpha" value="0" />
      <Complication type="RANGED_VALUE">
        {ring(share, plate)}
        {icon(35, 18, 28)}
        {label}
      </Complication>
      <Complication type="SHORT_TEXT">
        {ring(None, plate)}
        {icon(35, 18, 28)}
        {label}
      </Complication>
      <Complication type="MONOCHROMATIC_IMAGE">
        {ring(None, plate)}
        {icon(29, 29, 40)}
      </Complication>
    </ComplicationSlot>
'''


def clock(size, weight, alpha, ambient, color, format="hh:mm", height=160):
    return f'''      <TimeText format="{format}" hourFormat="SYNC_TO_DEVICE" align="CENTER" x="0" y="0" width="450" height="{height}" alpha="{alpha}">
        <Variant mode="AMBIENT" target="alpha" value="{ambient}" />
        {font(size, color, weight)}</Font>
      </TimeText>
'''


def digital(y, height, size, format="hh:mm", color="#ffFFFFFF", weight="MEDIUM"):
    return f'''    <DigitalClock x="0" y="{y}" width="450" height="{height}">
{clock(size, weight, 255, 0, color, format, height)}{clock(size, "THIN", 0, 255, "#ffA9B4C6", format, height)}    </DigitalClock>
'''


def seconds(inner):
    return f'''    <BooleanConfiguration id="seconds">
      <BooleanOption id="TRUE">
{inner}      </BooleanOption>
    </BooleanConfiguration>
'''


SECONDS_RING = seconds(f'''        <Group name="secondsRing" x="0" y="0" width="450" height="450">
          <Variant mode="AMBIENT" target="alpha" value="0" />
          <PartDraw x="0" y="0" width="450" height="450">
            <Arc centerX="225" centerY="225" width="440" height="440" startAngle="0" endAngle="6">
              <Transform target="endAngle" value="[SECOND] * 6 + 1" />
              <Stroke color="{ACCENT}" thickness="4" cap="ROUND" />
            </Arc>
          </PartDraw>
        </Group>
''')


def date(y, size=26):
    return f'''    <PartText x="75" y="{y}" width="300" height="34">
      <Text align="CENTER" maxLines="1">{font(size, SOFT)}<Template>%s %s %s<Parameter expression="[DAY_OF_WEEK_S]" /><Parameter expression="[DAY]" /><Parameter expression="[MONTH_S]" /></Template></Font></Text>
    </PartText>
'''


def event(x, y, width):
    return f'''    <ComplicationSlot slotId="0" name="slot_text" displayName="slot_text" supportedTypes="LONG_TEXT SHORT_TEXT EMPTY" x="{x}" y="{y}" width="{width}" height="44">
      <DefaultProviderPolicy primaryProvider="com.pradotec.wearsync/com.pradotec.wearsync.NextEventComplication" primaryProviderType="LONG_TEXT" defaultSystemProvider="NEXT_EVENT" defaultSystemProviderType="LONG_TEXT" />
      <BoundingRoundBox x="0" y="0" width="{width}" height="44" cornerRadius="22" outlinePadding="2" />
      <Variant mode="AMBIENT" target="alpha" value="0" />
      <Complication type="LONG_TEXT">
        <PartText x="6" y="4" width="{width - 12}" height="36">
          <Text align="CENTER" ellipsis="TRUE" maxLines="1">{font(25, "#ffE6EDF7")}<Template>%s %s<Parameter expression="[COMPLICATION.TITLE]" /><Parameter expression="[COMPLICATION.TEXT]" /></Template></Font></Text>
        </PartText>
      </Complication>
      <Complication type="SHORT_TEXT">
        {text(6, 4, width - 12, 36, 25, "#ffE6EDF7", "[COMPLICATION.TEXT]")}
      </Complication>
    </ComplicationSlot>
'''


def hand(name, angle, width, length, tail, color, ambient=None):
    """A bar that turns around the middle of the face."""
    hidden = '<Variant mode="AMBIENT" target="alpha" value="0" />' if ambient is None else ""
    bar = lambda paint: f'<RoundRectangle x="{225 - width / 2:g}" y="{225 - length}" width="{width}" height="{length + tail}" cornerRadiusX="{width / 2:g}" cornerRadiusY="{width / 2:g}">{paint}</RoundRectangle>'
    return f'''    <Group name="{name}" x="0" y="0" width="450" height="450" pivotX="0.5" pivotY="0.5">
      {hidden}<Transform target="angle" value="{angle}" />
      <PartDraw x="0" y="0" width="450" height="450">{bar(f'<Fill color="{color}" />')}</PartDraw>
    </Group>
'''


def tick(hour):
    sine, cosine = math.sin(math.radians(hour * 30)), -math.cos(math.radians(hour * 30))
    inner = 190 if hour % 3 == 0 else 200
    return f'<Line startX="{225 + inner * sine:.1f}" startY="{225 + inner * cosine:.1f}" endX="{225 + 214 * sine:.1f}" endY="{225 + 214 * cosine:.1f}"><Stroke color="{"#ffFFFFFF" if hour % 3 == 0 else "#ff6B7A90"}" thickness="{8 if hour % 3 == 0 else 5}" cap="ROUND" /></Line>'


def share(size, thickness, color, expression):
    arc = lambda color, end, inner="": f'<Arc centerX="225" centerY="225" width="{size}" height="{size}" startAngle="0" endAngle="{end}">{inner}<Stroke color="{color}" thickness="{thickness}" cap="ROUND" /></Arc>'
    return f'<PartDraw x="0" y="0" width="450" height="450"><Variant mode="AMBIENT" target="alpha" value="0" />{arc("#ff1C2533", 360)}{arc(color, 360, f"""<Transform target="endAngle" value="clamp({expression}, 1, 100) * 3.6" />""")}</PartDraw>\n'


def slots(*places):
    return "".join(small(slot, x, y) for slot, (x, y) in zip(SLOTS, places))


# Name in both languages, kind of clock, and what is drawn from back to front.
DESIGNS = {
    "essential": (("Essential", "Essentiel"), "DIGITAL", SECONDS_RING + date(66) + digital(92, 160, 136) + event(70, 246, 310) + slots(*((slot[3], TOP) for slot in SLOTS))),
    "bold": (("Large", "Géant"), "DIGITAL", SECONDS_RING + digital(40, 176, 204, "hh", ACCENT, "BOLD") + digital(204, 176, 204, "mm", weight="BOLD") + date(388, 24) + slots((18, 176), (334, 176))),
    "analog": (("Hands", "Aiguilles"), "ANALOG", f'    <PartDraw x="0" y="0" width="450" height="450">{"".join(map(tick, range(12)))}</PartDraw>\n' + date(92, 24) + slots((62, 176), (176, 292), (290, 176))
               + hand("hours", "([HOUR_0_11] * 30) + ([MINUTE] * 0.5)", 16, 112, 22, "#ffFFFFFF", True) + hand("minutes", "([MINUTE] * 6) + ([SECOND] * 0.1)", 11, 172, 22, "#ffE6EDF7", True)
               + seconds(hand("seconds", "[SECOND] * 6", 4, 190, 40, ACCENT))
               + f'    <PartDraw x="0" y="0" width="450" height="450"><Ellipse x="214" y="214" width="22" height="22"><Fill color="{ACCENT}" /></Ellipse></PartDraw>\n'),
    "rings": (("Rings", "Anneaux"), "DIGITAL", share(422, 20, ACCENT, "[STEP_PERCENT]") + share(372, 20, SOFT, "[BATTERY_PERCENT]") + date(88, 24) + digital(112, 128, 108) + event(85, 236, 280) + slots((126, 282), (226, 282))),
}
COMMON = {"accent": ("Color", "Couleur"), "seconds": ("Seconds", "Secondes"), "slot_text": ("Middle line", "Ligne du milieu"), "slot_left": ("Left", "Gauche"), "slot_middle": ("Middle", "Milieu"), "slot_right": ("Right", "Droite"), "slot_top_left": ("Top left", "En haut à gauche"), "slot_top_right": ("Top right", "En haut à droite"),
          "red": ("Red", "Rouge"), "gold": ("Gold", "Or"), "mint": ("Mint", "Menthe"), "cyan": ("Cyan", "Cyan"), "black": ("Black", "Noir"),
          "blue": ("Blue", "Bleu"), "green": ("Green", "Vert"), "orange": ("Orange", "Orange"), "pink": ("Pink", "Rose"), "violet": ("Violet", "Violet"), "white": ("White", "Blanc")}

# The previews are drawn here, as the format cannot draw itself.
scale = 2


class Sheet:
    def __init__(self):
        self.image = Image.new("RGB", (450 * scale, 450 * scale), "black")
        self.draw = ImageDraw.Draw(self.image)

    def text(self, x, y, value, size, color="#E6EDF7", bold=0):
        self.draw.text((x * scale, y * scale), value, font=ImageFont.truetype(sys.argv[1], size * scale), fill=color, anchor="mm", stroke_width=bold, stroke_fill=color)

    def arc(self, size, start, end, color, width, x=225, y=225):
        box = [(x - size / 2) * scale, (y - size / 2) * scale, (x + size / 2) * scale, (y + size / 2) * scale]
        self.draw.arc(box, start - 90, end - 90, fill=color, width=width * scale)

    def slot(self, x, y, label, part):
        middle = SIZE / 2
        self.arc(SIZE - 8, -135, 135, "#1C2533", 6, x + middle, y + middle)
        if part:
            self.arc(SIZE - 8, -135, -135 + 270 * part, "#1E90FF", 6, x + middle, y + middle)
        self.text(x + middle, y + 58, label, 24)

    def hand(self, angle, length, tail, width, color):
        sine, cosine = math.sin(math.radians(angle)), -math.cos(math.radians(angle))
        ends = [(225 - tail * sine, 225 - tail * cosine), (225 + length * sine, 225 + length * cosine)]
        self.draw.line([(x * scale, y * scale) for x, y in ends], fill=color, width=width * scale)
        for x, y in ends:
            self.draw.ellipse([(x - width / 2) * scale, (y - width / 2) * scale, (x + width / 2) * scale, (y + width / 2) * scale], fill=color)


def preview(name):
    sheet = Sheet()
    battery, steps, weather = ("77%", 0.77), ("5240", 0.65), ("8°", 0)
    if name in ("essential", "bold"):
        sheet.arc(444, 0, 193, "#1E90FF", 4)
    if name == "essential":
        sheet.text(225, 83, "Mon 28 Dec", 26, "#5CB3FF")
        sheet.text(225, 172, "10:08", 136, "white")
        sheet.text(225, 268, "14:30 Dentist", 25)
        for slot, value in zip(SLOTS, (battery, steps, weather)):
            sheet.slot(slot[3], TOP, *value)
    elif name == "bold":
        sheet.text(225, 128, "10", 204, "#1E90FF", 6)
        sheet.text(225, 292, "08", 204, "white", 6)
        sheet.text(225, 405, "Mon 28 Dec", 24, "#5CB3FF")
        sheet.slot(18, 176, *battery)
        sheet.slot(334, 176, *steps)
    elif name == "analog":
        for hour in range(12):
            sine, cosine = math.sin(math.radians(hour * 30)), -math.cos(math.radians(hour * 30))
            inner = 190 if hour % 3 == 0 else 200
            sheet.draw.line([((225 + r * sine) * scale, (225 + r * cosine) * scale) for r in (inner, 214)], fill="white" if hour % 3 == 0 else "#6B7A90", width=(8 if hour % 3 == 0 else 5) * scale)
        sheet.text(225, 109, "Mon 28 Dec", 24, "#5CB3FF")
        for place, value in zip(((62, 176), (176, 292), (290, 176)), (battery, steps, weather)):
            sheet.slot(*place, *value)
        sheet.hand(304, 104, 14, 16, "white")
        sheet.hand(51, 166, 16, 11, "#E6EDF7")
        sheet.hand(192, 188, 38, 4, "#1E90FF")
        sheet.draw.ellipse([214 * scale, 214 * scale, 236 * scale, 236 * scale], fill="#1E90FF")
    else:
        for size, color, part in ((442, "#1E90FF", 0.65), (392, "#5CB3FF", 0.77)):
            sheet.arc(size, 0, 360, "#1C2533", 20)
            sheet.arc(size, 0, 360 * part, color, 20)
        sheet.text(225, 105, "Mon 28 Dec", 24, "#5CB3FF")
        sheet.text(225, 176, "10:08", 108, "white")
        sheet.text(225, 258, "14:30 Dentist", 25)
        sheet.slot(126, 282, *battery)
        sheet.slot(226, 282, *steps)
    return sheet.image.resize((450, 450), Image.LANCZOS)


class Scene:
    """A face over a picture. Each part goes into the format and into the preview at once, so that they are alike."""

    def __init__(self, accent, background=None, analog=False):
        self.accent, self.xml, self.files, self.fonts, self.analog = accent, "", {}, set(), analog
        self.sheet = Sheet()
        if background:
            self.files["background"] = background.resize((450, 450), Image.LANCZOS)
            self.sheet.image.paste(background.resize((450 * scale, 450 * scale), Image.LANCZOS))
            self.xml += '    <PartImage x="0" y="0" width="450" height="450"><Variant mode="AMBIENT" target="alpha" value="0" /><Image resource="background" /></PartImage>\n'

    def color(self, color):
        """In the preview."""
        return {ACCENT: COLORS[self.accent][0], SOFT: COLORS[self.accent][1]}.get(color, color)[-6:]

    def write(self, x, y, value, size, color, family=None, shadow=False, anchor="mm"):
        font = ImageFont.truetype(str(art.FONTS / f"{family}.ttf") if family else sys.argv[1], size * scale)
        if shadow:
            self.sheet.draw.text((x * scale, y * scale + 4), value, font=font, fill="#00000070", anchor=anchor)
        self.sheet.draw.text((x * scale, y * scale), value, font=font, fill="#" + self.color(color), anchor=anchor)

    def time(self, middle, size, family, color="#ffFFFFFF", format="hh:mm", x=0, night="#ffA9B4C6", width=450):
        self.fonts.add(family)
        height = int(size * 1.5)
        y = middle - height // 2
        line = lambda paint, alpha, ambient: f'''      <TimeText format="{format}" hourFormat="SYNC_TO_DEVICE" align="CENTER" x="0" y="0" width="{width}" height="{height}" alpha="{alpha}">
        <Variant mode="AMBIENT" target="alpha" value="{ambient}" />
        <Font family="{family}" size="{size}" color="{paint}"></Font>
      </TimeText>
'''
        self.xml += f'''    <DigitalClock x="{x}" y="{y}" width="{width}" height="{height}">
{line(color, 255, 0)}{line(night, 0, 255)}    </DigitalClock>
'''
        self.write(x + width / 2, middle, {"hh:mm": "10:08", "hh": "10", "mm": "08"}[format], size, color, family)
        return self

    def date(self, middle, size=24, color=SOFT, night=True):
        part = date(middle - 17, size).replace(SOFT, color)
        self.xml += part if night else part.replace('height="34">', 'height="34"><Variant mode="AMBIENT" target="alpha" value="0" />')
        self.write(225, middle, "Mon 28 Dec", size, color)
        return self

    def slots(self, *places, plate="#99000000", ink="#ffE6EDF7", which=None):
        """Battery of the iPhone, steps and weather, in this order. None leaves one out."""
        for slot, place, (label, part) in zip(which or SLOTS, places, (("77%", .77), ("5240", .65), ("8°", 0)) if not which else (("82%", .82), ("19:29", 0))):
            if place is None:
                continue
            x, y = place
            self.xml += small(slot, x, y, plate, ink)
            layer = Image.new("RGBA", self.sheet.image.size)
            draw = ImageDraw.Draw(layer)
            draw.ellipse([(x + 2) * scale, (y + 2) * scale, (x + SIZE - 2) * scale, (y + SIZE - 2) * scale], fill="#" + plate[3:] + plate[1:3])
            box = [(x + 4) * scale, (y + 4) * scale, (x + SIZE - 4) * scale, (y + SIZE - 4) * scale]
            draw.arc(box, 135, 405, fill="#FFFFFF40", width=6 * scale)
            if part:
                draw.arc(box, 135, 135 + 270 * part, fill="#" + self.color(ACCENT), width=6 * scale)
            self.sheet.image.paste(layer, (0, 0), layer)
            self.write(x + SIZE / 2, y + 58, label, 24, ink)
        return self

    def turn(self, name, image, expression, angle, pivot, tint=False, optional=False):
        """A picture that turns around the middle of the face. [pivot]: where that middle is, from its top."""
        self.files[name] = image
        x, y = round(225 - image.width / 2), round(225 - pivot)
        paint = f' tintColor="{ACCENT}"' if tint else ""
        group = f'''    <Group name="{name}" x="0" y="0" width="450" height="450" pivotX="0.5" pivotY="0.5">
      <Variant mode="AMBIENT" target="alpha" value="0" /><Transform target="angle" value="{expression}" />
      <PartImage x="{x}" y="{y}" width="{image.width}" height="{image.height}"{paint}><Image resource="{name}" /></PartImage>
    </Group>
'''
        self.xml += seconds(group) if optional else group
        layer = Image.new("RGBA", (450 * scale, 450 * scale))
        shown = image.resize((image.width * scale, image.height * scale), Image.LANCZOS)
        if tint:
            plain = Image.new("RGBA", shown.size, "#" + self.color(ACCENT))
            plain.putalpha(shown.getchannel("A"))
            shown = plain
        layer.paste(shown, (x * scale, y * scale))
        layer = layer.rotate(-angle, Image.BICUBIC)
        self.sheet.image.paste(layer, (0, 0), layer)
        return self

    def hands(self, hour, minute, second=None, tint=True, cap="#ffE5E7EB"):
        """Each hand: length, tail, width, shape, color and what art.hand takes besides. At night they give way to thin grey ones."""
        self.files["night"] = art.night_ticks().resize((450, 450), Image.LANCZOS)
        self.xml += '    <PartImage x="0" y="0" width="450" height="450" alpha="0"><Variant mode="AMBIENT" target="alpha" value="255" /><Image resource="night" /></PartImage>\n'
        for name, angle, width, length in (("nightHours", "([HOUR_0_11] * 30) + ([MINUTE] * 0.5)", 8, 108), ("nightMinutes", "[MINUTE] * 6", 6, 168)):
            self.xml += f'''    <Group name="{name}" x="0" y="0" width="450" height="450" pivotX="0.5" pivotY="0.5" alpha="0">
      <Variant mode="AMBIENT" target="alpha" value="255" /><Transform target="angle" value="{angle}" />
      <PartDraw x="0" y="0" width="450" height="450"><RoundRectangle x="{225 - width / 2:g}" y="{225 - length}" width="{width}" height="{length}" cornerRadiusX="{width / 2:g}" cornerRadiusY="{width / 2:g}"><Fill color="#ffA9B4C6" /></RoundRectangle></PartDraw>
    </Group>
'''
        for name, expression, angle, part in (("hours", "([HOUR_0_11] * 30) + ([MINUTE] * 0.5)", 304, hour), ("minutes", "([MINUTE] * 6) + ([SECOND] * 0.1)", 51, minute), ("seconds", "[SECOND] * 6", 192, second)):
            if part:
                self.turn(name, art.hand(*part), expression, angle, part[0] + 8, tint=tint and name == "seconds", optional=name == "seconds")
        if cap:
            for size, paint in ((18, cap), (8, "#ff111317")):
                self.xml += f'    <PartDraw x="0" y="0" width="450" height="450"><Variant mode="AMBIENT" target="alpha" value="0" /><Ellipse x="{225 - size / 2:g}" y="{225 - size / 2:g}" width="{size}" height="{size}"><Fill color="{paint}" /></Ellipse></PartDraw>\n'
                self.sheet.draw.ellipse([(225 - size / 2) * scale, (225 - size / 2) * scale, (225 + size / 2) * scale, (225 + size / 2) * scale], fill="#" + paint[-6:])
        return self

    def ring(self):
        self.xml += SECONDS_RING
        self.sheet.arc(444, 0, 193, "#" + self.color(ACCENT), 4)
        return self

    def raw(self, xml, draw=None):
        self.xml += xml
        if draw:
            draw(self)
        return self


LOW = ((76, 300), (176, 322), (276, 300))
SIDES = ((36, 176), None, (316, 176))


def spectrum_cover():
    """Hides the part of the ring that the minute has not reached."""
    xml = '    <PartDraw x="0" y="0" width="450" height="450"><Arc centerX="225" centerY="225" width="395" height="395" startAngle="48" endAngle="360"><Transform target="startAngle" value="[MINUTE] * 6 + [SECOND] * 0.1" /><Stroke color="#ff000000" thickness="42" cap="BUTT" /></Arc></PartDraw>\n    <PartDraw x="0" y="0" width="450" height="450"><Variant mode="AMBIENT" target="alpha" value="0" /><Arc centerX="225" centerY="225" width="395" height="395" startAngle="0" endAngle="360"><Stroke color="#30FFFFFF" thickness="3" cap="BUTT" /></Arc></PartDraw>\n'
    return xml, lambda scene: (scene.sheet.arc(395 + 42, 51, 360, "black", 42), scene.sheet.arc(398, 0, 360, "#2b2b2b", 3))


def lcd_date(scene):
    scene.write(225, 152, "Mon 28 Dec", 24, "#ff2a3126")


def gauges(scene):
    """The steps of the day and the charge of the watch, as two needles."""
    for x, expression, angle, name in ((119.25, "[STEP_PERCENT]", 65, "STEPS"), (330.75, "[BATTERY_PERCENT]", 82, "POWER")):
        y = 166.5
        scene.xml += f'''    <Group name="{name.lower()}" x="{round(x - 90)}" y="{round(y - 90)}" width="180" height="180" pivotX="0.5" pivotY="0.5">
      <Variant mode="AMBIENT" target="alpha" value="0" /><Transform target="angle" value="-135 + 270 * clamp({expression}, 0, 100) / 100" />
      <PartDraw x="0" y="0" width="180" height="180"><RoundRectangle x="87" y="26" width="6" height="76" cornerRadiusX="3" cornerRadiusY="3"><Fill color="{ACCENT}" /></RoundRectangle><Ellipse x="81" y="81" width="18" height="18"><Fill color="#ffE5E7EB" /></Ellipse></PartDraw>
    </Group>
    <PartText x="{round(x - 50)}" y="{round(y + 34)}" width="100" height="24"><Variant mode="AMBIENT" target="alpha" value="0" /><Text align="CENTER" maxLines="1">{font(17, "#ffA9B4C6")}{name}</Font></Text></PartText>
'''
        turn = math.radians(-135 + 2.7 * angle)
        far = (x + 64 * math.sin(turn), y - 64 * math.cos(turn))
        near = (x - 12 * math.sin(turn), y + 12 * math.cos(turn))
        scene.sheet.draw.line([(px * scale, py * scale) for px, py in (near, far)], fill="#" + scene.color(ACCENT), width=6 * scale)
        scene.sheet.draw.ellipse([(x - 9) * scale, (y - 9) * scale, (x + 9) * scale, (y + 9) * scale], fill="#E5E7EB")
        scene.write(x, y + 46, name, 17, "#ffA9B4C6")


def markers(scene):
    """The steps on the left, the charge of the watch on the right, and the second on the ruler."""
    for name, expression, angle, side in (("stepsMark", "-144 + 108 * clamp([STEP_PERCENT], 0, 100) / 100", -144 + 108 * .65, -1), ("powerMark", "144 - 108 * clamp([BATTERY_PERCENT], 0, 100) / 100", 144 - 108 * .82, 1)):
        scene.xml += f'''    <Group name="{name}" x="0" y="0" width="450" height="450" pivotX="0.5" pivotY="0.5">
      <Variant mode="AMBIENT" target="alpha" value="0" /><Transform target="angle" value="{expression}" />
      <PartDraw x="0" y="0" width="450" height="450"><RoundRectangle x="220" y="4" width="10" height="30" cornerRadiusX="5" cornerRadiusY="5"><Fill color="{ACCENT}" /></RoundRectangle></PartDraw>
    </Group>
'''
        sine, cosine = math.sin(math.radians(angle)), -math.cos(math.radians(angle))
        scene.sheet.draw.line([((225 + d * sine) * scale, (225 + d * cosine) * scale) for d in (193, 219)], fill="#" + scene.color(ACCENT), width=10 * scale)
    scene.xml += seconds(f'''    <Group name="secondMark" x="86" y="271" width="18" height="16">
      <Variant mode="AMBIENT" target="alpha" value="0" /><Transform target="x" value="86 + [SECOND] * 260 / 60" />
      <PartDraw x="0" y="0" width="18" height="16"><Line startX="9" startY="2" endX="9" endY="13"><Stroke color="{ACCENT}" thickness="6" cap="ROUND" /></Line></PartDraw>
    </Group>
''')
    x = 95 + 32 * 260 / 60
    scene.sheet.draw.line([(x * scale, 273 * scale), (x * scale, 284 * scale)], fill="#" + scene.color(ACCENT), width=6 * scale)


def instrument(accent, color, dim, night):
    return Scene(accent, art.instrument(color, dim)).raw("", markers).slots((127, 34), (225, 34), which=MORE, plate="#26FF0000" if accent == "red" else "#1AFFFFFF", ink=ACCENT) \
        .time(178, 74, "michroma", ACCENT, night=night).slots((68, 292), (176, 312), (284, 292), plate="#26FF0000" if accent == "red" else "#1AFFFFFF", ink=ACCENT)


SCENES = {
    "nightred": (("Red night", "Nuit rouge"), lambda: instrument("red", "#ff3b3b", "#7a1414", "#ff9E1C1C")),
    "instrument": (("Instrument", "Instrument"), lambda: instrument("white", "#e6edf7", "#55606f", "#ffA9B4C6")),
    "tactical": (("Tactical", "Tactique"), lambda: Scene("green", art.tactical()).date(112, color="#ffC6D39A").time(196, 116, "blackops", "#ffE9F2C8").slots((70, 276), (176, 304), (282, 276), plate="#B3000000")),
    "desert": (("Desert", "Désert"), lambda: Scene("orange", art.desert()).date(112, color="#ffFFE3B0").time(196, 116, "blackops", "#ffFFF1D0").slots((70, 276), (176, 304), (282, 276), plate="#B3000000")),
    "cockpit": (("Cockpit", "Cockpit"), lambda: Scene("red", art.cockpit()).raw("", gauges).time(310, 72, "orbitron", "#ffF1F5F9").date(50, 22).slots((176, 346), None, None, plate="#99000000")),
    "prestige": (("Prestige", "Prestige"), lambda: Scene("gold", art.prestige(), True).date(302, 20).hands((92, 16, 20, "sword", "#e9c46a", None, "#fff6dc"), (146, 18, 16, "sword", "#e9c46a", None, "#fff6dc"), (160, 42, 3, "bar", "#ffffff"), cap="#ffE0B354")),
    "stealth": (("Stealth", "Furtif"), lambda: Scene("orange", art.stealth(), True).slots(None, (176, 268), None, plate="#66000000").hands((104, 18, 20, "bar", "#6b727d", None, "#2a2e35"), (166, 20, 15, "bar", "#6b727d", None, "#2a2e35"), (182, 46, 4, "bar", "#ffffff"), cap="#ff6B727D")),
    "expedition": (("Expedition", "Expédition"), lambda: Scene("orange", art.expedition(), True).slots((84, 176), (176, 264), (268, 176), plate="#B3000000").date(142, 22, "#ffFFFFFF").hands((92, 16, 20, "sword", "#f8fafc", None, "#ffb27a"), (150, 18, 16, "sword", "#f8fafc", None, "#ffb27a"), (164, 44, 4, "bar", "#ffffff"))),
    "hybrid": (("Hybrid", "Hybride"), lambda: Scene("red", art.hybrid(), True).time(137, 50, "orbitron", "#ffE6F0FF").slots((62, 176), (176, 276), (290, 176), plate="#99000000").hands((104, 18, 18, "dauphine", "#ffffff", "#a8b6ca"), (166, 20, 14, "dauphine", "#ffffff", "#a8b6ca"), (178, 46, 4, "bar", "#ffffff"))),
    "aurora": (("Northern lights", "Aurore boréale"), lambda: Scene("mint", art.aurora()).date(92).time(165, 118, "josefin").slots(*LOW)),
    "dunes": (("Dunes", "Dunes"), lambda: Scene("orange", art.dunes()).date(70, color="#ffFFE3C2").time(140, 104, "quicksand").slots(*LOW)),
    "ocean": (("Ocean", "Océan"), lambda: Scene("cyan", art.ocean()).ring().time(200, 132, "comfortaa").date(118).slots(*LOW)),
    "nebula": (("Nebula", "Nébuleuse"), lambda: Scene("pink", art.nebula()).date(112).time(198, 124, "righteous").slots(*LOW)),
    "synthwave": (("Synthwave", "Synthwave"), lambda: Scene("cyan", art.synthwave()).time(190, 100, "orbitron").date(292, color="#ffFFFFFF").slots((62, 312), None, (290, 312))),
    "contours": (("Contours", "Relief"), lambda: Scene("green", art.contours()).ring().time(140, 150, "bebas", ACCENT, "hh").time(275, 150, "bebas", "#ffFFFFFF", "mm").slots(*SIDES).date(372)),
    "forest": (("Forest", "Forêt"), lambda: Scene("white", art.forest()).date(84, color="#ffE6F0EC").time(158, 122, "josefin").slots(*LOW)),
    "moon": (("Moon", "Lune"), lambda: Scene("white", art.moon()).time(215, 128, "josefin").date(294, color="#ffF4F1E6").slots((72, 312), None, (280, 312))),
    "seigaiha": (("Japan", "Japon"), lambda: Scene("gold", art.seigaiha()).time(176, 108, "playfair").date(252, color="#ffFFE9C7").slots((62, 312), None, (290, 312))),
    "marble": (("Marble", "Marbre"), lambda: Scene("gold", art.marble()).date(116).time(200, 124, "playfair", "#ffFFF6DF").slots(*LOW)),
    "rain": (("Code", "Code"), lambda: Scene("green", art.rain()).time(205, 100, "jetbrains", "#ffC8FFD6").date(282).slots((62, 312), None, (290, 312))),
    "pixels": (("Pixels", "Pixels"), lambda: Scene("white", art.pixels()).time(170, 62, "pressstart").date(232, color="#ffFFFFFF").slots((62, 312), None, (290, 312))),
    "fluid": (("Silk", "Soie"), lambda: Scene("white", art.fluid(["#ff6ec7", "#7b5cff", "#2ad4ff", "#ffb36b"], 3)).time(140, 176, "righteous", "#ffFFFFFF", "hh").time(292, 176, "righteous", "#ffFFFFFF", "mm").date(392, color="#ffFFFFFF")),
    "ember": (("Ember", "Braise"), lambda: Scene("orange", art.fluid(["#ff4d1c", "#3b0a12", "#ffa62b", "#7a1022"], 8)).date(104, color="#ffFFE3C2").time(200, 128, "comfortaa").slots(*LOW)),
    "lagoon": (("Lagoon", "Lagon"), lambda: Scene("cyan", art.fluid(["#00c2a8", "#053b6b", "#5ef2d6", "#0a7bd1"], 14)).date(104, color="#ffE6FFFA").time(200, 142, "bebas").slots(*LOW)),
    "spectrum": (("Spectrum", "Spectre"), lambda: Scene("white", art.spectrum()).raw(*spectrum_cover()).date(132).time(206, 118, "quicksand").slots((126, 262), (226, 262), plate="#00000000")),
    "orbit": (("Orbit", "Orbite"), lambda: Scene("orange", art.space_dial(), True).turn("hours", art.planet(74, ("#c98b4b", "#f3dcae"), 2, True), "([HOUR_0_11] * 30) + ([MINUTE] * 0.5)", 304, 37 + .47 * 225)
              .turn("minutes", art.planet(46, ("#1e6fd9", "#7fe0b0"), 5), "([MINUTE] * 6) + ([SECOND] * 0.1)", 51, 23 + .76 * 225).turn("seconds", art.planet(13, ("#ffffff", "#cbd5e1"), 1), "[SECOND] * 6", 192, 7 + .95 * 225, optional=True).time(345, 54, "quicksand")),
    "radar": (("Radar", "Radar"), lambda: Scene("mint", art.radar()).turn("beam", art.sweep(), "[SECOND] * 6", 192, 225, optional=True).time(200, 104, "orbitron", "#ffD1FFE8").date(140).slots((126, 262), (226, 262), plate="#99000000")),
    "lcd": (("Retro", "Rétro"), lambda: Scene("white", art.lcd()).time(222, 98, "dseg", "#ff1d231a").date(152, color="#ff2a3126", night=False).slots((76, 322), (176, 340), (276, 322))),
    "dress": (("Evening", "Soirée"), lambda: Scene("gold", art.dress(), True).date(312, 20).hands((112, 18, 18, "dauphine", "#ffe9b0", "#a97c26"), (168, 20, 14, "dauphine", "#ffe9b0", "#a97c26"), (178, 44, 3, "bar", "#ffffff"), cap="#ffE0B354")),
    "diver": (("Diver", "Plongée"), lambda: Scene("orange", art.diver(), True).slots(None, (176, 262), None).hands((98, 18, 24, "sword", "#f1f5f9", None, "#b8ffdf"), (152, 20, 18, "sword", "#f1f5f9", None, "#b8ffdf"), (160, 44, 5, "needle", "#ffffff", None, "#ffffff"))),
    "pilot": (("Pilot", "Pilote"), lambda: Scene("orange", art.pilot(), True).slots(None, (176, 252), None).hands((96, 16, 24, "sword", "#8a8f8c", None, "#efe7c6"), (162, 18, 18, "sword", "#8a8f8c", None, "#efe7c6"), (176, 44, 4, "bar", "#ffffff"))),
    "bauhaus": (("Bauhaus", "Bauhaus"), lambda: Scene("black", art.bauhaus(), True).hands((104, 0, 22, "bar", "#1b1b1b"), (170, 0, 12, "bar", "#1b1b1b"), (176, 40, 4, "bar", "#ffffff"), cap="#ffF3EDE0")),
    "roman": (("Roman", "Romain"), lambda: Scene("blue", art.roman(), True).hands((100, 16, 20, "leaf", "#1b3fa0"), (164, 18, 15, "leaf", "#1b3fa0"), (172, 46, 3, "needle", "#ffffff"), cap="#ff1B3FA0")),
    "carbon": (("Carbon", "Carbone"), lambda: Scene("red", art.carbon(), True).slots((62, 176), (176, 282), (290, 176)).hands((104, 20, 18, "round", "#f8fafc", None, "#1a1c20"), (168, 22, 14, "round", "#f8fafc", None, "#1a1c20"), (182, 48, 5, "bar", "#ffffff"))),
    "emerald": (("Emerald", "Émeraude"), lambda: Scene("white", art.guilloche(), True).date(310, 20).hands((110, 18, 17, "dauphine", "#ffffff", "#9aa7b6"), (168, 20, 13, "dauphine", "#ffffff", "#9aa7b6"), (178, 44, 3, "bar", "#ffffff"))),
    "rose": (("Rose gold", "Or rose"), lambda: Scene("white", art.rose(), True).slots(None, (176, 262), None, plate="#73401C22").hands((104, 16, 15, "leaf", "#ffffff"), (166, 18, 11, "leaf", "#ffffff"), (174, 42, 3, "needle", "#ffffff"))),
}
INFO = (here / "essential/res/xml/watch_face_info.xml").read_text()
ALL = {**{name: (title, lambda name=name, kind=kind, body=body: (kind, body, preview(name), {}, (), "blue")) for name, (title, kind, body) in DESIGNS.items()},
       **{name: (title, lambda make=make: (lambda scene: ("ANALOG" if scene.analog else "DIGITAL", scene.xml, scene.sheet.image.resize((450, 450), Image.LANCZOS), scene.files, scene.fonts, scene.accent))(make())) for name, (title, make) in SCENES.items()}}
app = here.parent.parent / "app/src/main"
phone = here.parent.parent.parent / "ios"
for name, (title, make) in ALL.items():
    kind, body, shown, files, fonts, accent = make()
    res = here / name / "res"
    for folder in ("raw", "xml", "values", "values-fr", "drawable-nodpi", *(("font",) if fonts else ())):
        (res / folder).mkdir(parents=True, exist_ok=True)
    for file, image in files.items():
        image.save(res / f"drawable-nodpi/{file.lower()}.webp", quality=88, method=6, lossless=image.mode == "RGBA")
    for font_name in fonts:
        (res / f"font/{font_name}.ttf").write_bytes((art.FONTS / f"{font_name}.ttf").read_bytes())
    (res / "xml/watch_face_info.xml").write_text(INFO)
    (res / "raw/watchface.xml").write_text(f'''<?xml version="1.0" encoding="utf-8"?>
<!-- Written by face.py. -->
<WatchFace width="450" height="450" clipShape="CIRCLE">
  <Metadata key="CLOCK_TYPE" value="{kind}" />
  <Metadata key="PREVIEW_TIME" value="10:08:32" />
  <Metadata key="STEP_GOAL" value="8000" />
  <UserConfigurations>
    <ColorConfiguration id="accent" displayName="accent" defaultValue="{accent}">
{"".join(f'      <ColorOption id="{color}" displayName="{color}" colors="{a} {b}" />{chr(10)}' for color, (a, b) in COLORS.items())}    </ColorConfiguration>
{"" if "[SECOND]" not in body or name == "rings" else '    <BooleanConfiguration id="seconds" displayName="seconds" defaultValue="TRUE" />' + chr(10)}  </UserConfigurations>
  <Scene backgroundColor="#ff000000">
{body}  </Scene>
</WatchFace>
''')
    for index, folder in enumerate(("values", "values-fr")):
        lines = "".join(f'    <string name="{key}">{value[index]}</string>\n' for key, value in {"face_name": [f"WearSync {part}" for part in title], **COMMON}.items())
        (res / folder / "strings.xml").write_text(f'<?xml version="1.0" encoding="utf-8"?>\n<resources>\n{lines}</resources>\n')
    shown.save(res / "drawable-nodpi/preview.webp", quality=90, method=6)
    # The same pictures in both apps, cut round.
    shown.resize((160, 160), Image.LANCZOS).save(app / f"res/drawable-nodpi/face_{name}.webp", quality=85, method=6)
    folder = phone / f"WearSync/Assets.xcassets/Faces/face-{name}.imageset"
    folder.mkdir(parents=True, exist_ok=True)
    shown.save(folder / "face.jpg", quality=86, optimize=True)
    (folder / "Contents.json").write_text('{\n  "images" : [\n    { "filename" : "face.jpg", "idiom" : "universal" }\n  ],\n  "info" : { "author" : "xcode", "version" : 1 }\n}\n')

# The list, for both apps.
for index, folder in enumerate(("values", "values-fr")):
    lines = "".join(f'    <string name="face_{name}">{title[index]}</string>\n' for name, (title, _) in ALL.items())
    (app / f"res/{folder}/face_names.xml").write_text(f'<?xml version="1.0" encoding="utf-8"?>\n<!-- Written by watchface/face.py. -->\n<resources>\n{lines}</resources>\n')
entries = "\n".join(f'    {name.upper()}("{name}", R.string.face_{name}, R.drawable.face_{name}, R.string.watch_face_token_{name}),' for name in ALL)
(app / "kotlin/com/pradotec/wearsync/FaceDesign.kt").write_text(f'''package com.pradotec.wearsync

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes

/** WearSync's watch faces. Written by watchface/face.py. */
enum class FaceDesign(val id: String, @param:StringRes val title: Int, @param:DrawableRes val preview: Int, @param:StringRes val token: Int) {{
{entries}
}}
''')
cases = "\n".join(f'    case {name}' for name in ALL)
titles = "\n".join(f'        case .{name}: isFrench ? "{title[1]}" : "{title[0]}"' for name, (title, _) in ALL.items())
(phone / "WearSyncCore/Sources/WearSyncCore/FaceDesign.swift").write_text(f'''/// WearSync's own watch faces, which are in the watch app. Written by wear-os/watchface/face.py.
public enum FaceDesign: String, CaseIterable, Identifiable, Sendable {{
{cases}

    public var id: String {{ rawValue }}

    public func title(isFrench: Bool) -> String {{
        switch self {{
{titles}
        }}
    }}
}}
''')
(here.parent / "faces.txt").write_text("\n".join(ALL) + "\n")
