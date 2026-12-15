"""Generate the four 64x64 S26.1 trial-humanoid skins.

Run from the repository root:
    python tools/gen_trial_skins.py

Layout follows the standard Minecraft humanoid 64x64 unwrap used by
net.minecraft.client.model.HumanoidModel.createMesh(...):
  head  @ (0,0)   body @ (16,16)   arms @ (40,16)   legs @ (0,16)
The 8x8 head overlay (hat) lives at (32,0) and is left transparent on purpose.
Every pixel of every used base face is opaque (no "missing texture" black/purple).
"""
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "src" / "main" / "resources" / "assets" / "ew" / "textures" / "entity"

W = H = 64

# (u, v, w, h) for every face of every base cube, straight from HumanoidModel.createMesh.
HEAD = {
    "top": (8, 0, 8, 8), "bottom": (16, 0, 8, 8),
    "right": (0, 8, 8, 8), "front": (8, 8, 8, 8), "left": (16, 8, 8, 8), "back": (24, 8, 8, 8),
}
BODY = {
    "top": (20, 16, 8, 4), "bottom": (28, 16, 8, 4),
    "right": (16, 20, 4, 12), "front": (20, 20, 8, 12), "left": (28, 20, 4, 12), "back": (32, 20, 8, 12),
}
ARM = {
    "top": (44, 16, 4, 4), "bottom": (48, 16, 4, 4),
    "right": (40, 20, 4, 12), "front": (44, 20, 4, 12), "left": (48, 20, 4, 12), "back": (52, 20, 4, 12),
}
LEG = {
    "top": (4, 16, 4, 4), "bottom": (8, 16, 4, 4),
    "right": (0, 20, 4, 12), "front": (4, 20, 4, 12), "left": (8, 20, 4, 12), "back": (12, 20, 4, 12),
}


def col(value):
    """0xRRGGBB -> opaque RGBA tuple."""
    if isinstance(value, tuple):
        return value
    return ((value >> 16) & 0xFF, (value >> 8) & 0xFF, value & 0xFF, 255)


def new():
    return Image.new("RGBA", (W, H), (0, 0, 0, 0))


def fill(img, rect, color):
    x, y, w, h = rect
    img.paste(col(color), (x, y, x + w, y + h))


def px(img, x, y, color):
    img.putpixel((x, y), col(color))


def hline(img, x0, x1, y, color):
    for x in range(x0, x1 + 1):
        img.putpixel((x, y), col(color))


def vline(img, x, y0, y1, color):
    for y in range(y0, y1 + 1):
        img.putpixel((x, y), col(color))


def rect(img, x, y, w, h, color):
    fill(img, (x, y, w, h), color)


def rrect(img, rect_, color):
    """Fill only the cells of a rect (helper for local coordinates)."""
    x, y, w, h = rect_
    fill(img, (x, y, w, h), color)


def all_faces(img, faces, color):
    for r in faces.values():
        fill(img, r, color)


def grad_rows(img, rect_, top_color, bottom_color):
    """Light vertical shade, 1 step per row (subtle, keeps the pixel-art crisp)."""
    x, y, w, h = rect_
    a, b = col(top_color), col(bottom_color)
    for i in range(h):
        t = i / max(1, h - 1)
        c = tuple(round(a[k] + (b[k] - a[k]) * t) for k in range(4))
        rect(img, x, y + i, w, 1, c)


# =====================================================================================
# 1. trial_feral.png  — deep purple-black, glowing violet cracks, no whites
# =====================================================================================
def make_feral():
    img = new()
    DEEP = 0x120A1C
    SKIN = 0x1C102A
    SKIN2 = 0x2A1A40
    PURPLE = 0x472670
    SEAM = 0x6D3CB6
    GLOW = 0xC47AFF
    EYE = 0xF0DAFF
    BLACK = 0x08050D

    # ---- head
    all_faces(img, HEAD, SKIN)
    grad_rows(img, HEAD["top"], 0x251535, 0x160D24)
    fill(img, HEAD["bottom"], DEEP)
    for side in ("right", "left", "back"):
        r = HEAD[side]
        base = 0x241538 if side == "back" else 0x1F1230
        fill(img, r, base)
    # cracks on the sides / back
    for r in (HEAD["right"], HEAD["left"], HEAD["back"]):
        x, y, w, h = r
        for i in range(0, 8, 3):
            px(img, x + i, y + 2 + (i % 2), SEAM)
            px(img, x + i + 1, y + 3 + (i % 2), SEAM)
            px(img, x + i + 2, y + 4 + (i % 2), PURPLE)

    x, y, w, h = HEAD["front"]
    fill(img, (x, y, w, h), 0x211331)
    fill(img, (x, y, w, 2), 0x170D24)
    # deep sockets + glowing eyes (wide-set, feral)
    for ex in (x + 1, x + 5):
        fill(img, (ex, y + 2, 3, 2), DEEP)
        fill(img, (ex + 1, y + 3, 1, 1), EYE)
        px(img, ex, y + 3, GLOW)
    # forehead crack
    vline(img, x + 4, y, y + 2, SEAM)
    px(img, x + 3, y + 1, SEAM)
    px(img, x + 5, y + 2, PURPLE)
    # jagged mouth
    for i, ex in enumerate((2, 3, 4, 5)):
        px(img, x + ex, y + 6 + (i % 2), BLACK)
        px(img, x + ex, y + 5 + (i % 2), SEAM)
    fill(img, (x + 2, y + 7, 4, 1), 0x0E0718)

    # ---- SKIN
    all_faces(img, BODY, SKIN)
    fill(img, BODY["top"], DEEP)
    fill(img, BODY["bottom"], DEEP)
    for side in ("right", "left", "back"):
        fill(img, BODY[side], 0x170E25 if side != "back" else 0x1B112A)
    bx, by = BODY["front"][0], BODY["front"][1]
    # rib-like glowing seams
    for i in range(3):
        yy = by + 2 + i * 3
        hline(img, bx + 2 - i, bx + 2, yy, SEAM)
        hline(img, bx + 5, bx + 5 + i, yy, SEAM)
        px(img, bx + 3, yy + 1, PURPLE)
        px(img, bx + 4, yy + 1, PURPLE)
    vline(img, bx + 4, by + 1, by + 9, 0x3A1F5A)
    # centre void star
    fill(img, (bx + 3, by + 4, 2, 2), 0x0B0614)
    px(img, bx + 3, by + 4, GLOW)
    px(img, bx + 4, by + 5, SEAM)
    # back spine
    vline(img, BODY["back"][0] + 3, by, by + 11, SEAM)
    vline(img, BODY["back"][0] + 4, by + 1, by + 10, PURPLE)

    # ---- arms
    all_faces(img, ARM, SKIN)
    for r in (ARM["top"], ARM["bottom"]):
        fill(img, r, DEEP)
    ax, ay = ARM["front"][0], ARM["front"][1]
    fill(img, ARM["front"], 0x1F1230)
    fill(img, ARM["back"], 0x1A0F28)
    fill(img, ARM["right"], 0x241537)
    fill(img, ARM["left"], 0x1A0F28)
    for side in ("front", "back", "right", "left"):
        r = ARM[side]
        x0, y0, ww, hh = r
        # forearm seams and claw-dark tips
        px(img, x0 + 1, y0 + 4, SEAM)
        px(img, x0 + 2, y0 + 5, SEAM)
        fill(img, (x0, y0 + hh - 2, ww, 2), 0x0D0716)
        px(img, x0 + ww // 2, y0 + hh - 2, GLOW)
        px(img, x0 + ww // 2, y0 + 2, PURPLE)

    # ---- legs
    all_faces(img, LEG, SKIN)
    for r in (LEG["top"], LEG["bottom"]):
        fill(img, r, DEEP)
    for side in ("front", "back", "right", "left"):
        r = LEG[side]
        x0, y0, ww, hh = r
        fill(img, r, 0x1B1029 if side != "front" else 0x1F1232)
        px(img, x0 + ww // 2, y0 + 3, SEAM)
        px(img, x0 + ww // 2 - 1, y0 + 4, SEAM)
        fill(img, (x0, y0 + hh - 2, ww, 2), 0x0C0614)
        px(img, x0 + ww // 2, y0 + hh - 1, PURPLE)

    return img


# =====================================================================================
# 2. trial_disguised.png — calm charcoal-grey human suit, cold pale eyes
# =====================================================================================
def make_disguised():
    img = new()
    CHAR = 0x2B3038
    CHAR2 = 0x20242B
    DARK = 0x15181D
    MID = 0x4C5662
    GREY = 0x6C7783
    LIGHT = 0x99A5B2
    PALE = 0xC5CED8
    EYE = 0xB6E1F0
    EYE2 = 0x6AA4BB

    # ---- head: dark hair + grey face
    all_faces(img, HEAD, CHAR2)
    grad_rows(img, HEAD["top"], 0x343B45, 0x242931)
    fill(img, HEAD["bottom"], DARK)
    for side in ("right", "left"):
        fill(img, HEAD[side], 0x252A32)
        px(img, HEAD[side][0] + 2, 10, MID)
        px(img, HEAD[side][0] + 5, 12, MID)
    fill(img, HEAD["back"], 0x20242B)
    vline(img, HEAD["back"][0] + 4, 8, 15, 0x343B45)

    x, y = HEAD["front"][0], HEAD["front"][1]
    fill(img, (x, y, 8, 8), GREY)
    # hair line across the forehead
    fill(img, (x, y, 8, 2), 0x232830)
    px(img, x + 1, y + 2, 0x232830)
    px(img, x + 6, y + 2, 0x232830)
    # cheeks / jaw shade
    fill(img, (x, y + 6, 8, 2), 0x5D6773)
    hline(img, x + 1, x + 6, y + 7, 0x4C5662)
    # narrow, calm eyes
    fill(img, (x + 1, y + 3, 2, 1), DARK)
    fill(img, (x + 5, y + 3, 2, 1), DARK)
    px(img, x + 2, y + 3, EYE)
    px(img, x + 5, y + 3, EYE)
    px(img, x + 2, y + 4, EYE2)
    px(img, x + 5, y + 4, EYE2)
    # tiny, level mouth
    hline(img, x + 3, x + 4, y + 6, DARK)
    # one hair strand over the brow
    vline(img, x + 3, y + 1, y + 2, 0x1B1F25)

    # ---- body: charcoal doublet with a pale collar V
    all_faces(img, BODY, CHAR)
    fill(img, BODY["top"], DARK)
    fill(img, BODY["bottom"], DARK)
    fill(img, BODY["right"], 0x252A32)
    fill(img, BODY["left"], 0x252A32)
    fill(img, BODY["back"], 0x232830)
    bx, by = BODY["front"][0], BODY["front"][1]
    # collar
    fill(img, (bx + 1, by, 1, 3), PALE)
    fill(img, (bx + 6, by, 1, 3), PALE)
    fill(img, (bx + 2, by + 1, 1, 2), LIGHT)
    fill(img, (bx + 5, by + 1, 1, 2), LIGHT)
    fill(img, (bx + 3, by + 3, 2, 1), DARK)
    # seam and buttons
    vline(img, bx + 4, by + 4, by + 10, 0x3B434D)
    for yy in (by + 4, by + 7, by + 10):
        px(img, bx + 4, yy, PALE)
    hline(img, bx + 1, bx + 6, by + 9, 0x363D46)
    # back seam / belt line
    vline(img, BODY["back"][0] + 4, by + 1, by + 11, 0x39414B)
    hline(img, BODY["back"][0] + 1, BODY["back"][0] + 6, by + 10, 0x39414B)

    # ---- arms: dark sleeves + pale cuffs
    all_faces(img, ARM, CHAR)
    for side in ("top", "bottom"):
        fill(img, ARM[side], DARK)
    for side in ("front", "back", "right", "left"):
        r = ARM[side]
        x0, y0, ww, hh = r
        fill(img, r, 0x252A32 if side != "front" else 0x2B3038)
        fill(img, (x0, y0 + hh - 3, ww, 2), LIGHT)   # cuff
        fill(img, (x0, y0 + hh - 1, ww, 1), PALE)    # glove / hand
        px(img, x0 + ww // 2, y0 + 2, 0x3E4650)

    # ---- legs: charcoal trousers, dark boots with a grey shin band
    all_faces(img, LEG, CHAR2)
    for side in ("top", "bottom"):
        fill(img, LEG[side], DARK)
    for side in ("front", "back", "right", "left"):
        r = LEG[side]
        x0, y0, ww, hh = r
        fill(img, r, 0x242830 if side != "front" else 0x2A2F37)
        fill(img, (x0, y0 + hh - 3, ww, 2), 0x121519)  # boots
        fill(img, (x0, y0 + hh - 1, ww, 1), 0x0C0E11)
        px(img, x0 + ww // 2, y0 + 3, 0x3D4650)
        hline(img, x0, x0 + ww - 1, y0 + 6, 0x343B45)

    return img


# =====================================================================================
# 3. trial_relc.png — Relc grey-white tech armour
# =====================================================================================
def make_relc():
    img = new()
    WHITE = 0xDDE3EB
    LIGHT = 0xC1CAD6
    MID = 0x94A0B1
    STEEL = 0x66768A
    DARK = 0x3E4C5D
    NAVY = 0x1D2B3D
    NAVY2 = 0x121D2B
    CYAN = 0x6FD6EB
    CYAN2 = 0xC3F5FF

    # ---- helmet
    all_faces(img, HEAD, LIGHT)
    grad_rows(img, HEAD["top"], 0xE9EEF4, 0xC6CFDA)
    fill(img, HEAD["bottom"], NAVY)
    for side in ("right", "left"):
        fill(img, HEAD[side], 0xAAB5C3)
        fill(img, (HEAD[side][0] + 1, 10, 2, 3), DARK)  # ear vent
        px(img, HEAD[side][0] + 1, 9, CYAN)
        px(img, HEAD[side][0] + 2, 9, CYAN)
    fill(img, HEAD["back"], 0x98A4B4)
    hline(img, HEAD["back"][0], HEAD["back"][0] + 7, 10, NAVY)
    vline(img, HEAD["back"][0] + 4, 11, 15, CYAN)

    x, y = HEAD["front"][0], HEAD["front"][1]
    fill(img, (x, y, 8, 8), WHITE)
    # brow plate
    fill(img, (x, y, 8, 2), 0xE7ECF2)
    hline(img, x, x + 7, y + 2, MID)
    # dark visor band
    fill(img, (x + 1, y + 3, 6, 2), NAVY2)
    fill(img, (x + 2, y + 3, 4, 1), CYAN)
    px(img, x + 2, y + 3, CYAN2)
    px(img, x + 5, y + 3, CYAN2)
    # jaw mask with vents
    fill(img, (x + 1, y + 5, 6, 3), STEEL)
    fill(img, (x + 2, y + 6, 1, 2), DARK)
    fill(img, (x + 5, y + 6, 1, 2), DARK)
    hline(img, x + 3, x + 4, y + 7, 0x516073)
    # cyan temple marks
    px(img, x, y + 4, CYAN)
    px(img, x + 7, y + 4, CYAN)

    # ---- chest armour
    all_faces(img, BODY, LIGHT)
    fill(img, BODY["top"], NAVY)
    fill(img, BODY["bottom"], NAVY2)
    fill(img, BODY["right"], 0x8C99AA)
    fill(img, BODY["left"], 0x8C99AA)
    fill(img, BODY["back"], WHITE)
    bx, by = BODY["front"][0], BODY["front"][1]
    fill(img, (bx, by, 8, 12), WHITE)
    fill(img, (bx, by, 1, 12), NAVY)            # left flank under-suit
    fill(img, (bx + 7, by, 1, 12), NAVY)
    hline(img, bx + 1, bx + 6, by + 0, LIGHT)
    # chest plate seam
    hline(img, bx + 1, bx + 6, by + 4, MID)
    hline(img, bx + 1, bx + 6, by + 9, MID)
    # cyan core (2 x 3)
    fill(img, (bx + 3, by + 5, 2, 3), NAVY2)
    fill(img, (bx + 3, by + 6, 2, 1), CYAN)
    px(img, bx + 4, by + 6, CYAN2)
    # abdomen navy panel
    fill(img, (bx + 2, by + 8, 4, 3), MID)
    hline(img, bx + 2, bx + 5, by + 9, DARK)
    # collar
    fill(img, (bx + 2, by, 4, 1), NAVY)
    # back: navy spine panel + cyan lines
    back_x = BODY["back"][0]
    fill(img, BODY["back"], WHITE)
    vline(img, back_x + 3, by, by + 11, NAVY)
    vline(img, back_x + 4, by, by + 11, NAVY)
    vline(img, back_x + 4, by + 4, by + 8, CYAN)

    # ---- arms: shoulder pad + elbow joint + cyan cuff
    all_faces(img, ARM, LIGHT)
    for side in ("top", "bottom"):
        fill(img, ARM[side], NAVY)
    for side in ("front", "back", "right", "left"):
        r = ARM[side]
        x0, y0, ww, hh = r
        fill(img, r, LIGHT if side != "right" else WHITE)
        fill(img, (x0, y0, ww, 3), WHITE)         # shoulder pad
        hline(img, x0, x0 + ww - 1, y0 + 3, MID)
        fill(img, (x0, y0 + 5, ww, 2), DARK)      # elbow joint
        fill(img, (x0, y0 + hh - 3, ww, 1), CYAN)  # wrist ring
        fill(img, (x0, y0 + hh - 2, ww, 3), STEEL)
        if ww >= 4:
            px(img, x0 + ww // 2, y0 + 2, CYAN)

    # ---- legs: thigh plates, knee pads, white boots
    all_faces(img, LEG, MID)
    for side in ("top", "bottom"):
        fill(img, LEG[side], NAVY)
    for side in ("front", "back", "right", "left"):
        r = LEG[side]
        x0, y0, ww, hh = r
        fill(img, r, LIGHT if side != "right" else WHITE)
        fill(img, (x0, y0, ww, 2), NAVY)
        fill(img, (x0, y0 + 4, ww, 3), WHITE)      # knee pad
        hline(img, x0, x0 + ww - 1, y0 + 7, MID)
        fill(img, (x0, y0 + 9, ww, 3), 0x8A97A8)   # boot
        hline(img, x0, x0 + ww - 1, y0 + 9, CYAN)
        fill(img, (x0, y0 + 11, ww, 1), NAVY)

    return img


# =====================================================================================
# 4. trial_caster.png — deep-blue tech robe with cyan rune seams
# =====================================================================================
def make_caster():
    img = new()
    NAVY = 0x0C1D36
    NAVY2 = 0x081426
    BLUE = 0x16355C
    BLUE2 = 0x224C80
    STEEL = 0x3A6397
    CYAN = 0x5FB4F2
    CYAN2 = 0xAEE6FF
    PALE = 0xC7E1F8
    WHITE = 0xE4F2FF
    DEEP = 0x050B16

    # ---- hood + shadowed face
    all_faces(img, HEAD, NAVY)
    grad_rows(img, HEAD["top"], 0x1D3C64, 0x0F2440)
    fill(img, HEAD["bottom"], DEEP)
    for side in ("right", "left"):
        r = HEAD[side]
        fill(img, r, 0x12294A)
        px(img, r[0] + 2, 11, CYAN)
        px(img, r[0] + 5, 12, BLUE2)
    fill(img, HEAD["back"], 0x102642)
    vline(img, HEAD["back"][0] + 4, 8, 15, BLUE2)

    x, y = HEAD["front"][0], HEAD["front"][1]
    fill(img, (x, y, 8, 8), NAVY)                # hood frame
    fill(img, (x + 1, y + 1, 6, 6), 0x091A30)    # shadowed face
    # hood brim (bright blue/cyan)
    hline(img, x + 1, x + 6, y + 1, BLUE2)
    hline(img, x + 1, x + 6, y, NAVY)
    px(img, x, y + 1, BLUE2)
    px(img, x + 7, y + 1, BLUE2)
    # glowing eyes
    fill(img, (x + 2, y + 3, 1, 2), CYAN)
    fill(img, (x + 5, y + 3, 1, 2), CYAN)
    px(img, x + 2, y + 3, CYAN2)
    px(img, x + 5, y + 3, CYAN2)
    # face mask
    fill(img, (x + 2, y + 5, 4, 2), STEEL)
    hline(img, x + 2, x + 5, y + 5, 0x2C5078)
    vline(img, x + 3, y + 6, y + 6, DEEP)
    vline(img, x + 4, y + 6, y + 6, DEEP)
    # forehead rune
    vline(img, x + 4, y + 1, y + 2, CYAN)

    # ---- robe
    all_faces(img, BODY, NAVY)
    fill(img, BODY["top"], DEEP)
    fill(img, BODY["bottom"], NAVY2)
    fill(img, BODY["right"], 0x0F2340)
    fill(img, BODY["left"], 0x0F2340)
    fill(img, BODY["back"], 0x0E213C)
    bx, by = BODY["front"][0], BODY["front"][1]
    fill(img, (bx, by, 8, 12), NAVY)
    # centre robe panel
    fill(img, (bx + 2, by, 4, 12), BLUE)
    fill(img, (bx + 3, by, 2, 12), BLUE2)
    # pale collar + shoulder trim
    fill(img, (bx + 1, by, 2, 1), PALE)
    fill(img, (bx + 5, by, 2, 1), PALE)
    hline(img, bx, bx + 7, by + 1, STEEL)
    # cyan rune column (gaps every few lines = "written" rune)
    for yy in range(by + 3, by + 10, 2):
        px(img, bx + 3, yy, CYAN)
        px(img, bx + 4, yy + 1, CYAN2)
    # hem band
    hline(img, bx, bx + 7, by + 11, CYAN)
    hline(img, bx + 1, bx + 6, by + 10, STEEL)
    # back: rune spine
    back_x = BODY["back"][0]
    vline(img, back_x + 4, by + 1, by + 11, BLUE2)
    for yy in (by + 3, by + 6, by + 9):
        px(img, back_x + 3, yy, CYAN)
        px(img, back_x + 5, yy + 1, CYAN)
    hline(img, back_x, back_x + 7, by + 11, STEEL)

    # ---- sleeves
    all_faces(img, ARM, BLUE)
    for side in ("top", "bottom"):
        fill(img, ARM[side], DEEP)
    for side in ("front", "back", "right", "left"):
        r = ARM[side]
        x0, y0, ww, hh = r
        fill(img, r, BLUE if side != "front" else BLUE2)
        if side == "front":
            vline(img, x0 + ww // 2, y0, y0 + hh - 4, CYAN)
        fill(img, (x0, y0, ww, 2), STEEL)
        fill(img, (x0, y0 + hh - 3, ww, 1), CYAN)     # cuff
        fill(img, (x0, y0 + hh - 2, ww, 2), PALE)     # hand
        fill(img, (x0, y0 + hh - 1, ww, 1), 0x9BB9D6)

    # ---- legs
    all_faces(img, LEG, NAVY)
    for side in ("top", "bottom"):
        fill(img, LEG[side], DEEP)
    for side in ("front", "back", "right", "left"):
        r = LEG[side]
        x0, y0, ww, hh = r
        fill(img, r, 0x0E2340 if side != "front" else 0x122C4D)
        fill(img, (x0, y0, ww, 1), BLUE2)
        hline(img, x0, x0 + ww - 1, y0 + 3, CYAN)
        hline(img, x0, x0 + ww - 1, y0 + 9, STEEL)
        fill(img, (x0, y0 + 10, ww, 2), DEEP)

    return img


def save(img, name):
    path = OUT / f"{name}.png"
    img.save(path, "PNG")
    # verify: proper size + every used base face has alpha 255.
    assert img.size == (64, 64), (name, img.size)
    for faces in (HEAD, BODY, ARM, LEG):
        for key, (x, y, w, h) in faces.items():
            alpha = img.crop((x, y, x + w, y + h)).getchannel("A")
            assert alpha.getextrema() == (255, 255), f"{name}: transparent pixels in {key}"
    print(f"wrote {path} ({img.size[0]}x{img.size[1]})")


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    save(make_feral(), "trial_feral")
    save(make_disguised(), "trial_disguised")
    save(make_relc(), "trial_relc")
    save(make_caster(), "trial_caster")
