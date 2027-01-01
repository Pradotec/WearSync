"""The pictures of the watch faces: backgrounds, dials and hands. All are computed here, from nothing else."""
import math
import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont
import pathlib

N = 900  # drawn twice as large as shown
FONTS = pathlib.Path(__file__).parent / "fonts"
Y, X = np.mgrid[0:N, 0:N] / (N - 1)
R = np.hypot(X - .5, Y - .5) * 2
A = np.degrees(np.arctan2(X - .5, -(Y - .5))) % 360


def rgb(text):
    return np.array([int(text[i:i + 2], 16) for i in (1, 3, 5)], float)


def ramp(values, *stops):
    """Colours along 0 to 1: pairs of place and colour."""
    places = [p for p, _ in stops]
    colors = np.array([rgb(c) for _, c in stops])
    return np.stack([np.interp(values, places, colors[:, i]) for i in range(3)], -1)


def noise(seed, cells, octaves=5, stretch=1):
    random, total, weight = np.random.default_rng(seed), np.zeros((N, N)), 1
    for octave in range(octaves):
        size = cells * 2 ** octave
        grid = random.random((size + 1, max(2, size // stretch) + 1)).astype(np.float32)
        total += weight * np.asarray(Image.fromarray(grid).resize((N, N), Image.BICUBIC), float)
        weight /= 2
    return (total - total.min()) / (total.max() - total.min())


def line(seed, height, rough, octaves=6):
    """A ridge: for each column, where the ground starts."""
    random, total = np.random.default_rng(seed), np.zeros(N)
    for octave in range(octaves):
        count = 3 * 2 ** octave
        total += np.interp(np.linspace(0, count, N), np.arange(count + 1), random.random(count + 1) - .5) / 1.9 ** octave
    return height + rough * total


def smooth(x, low, high):
    t = np.clip((x - low) / (high - low), 0, 1)
    return t * t * (3 - 2 * t)


def mix(below, above, alpha):
    return below + (above - below) * (alpha[..., None] if np.ndim(alpha) == 2 else alpha)


def picture(values):
    return Image.fromarray(np.clip(values, 0, 255).astype("uint8"), "RGB")


def stars(image, seed, count, low=0, high=1, bright=1.0):
    random = np.random.default_rng(seed)
    glow = Image.new("RGB", (N, N))
    draw = ImageDraw.Draw(glow)
    for _ in range(count):
        x, y, size = random.random() * N, (low + random.random() * (high - low)) * N, random.random() ** 4 * 3.4 + .7
        light = int((90 + 165 * random.random()) * bright)
        draw.ellipse((x - size, y - size, x + size, y + size), fill=(light, light, min(255, int(light * 1.12))))
    glow = ImageChops.add(glow, glow.filter(ImageFilter.GaussianBlur(5)))
    return ImageChops.add(image, glow)


def grain(values, seed, amount):
    return values + (np.random.default_rng(seed).random((N, N, 1)) - .5) * amount


# Landscapes and skies, darker where the texts are.

def aurora():
    sky = ramp(Y, (0, "#02040f"), (.55, "#062033"), (1, "#0a2a3a"))
    for seed, color, base, height in ((1, "#19ffa3", .60, .42), (2, "#22d3ee", .52, .36), (3, "#a855f7", .42, .34)):
        crest = line(seed, base, .30, 4)
        rays = noise(seed + 40, 90, 1)[:1] * .55 + .45
        fall = np.where(Y < crest, np.exp(-(crest - Y) / height * 2.6), np.exp(-(Y - crest) * 26))
        sky += rgb(color) * (fall * rays * (noise(seed + 9, 3, 2)[:1] * .8 + .15))[..., None] * .62
    image = stars(picture(sky), 4, 220, 0, .7)
    sky = np.asarray(image, float)
    for seed, height, rough, color in ((11, .80, .20, "#0a1b28"), (12, .90, .16, "#050d15")):
        sky = mix(sky, rgb(color), smooth(Y, line(seed, height, rough), line(seed, height, rough) + .004))
    return picture(sky)


def dunes():
    sky = ramp(Y, (0, "#2b1055"), (.30, "#8e2c7a"), (.52, "#ff6a5b"), (.68, "#ffc371"))
    sun = np.hypot(X - .5, Y - .56)
    sky += rgb("#ffd28a") * (np.exp(-sun * 7) * .55)[..., None]
    sky = mix(sky, ramp(Y, (.38, "#fff3c4"), (.72, "#ff9a56")), 1 - smooth(sun, .158, .162))
    for i, (height, rough, color) in enumerate(((.66, .10, "#b0416b"), (.74, .12, "#7a2a63"), (.83, .12, "#4a1c52"), (.92, .10, "#230d33"))):
        ridge = line(20 + i, height, rough, 3)
        sky = mix(sky, rgb(color) * (1.12 - .5 * np.clip(Y - ridge, 0, 1)[..., None]), smooth(Y, ridge, ridge + .003))
    return picture(grain(sky, 1, 5))


def ocean():
    sea = ramp(Y, (0, "#041a33"), (1, "#020913"))
    for i in range(9):
        height = .30 + i * .085
        wave = height + .030 * np.sin(X * (5 + i * .6) * math.pi + i * 1.7) + .012 * np.sin(X * 17 + i * 2.3)
        color = ramp(np.array(i / 8), (0, "#1a7fb5"), (.5, "#0c4f85"), (1, "#041f3f"))
        body = color * (1 - .6 * np.clip((Y - wave) / .14, 0, 1)[..., None])
        sea = mix(sea, body, smooth(Y, wave, wave + .003))
        sea += rgb("#8be9ff") * (np.exp(-np.abs(Y - wave) * 420) * .42)[..., None]
    moon = np.hypot(X - .70, Y - .17)
    sea += rgb("#dff6ff") * (np.exp(-moon * 11) * .35 + (1 - smooth(moon, .052, .056)) * .9)[..., None]
    return picture(sea)


def nebula():
    a, b, c = noise(5, 3, 7), noise(6, 2, 7), noise(7, 4, 7)
    space = ramp(a * .9, (.25, "#03020c"), (.5, "#1b0f4a"), (.72, "#7b2ff7"), (.95, "#ff8ad8"))
    space = mix(space, ramp(b, (.4, "#020617"), (.7, "#0e7490"), (1, "#a5f3fc")), smooth(c, .45, .9) * .75)
    dark = smooth(noise(8, 3, 6), .35, .75)
    return stars(picture(space * (.30 + .75 * dark)[..., None]), 9, 480)


def synthwave():
    horizon = .60
    sky = ramp(Y, (0, "#0b0221"), (.35, "#3b0a6b"), (horizon, "#ff2e9a"))
    sun = np.hypot(X - .5, Y - .42)
    bands = (np.sin((Y - .2) * 150) > -.2 + (.60 - Y) * 4) | (Y < .40)
    sky = mix(sky, ramp(Y, (.16, "#ffe45e"), (.62, "#ff2e9a")), (1 - smooth(sun, .232, .236)) * bands)
    sky += rgb("#ff5ec4") * (np.exp(-np.clip(sun - .234, 0, 1) * 16) * .22)[..., None]
    sky = np.asarray(stars(picture(sky), 3, 150, 0, .4, .9), float)
    depth = np.clip((Y - horizon) / (1 - horizon), 1e-4, 1)
    rows, columns = np.abs((1 / (depth * 1.1 + .09) * 2.2) % 1 - .5), np.abs(((X - .5) / (depth + .07) * 2.6) % 1 - .5)
    thin = .46 - .03 * (1 - depth)
    grid = np.maximum(smooth(rows, thin, .5), smooth(columns, thin, .5)) * smooth(depth, 0, .10)
    floor = ramp(depth, (0, "#4a0a6b"), (1, "#0b0221")) + rgb("#29f0ff") * grid[..., None] * .95
    return picture(np.where((Y > horizon)[..., None], floor, sky))


def fluid(colors, seed):
    total, weights = np.zeros((N, N, 3)), np.zeros((N, N))
    random = np.random.default_rng(seed)
    x, y = X + .20 * (noise(seed, 2, 2) - .5), Y + .20 * (noise(seed + 1, 2, 2) - .5)
    for i, color in enumerate(colors * 2):
        angle = i / len(colors) / 2 * 2 * math.pi + random.random() * .5
        reach = .26 + .22 * random.random()
        w = 1 / (np.hypot(x - .5 - reach * math.cos(angle), y - .5 - reach * math.sin(angle)) ** 3 + .008)
        total += rgb(color) * w[..., None]
        weights += w
    return picture(grain(total / weights[..., None] * (1.04 - .30 * R ** 2)[..., None], 2, 6))


def contours():
    height = noise(31, 3, 3) * 13
    lines = smooth(np.abs(height % 1 - .5), .455, .5)
    thick = smooth(np.abs(height / 4 % 1 - .5), .480, .5)
    return picture(ramp(height / 13, (0, "#03140f"), (.5, "#072a20"), (1, "#0f4a36")) + rgb("#4ade80") * (lines * .42 + thick * .5)[..., None] * (.35 + .65 * R)[..., None])


def forest():
    sky = ramp(Y, (0, "#0e2a35"), (.5, "#5d8a8f"), (.8, "#cfe0d6"))
    image, random = sky, np.random.default_rng(51)
    for i, (base, size, color) in enumerate(((.56, .10, "#7ba3a1"), (.66, .15, "#4a7a78"), (.78, .21, "#25514f"), (.93, .30, "#0a2425"))):
        top = np.full(N, 2.0)
        for center in np.arange(-.05, 1.08, size * .30):
            c, tall = center + random.random() * size * .2, size * (.65 + .6 * random.random())
            distance = np.abs(np.linspace(0, 1, N) - c)
            saw = distance * 2.9 + .010 * np.abs(((distance * 90) % 1) - .5)
            top = np.minimum(top, base - tall + saw)
        top = np.minimum(top, base + .01)
        image = mix(image, rgb(color) + (rgb("#cfe0d6") - rgb(color)) * (smooth(Y, base - .06, base + .12) * .35 * (i < 3))[..., None], smooth(Y, top, top + .003))
    return picture(image * (.62 + .38 * smooth(np.abs(Y - .40), .10, .34))[..., None])


def moon():
    image = np.asarray(stars(picture(ramp(Y, (0, "#04060d"), (1, "#0a1020"))), 61, 260), float)
    far = np.hypot(X - .5, Y - .5)
    relief = noise(62, 5, 7) * .6 + noise(63, 2, 3) * .6
    random = np.random.default_rng(64)
    for _ in range(70):
        x, y, size = .15 + .7 * random.random(), .15 + .7 * random.random(), .006 + .045 * random.random() ** 3
        d = np.hypot(X - x, Y - y) / size
        relief += np.where(d < 1, -.16 * (1 - d ** 2), .22 * np.exp(-(d - 1) * 5)) * .8
    light = np.clip(.50 + (np.gradient(relief, axis=1) + np.gradient(relief, axis=0)) * 9, .2, 1.1) * (.52 + .55 * relief)
    ball = np.sqrt(np.clip(1 - (far / .40) ** 2, 0, 1))
    side = np.clip((-(X - .5) * .85 - (Y - .5) * .55) / .40 + .62 * ball + .22, .02, 1)
    image = mix(image, ramp(light * side * 1.05, (0, "#05070d"), (.5, "#7d8598"), (1, "#f4f1e6")) * .74, 1 - smooth(far, .398, .402))
    return picture(image + rgb("#9fb4e0") * (np.exp(-np.clip(far - .40, 0, 1) * 26) * (far > .4) * .32)[..., None])


def seigaiha():
    image = Image.new("RGB", (N, N), "#0e1e3d")
    draw = ImageDraw.Draw(image)
    size = 75
    for row in range(-1, 27):
        for column in range(-1, 8):
            x, y = column * size * 2 + (row % 2) * size, row * size / 2 + 20
            for k, color in enumerate(("#c9b27a", "#12264d", "#c9b27a", "#12264d", "#c9b27a", "#12264d", "#c9b27a", "#12264d")):
                r = size - k * 9.2
                draw.ellipse((x - r, y - r, x + r, y + r), fill=color)
    values = np.asarray(image.filter(ImageFilter.GaussianBlur(.8)), float)
    fade = smooth(Y + .05 * np.sin(X * 7), .50, .86)
    out = mix(np.broadcast_to(ramp(Y, (0, "#0a1530"), (1, "#12264d")), values.shape), values * .72, fade)
    sun = np.hypot(X - .5, Y - .40)
    return picture(mix(out, ramp(Y, (.1, "#ff4d4d"), (.7, "#b3122a")), (1 - smooth(sun, .300, .303)) * (1 - fade * .9)))


def marble():
    warp = noise(71, 3, 6)
    veins = np.abs(np.sin((X * 2.1 + Y * 2.9 + warp * 3.0) * math.pi))
    gold = np.abs(np.sin((X * 1.1 - Y * 1.6 + noise(72, 2, 6) * 2.3) * math.pi))
    stone = ramp(noise(73, 4, 6), (0, "#0d2b26"), (1, "#1f5a4e"))
    stone = mix(stone, rgb("#9fd8c4"), (1 - smooth(veins, 0, .10)) * .42)
    return picture(mix(stone, rgb("#f0c66b"), (1 - smooth(gold, .004, .022)) * .95))


def rain():
    image = Image.new("RGB", (N, N), "#010602")
    draw, random, font = ImageDraw.Draw(image), np.random.default_rng(81), ImageFont.truetype(str(FONTS / "jetbrains.ttf"), 25)
    for x in range(8, N, 27):
        head, length = int(random.random() * 44), 8 + int(random.random() * 22)
        for k in range(length):
            y = (head - k) * 27
            level = (1 - k / length) ** 1.5
            color = (190, 255, 205) if k == 0 else (0, int(40 + 170 * level), int(20 + 50 * level))
            draw.text((x, y), random.choice(list("0123456789ABCDEF<>+*#")), font=font, fill=color)
    shade = .22 + .78 * smooth(np.hypot((X - .5) / .44, (Y - .5) / .30), .75, 1.25)
    return picture(np.asarray(ImageChops.add(image, image.filter(ImageFilter.GaussianBlur(6))), float) * shade[..., None])


def pixels():
    small, random = Image.new("RGB", (75, 75)), np.random.default_rng(91)
    draw = ImageDraw.Draw(small)
    for y, color in enumerate(ramp(np.linspace(0, 1, 75), (0, "#1a1c4b"), (.35, "#5b3a9e"), (.6, "#f2709c"), (.75, "#ffb86b"))):
        draw.line((0, y, 75, y), fill=tuple(map(int, ramp(np.array((y // 5) * 5 / 75), (0, "#1a1c4b"), (.35, "#5b3a9e"), (.6, "#f2709c"), (.75, "#ffb86b")))))
    for _ in range(26):
        draw.point((int(random.random() * 75), int(random.random() * 26)), fill="white")
    draw.rectangle((50, 12, 57, 19), fill="#fff3c4")
    draw.rectangle((51, 11, 56, 20), fill="#fff3c4")
    for base, step, color in ((52, 3, "#6b3a7a"), (58, 2, "#3b2359")):
        y = base
        for x in range(75):
            y = int(np.clip(y + random.choice((-1, 0, 0, 1)), base - 5, base + 4))
            draw.line((x, y, x, 75), fill=color)
    draw.rectangle((0, 64, 75, 75), fill="#1d8f4e")
    draw.rectangle((0, 64, 75, 65), fill="#4be07f")
    for x in (16, 22, 57):
        draw.rectangle((x + 1, 60, x + 2, 64), fill="#5a3a22")
        draw.rectangle((x - 1, 54, x + 4, 60), fill="#127a3c")
        draw.rectangle((x, 52, x + 3, 54), fill="#27b35f")
    return small.resize((N, N), Image.NEAREST)


def spectrum():
    colors = ramp((A / 360), (0, "#ff3d71"), (.17, "#ff9f1c"), (.33, "#ffe14d"), (.5, "#2ce6a8"), (.67, "#2aa8ff"), (.83, "#8b5cf6"), (1, "#ff3d71"))
    ring = smooth(R, .795, .80) * (1 - smooth(R, .955, .96))
    return picture(colors * ring[..., None] + colors * (np.exp(-np.abs(R - .8) * 7) * .30 * (R < .8))[..., None])


def space_dial():
    image = np.asarray(stars(picture(ramp(R, (0, "#150f2e"), (1, "#03030a"))), 101, 380), float)
    for radius in (.47, .76):
        image += rgb("#8ea0d8") * (np.exp(-np.abs(R - radius) * 300) * .50)[..., None]
    image += rgb("#ffb347") * (np.exp(-R * 7) * .85)[..., None]
    return picture(mix(image, ramp(R + .05 * noise(102, 8, 4), (0, "#fff7d6"), (.15, "#ffb020"), (.22, "#f0620a")), 1 - smooth(R, .168, .174)))


def radar():
    image = ramp(R, (0, "#06251a"), (1, "#010a07"))
    for radius in (.25, .5, .75, .97):
        image += rgb("#22e38a") * (np.exp(-np.abs(R - radius) * 260) * .55)[..., None]
    for d in (X - .5, Y - .5):
        image += rgb("#22e38a") * (np.exp(-np.abs(d) * 900) * .35)[..., None]
    return picture(image)


# Dials of watches with hands.

def polar(radius, degrees):
    return N / 2 + radius * N / 2 * math.sin(math.radians(degrees)), N / 2 - radius * N / 2 * math.cos(math.radians(degrees))


def brushed(inner, outer, strength=.22, seed=1):
    """Metal brushed from the middle: bright where the light falls."""
    shine = .5 + .5 * np.cos(np.radians(A * 2 - 70))
    fine = np.interp(A, np.linspace(0, 360, 1801), np.random.default_rng(seed).random(1801))
    return ramp(R, (0, inner), (1, outer)) * (1 - strength + strength * 2.1 * shine + .10 * (fine - .5))[..., None]


def bars(draw, angles, inner, outer, width, color):
    for degrees in angles:
        draw.line((*polar(inner, degrees), *polar(outer, degrees)), fill=color, width=width)


def index(draw, degrees, inner, outer, width, light, dark):
    """An applied bar, with a bright and a dark half."""
    side = width / N
    for sign, color in ((-1, light), (1, dark)):
        turn = lambda r: math.degrees(side / r) * sign
        draw.polygon([polar(inner, degrees), polar(outer, degrees), polar(outer, degrees + turn(outer)), polar(inner, degrees + turn(inner))], fill=color)


def numerals(draw, font, size, radius, labels, color, upright=True):
    face = ImageFont.truetype(str(FONTS / f"{font}.ttf"), size)
    for degrees, label in labels:
        draw.text(polar(radius, degrees), label, font=face, fill=color, anchor="mm")


def dress():
    image = picture(brushed("#26262b", "#050506", .55, 3))
    draw = ImageDraw.Draw(image)
    bars(draw, range(0, 360, 6), .935, .955, 3, "#c9a24b")
    for hour in range(12):
        for shift in ((-1.6, 1.6) if hour == 0 else (0,)):
            index(draw, hour * 30 + shift, .72 if hour % 3 else .68, .90, 13, "#ffe9b0", "#a97c26")
    return image


def diver():
    image = picture(brushed("#1463b8", "#03152e", .30, 5))
    draw = ImageDraw.Draw(image)
    draw.ellipse((2, 2, N - 2, N - 2), outline="#06101f", width=78)
    bars(draw, [d for d in range(0, 360, 6) if d % 30], .87, .955, 5, "#dbeafe")
    numerals(draw, "oswald", 52, .912, [(d, str(d // 6)) for d in range(30, 360, 30)], "#f8fafc")
    x, y = polar(.915, 0)
    draw.polygon([(x - 28, y - 24), (x + 28, y - 24), (x, y + 28)], fill="#b8ffdf")
    for hour in range(12):
        x, y = polar(.70, hour * 30)
        if hour == 0:
            draw.polygon([(x - 44, y - 36), (x + 44, y - 36), (x, y + 46)], fill="#b8ffdf", outline="#e5e7eb", width=5)
        elif hour % 3 == 0:
            index(draw, hour * 30, .60, .79, 26, "#b8ffdf", "#9af0cb")
        else:
            draw.ellipse((x - 27, y - 27, x + 27, y + 27), fill="#b8ffdf", outline="#e5e7eb", width=5)
    return image


def pilot():
    image = picture(grain(ramp(R, (0, "#1f2421"), (1, "#0b0d0c")), 6, 7))
    draw = ImageDraw.Draw(image)
    bars(draw, [d for d in range(0, 360, 6) if d % 30], .90, .96, 5, "#d8d2b8")
    bars(draw, range(30, 360, 30), .86, .96, 11, "#efe7c6")
    numerals(draw, "oswald", 118, .70, [(h * 30, str(h)) for h in range(1, 12)], "#efe7c6")
    x, y = polar(.80, 0)
    draw.polygon([(x - 50, y + 34), (x + 50, y + 34), (x, y - 50)], fill="#efe7c6")
    for side in (-1, 1):
        draw.ellipse((x + side * 72 - 10, y - 10, x + side * 72 + 10, y + 10), fill="#efe7c6")
    return image


def bauhaus():
    image = Image.new("RGB", (N, N), "#f3ede0")
    draw = ImageDraw.Draw(image)
    draw.pieslice((-60, -60, N + 60, N + 60), 90, 180, fill="#e63946")
    draw.ellipse((470, 110, 800, 440), fill="#f4b41a")
    draw.rectangle((450, 560, 760, 900), fill="#1d4e89")
    draw.ellipse((90, 120, 330, 360), outline="#1b1b1b", width=10)
    bars(draw, range(0, 360, 30), .88, .95, 8, "#1b1b1b")
    bars(draw, range(0, 360, 90), .82, .95, 18, "#1b1b1b")
    return picture(grain(np.asarray(image.filter(ImageFilter.GaussianBlur(.8)), float), 7, 7))


ROMAN = ("XII", "I", "II", "III", "IIII", "V", "VI", "VII", "VIII", "IX", "X", "XI")


def roman():
    wave = np.sin(R * 95 + 1.1 * np.sin(np.radians(A * 24))) * (R < .56)
    image = picture(grain(ramp(R, (0, "#fbf8f0"), (.8, "#f2ecdd"), (1, "#d9cfb8")) + (wave * 6)[..., None], 8, 4))
    draw = ImageDraw.Draw(image)
    for radius in (.57, .955, .925):
        r = radius * N / 2
        draw.ellipse((N / 2 - r, N / 2 - r, N / 2 + r, N / 2 + r), outline="#2a2f45", width=3)
    bars(draw, range(0, 360, 6), .925, .955, 3, "#2a2f45")
    font = ImageFont.truetype(str(FONTS / "cinzel.ttf"), 92)
    for hour, label in enumerate(ROMAN):
        tile = Image.new("L", (300, 300))
        ImageDraw.Draw(tile).text((150, 150), label, font=font, fill=255, anchor="mm", stroke_width=1)
        degrees = hour * 30
        tile = tile.rotate(-degrees if not 90 < degrees < 270 else 180 - degrees, Image.BICUBIC)
        x, y = polar(.745, degrees)
        image.paste("#1d2340", (int(x - 150), int(y - 150)), tile)
    return image


def carbon():
    u, v = (X * N) % 36, (Y * N) % 36
    weave = np.where((u < 18) ^ (v < 18), np.sin(u / 18 * math.pi), np.sin(v / 18 * math.pi))
    image = picture((18 + 26 * np.abs(weave))[..., None] * np.array([1, 1, 1.06]) * (1.25 - .75 * R)[..., None])
    draw = ImageDraw.Draw(image)
    bars(draw, [d for d in range(0, 360, 6) if d % 30], .91, .96, 4, "#9ca3af")
    for hour in range(12):
        bars(draw, (hour * 30,), .76 if hour % 3 else .70, .955, 20, "#ff2d2d" if hour == 0 else "#e5e7eb")
        bars(draw, (hour * 30,), .78 if hour % 3 else .72, .90, 8, "#111317")
    return image


def guilloche():
    petals = np.sin(np.radians(A * 30) + R * 34) * np.sin(np.radians(A * 30) - R * 34)
    image = picture(brushed("#12805c", "#02231a", .30, 9) * (1 + .26 * petals * (R < .84))[..., None])
    draw = ImageDraw.Draw(image)
    bars(draw, range(0, 360, 6), .93, .955, 3, "#e5e7eb")
    for hour in range(12):
        index(draw, hour * 30, .74 if hour % 3 else .66, .90, 15, "#ffffff", "#94a3b8")
    return image


def rose():
    image = picture(brushed("#f7c6c0", "#a85a5f", .24, 10))
    draw = ImageDraw.Draw(image)
    for hour in range(12):
        x, y = polar(.86, hour * 30)
        size = 19 if hour % 3 == 0 else 11
        draw.polygon([(x, y - size * 1.5), (x + size, y), (x, y + size * 1.5), (x - size, y)], fill="#ffffff", outline="#ffe4df", width=2)
        draw.line((x, y - size * 1.5, x, y + size * 1.5), fill="#e9b9b4", width=2)
    return image


def night_ticks(color="#8b98ab"):
    """What stays while the watch rests: little light."""
    image = Image.new("RGB", (N, N))
    bars(ImageDraw.Draw(image), range(0, 360, 30), .88, .94, 7, color)
    return image


# Hands, pointing up: length, tail and width in points of the face, and shape.

def hand(length, tail, width, shape, color, shade=None, lume=None):
    k, half = 4, width / 2 + 8
    image = Image.new("RGBA", (int(half * 2 * k), int((length + tail + 16) * k)))
    middle, top, pivot, bottom = half * k, 8 * k, (8 + length) * k, (8 + length + tail) * k
    draw, w = ImageDraw.Draw(image), width * k / 2
    dark = shade or color
    if shape == "dauphine":
        belly = pivot - length * k * .22
        draw.polygon([(middle, top), (middle - w, belly), (middle, bottom)], fill=color)
        draw.polygon([(middle, top), (middle + w, belly), (middle, bottom)], fill=dark)
    elif shape == "sword":
        belly = top + length * k * .26
        draw.polygon([(middle, top), (middle - w, belly), (middle - w * .55, bottom), (middle + w * .55, bottom), (middle + w, belly)], fill=color)
        if lume:
            draw.polygon([(middle, top + 3 * w), (middle - w * .55, belly + w), (middle - w * .25, pivot - 26 * k), (middle + w * .25, pivot - 26 * k), (middle + w * .55, belly + w)], fill=lume)
    elif shape == "leaf":
        points = [(t, math.sin(math.pi * t ** .8) ** .75 * w + .10 * w) for t in np.linspace(0, 1, 60)]
        edge = lambda sign: [(middle + sign * b, top + t * (bottom - top)) for t, b in points]
        draw.polygon(edge(-1) + edge(1)[::-1], fill=color)
    elif shape == "needle":
        draw.polygon([(middle - w * .5, top), (middle + w * .5, top), (middle + w, bottom), (middle - w, bottom)], fill=color)
        if lume:
            r, y = w * 3.1, top + length * k * .26
            draw.ellipse((middle - r, y - r, middle + r, y + r), fill=lume, outline=color, width=6)
    else:
        draw.rounded_rectangle((middle - w, top, middle + w, bottom), w if shape == "round" else w * .25, fill=color)
        if lume:
            draw.rounded_rectangle((middle - w * .5, top + w, middle + w * .5, pivot - 24 * k), w * .5, fill=lume)
    halo = Image.new("RGBA", image.size, (0, 0, 0, 0))
    halo.putalpha(image.getchannel("A").filter(ImageFilter.GaussianBlur(3.2 * k)).point(lambda a: int(a * .55)))
    return Image.alpha_composite(halo, image).resize((int(half * 2), int(length + tail + 16)), Image.LANCZOS)


def planet(size, colors, seed, ringed=False):
    n = int(size * 4)
    yy, xx = np.mgrid[0:n, 0:n] / (n - 1) * 2 - 1
    scale = 1.55 if ringed else 1.04
    xx, yy = xx * scale, yy * scale
    r = np.hypot(xx, yy)
    bands = np.sin(yy * 9 + np.random.default_rng(seed).random() * 6 + .6 * np.sin(xx * 3)) * .5 + .5
    light = np.clip(.25 + .9 * (-xx * .5 - yy * .6 + np.sqrt(np.clip(1 - r ** 2, 0, 1)) * .7), .12, 1.15)
    color = (rgb(colors[0]) + (rgb(colors[1]) - rgb(colors[0])) * bands[..., None]) * light[..., None]
    out = np.dstack([np.clip(color, 0, 255), 255 * (1 - smooth(r, .97, 1.0))])
    if ringed:
        d = np.hypot(xx, (yy + .18 * xx) * 3.4)
        band = smooth(d, 1.22, 1.26) * (1 - smooth(d, 1.48, 1.52)) * np.where((yy + .18 * xx < 0) & (r < 1), 0, 1)
        out = np.dstack([out[..., :3] * (1 - band)[..., None] + rgb("#f3dcae") * band[..., None], np.maximum(out[..., 3], band * 235)])
    return Image.fromarray(out.astype("uint8"), "RGBA").resize((int(size), int(size)), Image.LANCZOS)


def lcd():
    image = picture(grain(ramp(R, (0, "#2b2f36"), (1, "#14161a")), 12, 5))
    draw = ImageDraw.Draw(image)
    draw.rounded_rectangle((84, 250, 816, 640), 46, fill="#0c0d10")
    draw.rounded_rectangle((100, 266, 800, 624), 34, fill="#a9b89a")
    values = np.asarray(image, float)
    glass = np.asarray(image.convert("RGB"))[..., 1] > 170
    image = picture(values * np.where(glass, 1.05 - .16 * Y, 1)[..., None])
    draw = ImageDraw.Draw(image)
    draw.text((450, 445), "88:88", font=ImageFont.truetype(str(FONTS / "dseg.ttf"), 196), fill="#9dac8e", anchor="mm")
    for x in (190, 710):
        for y in (210, 690):
            draw.ellipse((x - 15, y - 15, x + 15, y + 15), fill="#4b515c", outline="#0a0b0d", width=3)
            draw.line((x - 9, y - 9, x + 9, y + 9), fill="#15171b", width=4)
    return image


def sweep():
    """The beam of the radar: brightest just before the second."""
    alpha = np.clip((A - 280) / 80, 0, 1) ** 1.8 * (R < .97) * 190
    values = np.dstack([np.broadcast_to(rgb("#22e38a"), (N, N, 3)), alpha]).astype("uint8")
    return Image.fromarray(values, "RGBA").resize((450, 450), Image.LANCZOS)


# Tactical, cockpit and carbon.

def camouflage(colors, seed):
    image = np.broadcast_to(rgb(colors[0]), (N, N, 3)).copy()
    for i, color in enumerate(colors[1:]):
        image = mix(image, rgb(color), smooth(noise(seed + i, 5, 3, 2), .54, .548))
    weave = 1 + .05 * np.sign(np.sin(X * N * .9) * np.sin(Y * N * .9))
    image = image * weave[..., None] * (1.05 - .55 * smooth(R, .35, 1))[..., None]
    image *= (1 - .62 * (1 - smooth(np.abs(Y - .435), .125, .165)))[..., None]
    picture_ = picture(image)
    draw = ImageDraw.Draw(picture_)
    draw.ellipse((3, 3, N - 3, N - 3), outline="#0a0c08", width=52)
    return picture_


def scale_ring(image, color, strong, font="oswald"):
    draw = ImageDraw.Draw(image)
    bars(draw, [d for d in range(0, 360, 6) if d % 30], .90, .975, 4, color)
    numerals(draw, font, 38, .937, [(d, f"{d // 6:02d}") for d in range(30, 360, 30)], strong)
    x, y = polar(.94, 0)
    draw.polygon([(x - 22, y - 18), (x + 22, y - 18), (x, y + 22)], fill=strong)
    return image


def tactical():
    return scale_ring(camouflage(("#3b4430", "#252b1f", "#566044", "#14170f"), 201), "#7c8663", "#c6d39a")


def desert():
    return scale_ring(camouflage(("#8f7448", "#5f4a2c", "#b39a68", "#33281a"), 211), "#c2a672", "#ffd894")


def cockpit():
    image = np.asarray(carbon_sheet(.8), float)
    for x in (.265, .735):
        d = np.hypot(X - x, Y - .37)
        image = mix(image, ramp(d / .20, (0, "#12171f"), (1, "#05070a")), 1 - smooth(d, .196, .200))
        image += rgb("#aeb9c9") * (np.exp(-np.abs(d - .200) * 420) * .8)[..., None]
    out = picture(image)
    draw = ImageDraw.Draw(out)
    for x in (.265, .735):
        for i in range(21):
            a = math.radians(-135 + i * 13.5)
            inner = .146 if i % 5 else .134
            draw.line([((x + r * math.sin(a)) * N, (.37 - r * math.cos(a)) * N) for r in (inner, .160)], fill="#e5e7eb", width=5 if i % 5 == 0 else 3)
    draw.rounded_rectangle((190, 538, 710, 700), 30, fill="#05070a", outline="#8c98aa", width=4)
    return out


def carbon_sheet(light=1.0):
    u, v = (X * N) % 36, (Y * N) % 36
    weave = np.where((u < 18) ^ (v < 18), np.sin(u / 18 * math.pi), np.sin(v / 18 * math.pi))
    return picture((18 + 26 * np.abs(weave))[..., None] * np.array([1, 1, 1.06]) * (1.25 - .75 * R)[..., None] * light)


def prestige():
    """Twelve facets of gold around carbon."""
    sector = np.abs((A + 15) % 30 - 15)
    facet = R * np.cos(np.radians(sector)) / math.cos(math.radians(0))
    image = np.asarray(carbon_sheet(.9), float)
    shine = .5 + .5 * np.cos(np.radians((A + 15) // 30 * 30 * 2 - 60))
    fine = np.interp((X + Y * .3) * 700 % 1, (0, .5, 1), (.94, 1.06, .94))
    gold = ramp(.20 + .75 * shine, (0, "#5e3f12"), (.5, "#c8973c"), (1, "#ffe7a8")) * fine[..., None]
    image = mix(image, gold, smooth(facet, .868, .872))
    image = mix(image, rgb("#fff1c4"), smooth(facet, .862, .868) * (1 - smooth(facet, .872, .880)))
    image = mix(image, rgb("#1a1206"), smooth(facet, .958, .964))
    out = picture(image)
    draw = ImageDraw.Draw(out)
    bars(draw, [d for d in range(0, 360, 6) if d % 30], .80, .83, 4, "#d9b25e")
    for hour in range(12):
        for shift in ((-2.1, 2.1) if hour == 0 else (0,)):
            index(draw, hour * 30 + shift, .62 if hour % 3 else .57, .78, 19, "#ffedba", "#a97c26")
    return out


def stealth():
    out = picture(grain(ramp(R, (0, "#15171a"), (1, "#050607")), 21, 6))
    draw = ImageDraw.Draw(out)
    bars(draw, [d for d in range(0, 360, 6) if d % 30], .90, .96, 4, "#34383f")
    for hour in range(12):
        bars(draw, (hour * 30,), .74, .955, 26 if hour % 3 == 0 else 14, "#3d424b")
    bars(draw, (0,), .74, .955, 26, "#ff7a1a")
    return out


def expedition():
    out = carbon_sheet(.85)
    draw = ImageDraw.Draw(out)
    draw.ellipse((3, 3, N - 3, N - 3), outline="#ff7a1a", width=62)
    bars(draw, [d for d in range(0, 360, 6) if d % 30], .895, .965, 4, "#1a0d04")
    numerals(draw, "oswald", 46, .930, [(d, str(d // 6)) for d in range(30, 360, 30)], "#1a0d04")
    x, y = polar(.935, 0)
    draw.polygon([(x - 26, y - 20), (x + 26, y - 20), (x, y + 26)], fill="#ffffff")
    for hour in range(12):
        index(draw, hour * 30, .72 if hour % 3 else .66, .835, 22, "#ffffff", "#9aa3af")
    return out


def hybrid():
    out = picture(brushed("#20304a", "#070c16", .34, 15))
    draw = ImageDraw.Draw(out)
    bars(draw, [d for d in range(0, 360, 6) if d % 30], .91, .955, 4, "#9fb3cf")
    for hour in range(12):
        index(draw, hour * 30, .76 if hour % 3 else .70, .90, 19, "#ffffff", "#a8b6ca")
    draw.rounded_rectangle((280, 214, 620, 336), 26, fill="#05080f", outline="#8ea3c2", width=4)
    return out


def instrument(color, dim):
    """Scales on both sides of the face, and a ruler for the seconds."""
    out = Image.new("RGB", (N, N), "black")
    draw = ImageDraw.Draw(out)
    for side in (-1, 1):
        for i in range(49):
            degrees = side * (36 + i * 2.25)
            long = i % 8 == 0
            bars(draw, (degrees,), .90 if long else .925, .975, 6 if long else 4, color if long else dim)
    left, width = 190, 520
    for second in range(61):
        x = left + second * width / 60
        tall = 46 if second % 15 == 0 else 32 if second % 5 == 0 else 18
        draw.line((x, 540 - tall, x, 540), fill=color if second % 5 == 0 else dim, width=4 if second % 5 == 0 else 3)
    font = ImageFont.truetype(str(FONTS / "michroma.ttf"), 23)
    for second in (0, 15, 30, 45, 60):
        draw.text((left + second * width / 60, 474), str(second), font=font, fill=color, anchor="mm")
    return out
