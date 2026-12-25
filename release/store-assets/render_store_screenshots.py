#!/usr/bin/env python3
"""Generate 7 flagship 1080x1920 (9:16) English store screenshots for Google Play & Samsung Galaxy Store."""
from __future__ import annotations

import math
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter, ImageFont

W, H = 1080, 1920

REPO = Path("/Users/songyuanjin/GoogleApp/PhyToyCamera/PhyToyEngine")
RES_NODPI = REPO / "android/sample/src/main/res/drawable-nodpi"
DEV_DIR = Path("/Users/songyuanjin/.gemini/antigravity/brain/23759a1e-1a38-42bf-bcf8-3aed18b6beb8/scratch/developed")
OUT_DIR = REPO / "release/store-assets/en"
OUT_DIR.mkdir(parents=True, exist_ok=True)

# Fonts on macOS
FONT_BOLD = "/System/Library/Fonts/Supplemental/Arial Bold.ttf"
FONT_REG = "/System/Library/Fonts/Supplemental/Arial.ttf"
FONT_AVENIR = "/System/Library/Fonts/Avenir Next.ttc"
FONT_SF = "/System/Library/Fonts/SFNS.ttf"
FONT_MONO = "/System/Library/Fonts/SFNSMono.ttf"
FONT_SERIF = "/System/Library/Fonts/Supplemental/Georgia Italic.ttf"

GOLD = (255, 198, 41)
GOLD_SOFT = (255, 214, 102)
ORANGE = (255, 122, 47)
RED = (255, 82, 82)
GREEN = (100, 232, 120)
TEXT = (246, 246, 248)
MUTED = (164, 166, 174)
BG = (10, 11, 14)
CARD = (20, 21, 25)
BORDER = (52, 54, 62)


def font(size: int, style: str = "bold") -> ImageFont.FreeTypeFont:
    if style == "mono":
        return ImageFont.truetype(FONT_MONO, size)
    if style == "serif":
        try:
            return ImageFont.truetype(FONT_SERIF, size)
        except Exception:
            return ImageFont.truetype(FONT_REG, size)
    if style == "bold":
        try:
            return ImageFont.truetype(FONT_AVENIR, size, index=0)
        except Exception:
            return ImageFont.truetype(FONT_BOLD, size)
    if style == "demi":
        try:
            return ImageFont.truetype(FONT_AVENIR, size, index=2)
        except Exception:
            return ImageFont.truetype(FONT_BOLD, size)
    if style == "med":
        try:
            return ImageFont.truetype(FONT_AVENIR, size, index=5)
        except Exception:
            return ImageFont.truetype(FONT_REG, size)
    try:
        return ImageFont.truetype(FONT_AVENIR, size, index=7)
    except Exception:
        return ImageFont.truetype(FONT_REG, size)


def cover_crop(im: Image.Image, tw: int, th: int) -> Image.Image:
    im = im.convert("RGB")
    sw, sh = im.size
    scale = max(tw / sw, th / sh)
    nw, nh = int(round(sw * scale)), int(round(sh * scale))
    resized = im.resize((nw, nh), Image.Resampling.LANCZOS)
    l = (nw - tw) // 2
    t = (nh - th) // 2
    return resized.crop((l, t, l + tw, t + th))


def round_mask(w: int, h: int, r: int) -> Image.Image:
    m = Image.new("L", (w, h), 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, w - 1, h - 1], radius=r, fill=255)
    return m


def paste_rounded(base: Image.Image, img: Image.Image, box: tuple[int, int, int, int], radius: int, stroke=None, stroke_w: int = 2):
    x0, y0, x1, y1 = box
    w, h = x1 - x0, y1 - y0
    cropped = cover_crop(img, w, h).convert("RGBA")
    mask = round_mask(w, h, radius)
    base.paste(cropped, (x0, y0), mask)
    if stroke is not None:
        d = ImageDraw.Draw(base)
        d.rounded_rectangle([x0, y0, x1 - 1, y1 - 1], radius=radius, outline=stroke, width=stroke_w)


def add_radial_glow(base: Image.Image, cx: int, cy: int, radius: int, color: tuple[int, int, int], max_alpha: int = 90):
    overlay = Image.new("RGBA", base.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(overlay)
    steps = 28
    for i in range(steps, 0, -1):
        frac = i / steps
        r = int(radius * frac)
        a = int(max_alpha * ((1.0 - frac) ** 1.7) * 0.42)
        if a <= 0 or r <= 0:
            continue
        d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=(color[0], color[1], color[2], a))
    base.alpha_composite(overlay)


def make_backdrop(glow1: tuple[int, int, int, tuple[int, int, int], int], glow2=None) -> Image.Image:
    base = Image.new("RGBA", (W, H), (*BG, 255))
    add_radial_glow(base, *glow1)
    if glow2:
        add_radial_glow(base, *glow2)
    return base


def draw_rgba(im: Image.Image) -> ImageDraw.ImageDraw:
    return ImageDraw.Draw(im, "RGBA")


def draw_header(base: Image.Image, kicker: str, line1: str, line2: str, subtitle: str, top_y: int = 86):
    d = draw_rgba(base)
    # Kicker pill
    kf = font(24, "demi")
    kb = d.textbbox((0, 0), kicker, font=kf)
    kw, kh = kb[2] - kb[0], kb[3] - kb[1]
    pw, ph = kw + 48, kh + 24
    px = (W - pw) // 2
    d.rounded_rectangle([px, top_y, px + pw, top_y + ph], radius=ph // 2, fill=(44, 36, 16, 235), outline=(255, 198, 41, 150), width=2)
    d.text((W // 2, top_y + ph // 2 - 1), kicker, font=kf, fill=GOLD, anchor="mm")

    # Headline
    hf = font(74, "bold")
    y1 = top_y + ph + 56
    d.text((W // 2, y1), line1, font=hf, fill=TEXT, anchor="mm")
    y2 = y1 + 88
    d.text((W // 2, y2), line2, font=hf, fill=GOLD_SOFT, anchor="mm")

    # Subtitle
    sf = font(30, "med")
    d.text((W // 2, y2 + 68), subtitle, font=sf, fill=MUTED, anchor="mm")


def load_all_camera_tiles() -> dict[str, Image.Image]:
    """Load all 10 photorealistic camera tiles exactly matching CameraArtworkView.kt."""
    plastic_ref = Image.open(RES_NODPI / "design_plastic_reference.png").convert("RGBA")
    camera_ref = Image.open(RES_NODPI / "design_camera_reference.png").convert("RGBA")

    def composite_sky_camera(bg_crop: Image.Image, cam_file: str) -> Image.Image:
        tile = bg_crop.resize((256, 256), Image.Resampling.LANCZOS).convert("RGBA")
        cam = Image.open(RES_NODPI / cam_file).convert("RGBA").resize((256, 256), Image.Resampling.LANCZOS)
        tile.alpha_composite(cam)
        return tile.convert("RGB")

    return {
        "DH 2++ COLOR": plastic_ref.crop((32, 1137, 180, 1281)).resize((256, 256), Image.Resampling.LANCZOS).convert("RGB"),
        "DH 2++ MONO": plastic_ref.crop((215, 1137, 360, 1281)).resize((256, 256), Image.Resampling.LANCZOS).convert("RGB"),
        "AGFA 505": Image.open(RES_NODPI / "camera_art_agfa_505.webp").convert("RGB"),
        "PIENI 8": Image.open(RES_NODPI / "camera_art_pieni_8.webp").convert("RGB"),
        "CCD 2003": Image.open(RES_NODPI / "camera_art_ccd_2003.webp").convert("RGB"),
        "CLASSIC NC": Image.open(RES_NODPI / "camera_art_classic_nc.webp").convert("RGB"),
        "DIGITAL 01": plastic_ref.crop((398, 1137, 545, 1281)).resize((256, 256), Image.Resampling.LANCZOS).convert("RGB"),
        "PLASTIC 82": plastic_ref.crop((488, 230, 930, 600)).resize((256, 256), Image.Resampling.LANCZOS).convert("RGB"),
        "STREET 84": composite_sky_camera(plastic_ref.crop((795, 1138, 935, 1162)), "camera_art_street.webp"),
        "FISHEYE 05": composite_sky_camera(camera_ref.crop((792, 1174, 904, 1209)), "camera_art_fisheye.webp"),
    }


def apply_light_leak(im: Image.Image, side: str = "left") -> Image.Image:
    im = im.convert("RGBA")
    w, h = im.size
    glow = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(glow)
    if side == "left":
        for x in range(int(w * 0.36)):
            t = 1.0 - x / (w * 0.36)
            r = 255
            g = int(50 + 140 * (1.0 - t))
            b = 20
            a = int(175 * (t ** 1.6))
            d.line([(x, 0), (x, h)], fill=(r, g, b, a))
    else:
        for x in range(int(w * 0.64), w):
            t = max(0.0, min(1.0, (x - w * 0.64) / (w * 0.36)))
            a = int(165 * (t ** 1.6))
            d.line([(x, 0), (x, h)], fill=(255, int(110 - 60 * t), 28, a))
    # Screen-like bright warm blend
    glow = glow.filter(ImageFilter.GaussianBlur(radius=max(6, w // 40)))
    return Image.alpha_composite(im, glow).convert("RGB")


def apply_date_stamp(im: Image.Image, text: str = "'98 12 15") -> Image.Image:
    im = im.convert("RGBA")
    w, h = im.size
    size = max(20, int(min(w, h) * 0.056))
    f = font(size, "mono")
    layer = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    dl = ImageDraw.Draw(layer)
    x = w - int(w * 0.055)
    y = h - int(h * 0.055)
    # Warm red-orange halation glow
    dl.text((x, y), text, font=f, fill=(255, 72, 16, 220), anchor="rb")
    glow = layer.filter(ImageFilter.GaussianBlur(radius=max(3, size // 6)))
    im = Image.alpha_composite(im, glow)
    d = ImageDraw.Draw(im)
    d.text((x, y), text, font=f, fill=(255, 166, 48, 245), anchor="rb")
    return im.convert("RGB")


def wrap_35mm(im: Image.Image, code: str = "C03") -> Image.Image:
    im = im.convert("RGB")
    w, h = im.size
    rail = max(46, int(w * 0.145))
    gap = max(12, rail // 4)
    ow, oh = w + rail * 2, h + gap * 2
    out = Image.new("RGB", (ow, oh), (10, 10, 12))
    out.paste(im, (rail, gap))
    d = ImageDraw.Draw(out)
    hw, hh = int(rail * 0.44), int(rail * 0.62)
    pitch = int(hh * 1.9)
    lx = (rail - hw) // 2
    rx = ow - rail + (rail - hw) // 2
    y = int(pitch * 0.35)
    while y + hh < oh - int(pitch * 0.15):
        d.rounded_rectangle([lx, y, lx + hw, y + hh], radius=max(4, hw // 5), fill=(238, 235, 228))
        d.rounded_rectangle([rx, y, rx + hw, y + hh], radius=max(4, hw // 5), fill=(238, 235, 228))
        y += pitch
    mf = font(max(12, int(rail * 0.20)), "mono")
    txt_l = Image.new("RGBA", (oh, rail), (0, 0, 0, 0))
    ImageDraw.Draw(txt_l).text((oh // 2, int(rail * 0.18)), f"TOVI 400   {code}   SAFETY FILM", font=mf, fill=(245, 172, 42, 235), anchor="mm")
    txt_l = txt_l.rotate(90, expand=True)
    out.paste(txt_l, (0, 0), txt_l)
    txt_r = Image.new("RGBA", (oh, rail), (0, 0, 0, 0))
    ImageDraw.Draw(txt_r).text((oh // 2, int(rail * 0.18)), "> 27A      28      TOVI CAM", font=mf, fill=(245, 172, 42, 235), anchor="mm")
    txt_r = txt_r.rotate(-90, expand=True)
    out.paste(txt_r, (ow - rail, 0), txt_r)
    return out


def wrap_polaroid(im: Image.Image, title: str = "CLASSIC NC", stamp: str = "'26 12 15") -> Image.Image:
    im = im.convert("RGB")
    w, h = im.size
    side = max(24, int(w * 0.072))
    top = max(26, int(w * 0.078))
    chin = max(92, int(h * 0.21))
    ow, oh = w + side * 2, h + top + chin
    out = Image.new("RGB", (ow, oh), (244, 240, 231))
    out.paste(im, (side, top))
    d = ImageDraw.Draw(out)
    d.rectangle([side, top, side + w - 1, top + h - 1], outline=(198, 192, 180), width=2)
    cy = top + h + chin // 2
    d.text((side + 4, cy), title, font=font(max(20, int(chin * 0.25)), "serif"), fill=(72, 68, 62), anchor="lm")
    d.text((side + w - 4, cy), stamp, font=font(max(16, int(chin * 0.18)), "mono"), fill=(142, 136, 126), anchor="rm")
    return out


def wrap_ccd_hud(im: Image.Image, code: str = "C03") -> Image.Image:
    im = im.convert("RGB")
    w, h = im.size
    bz = max(14, int(min(w, h) * 0.036))
    ow, oh = w + bz * 2, h + bz * 2
    out = Image.new("RGB", (ow, oh), (7, 8, 10))
    out.paste(im, (bz, bz))
    d = ImageDraw.Draw(out)
    pad = int(min(w, h) * 0.055)
    arm = int(min(w, h) * 0.075)
    l, t, r, b = bz + pad, bz + pad, bz + w - pad, bz + h - pad
    col = (242, 247, 244)
    sw = max(3, int(min(w, h) * 0.006))
    for pts in [
        [(l, t + arm), (l, t), (l + arm, t)],
        [(r - arm, t), (r, t), (r, t + arm)],
        [(l, b - arm), (l, b), (l + arm, b)],
        [(r - arm, b), (r, b), (r, b - arm)],
    ]:
        d.line(pts, fill=col, width=sw)
    # Center AF green brackets
    cx, cy = ow // 2, oh // 2
    bw, bh = int(w * 0.16), int(h * 0.11)
    a = int(min(w, h) * 0.03)
    for pts in [
        [(cx - bw // 2, cy - bh // 2 + a), (cx - bw // 2, cy - bh // 2), (cx - bw // 2 + a, cy - bh // 2)],
        [(cx + bw // 2 - a, cy - bh // 2), (cx + bw // 2, cy - bh // 2), (cx + bw // 2, cy - bh // 2 + a)],
        [(cx - bw // 2, cy + bh // 2 - a), (cx - bw // 2, cy + bh // 2), (cx - bw // 2 + a, cy + bh // 2)],
        [(cx + bw // 2 - a, cy + bh // 2), (cx + bw // 2, cy + bh // 2), (cx + bw // 2, cy + bh // 2 - a)],
    ]:
        d.line(pts, fill=GREEN, width=max(2, sw - 1))
    tf = font(max(18, int(min(w, h) * 0.042)), "mono")
    d.text((l + 12, t + 14), f"[P]  {code}", font=tf, fill=(255, 255, 255))
    # Green battery top-right
    bx1, by0 = r - 12, t + 16
    bw_b, bh_b = int(min(w, h) * 0.085), int(min(w, h) * 0.042)
    d.rectangle([bx1 - bw_b, by0, bx1, by0 + bh_b], outline=GREEN, width=2)
    d.rectangle([bx1, by0 + bh_b // 4, bx1 + 5, by0 + bh_b * 3 // 4], fill=GREEN)
    cw = (bw_b - 12) // 3
    for i in range(3):
        cx0 = bx1 - bw_b + 3 + i * (cw + 3)
        d.rectangle([cx0, by0 + 3, cx0 + cw, by0 + bh_b - 3], fill=GREEN)
    d.text((l + 12, b - 14), "CCD 2003  ISO 200", font=font(max(15, int(min(w, h) * 0.034)), "mono"), fill=(255, 224, 130), anchor="lb")
    return out


def draw_phone_frame(base: Image.Image, screen_img: Image.Image, cx: int, top_y: int, screen_w: int, screen_h: int):
    bezel = 16
    outer_r = 56
    inner_r = 42
    x0 = cx - screen_w // 2
    y0 = top_y
    # Drop shadow
    sh = Image.new("RGBA", base.size, (0, 0, 0, 0))
    ImageDraw.Draw(sh).rounded_rectangle(
        [x0 - bezel - 6, y0 - bezel + 18, x0 + screen_w + bezel + 6, y0 + screen_h + bezel + 30],
        radius=outer_r + 6,
        fill=(0, 0, 0, 165),
    )
    sh = sh.filter(ImageFilter.GaussianBlur(radius=28))
    base.alpha_composite(sh)

    d = ImageDraw.Draw(base)
    # Outer titanium frame
    d.rounded_rectangle(
        [x0 - bezel, y0 - bezel, x0 + screen_w + bezel, y0 + screen_h + bezel],
        radius=outer_r,
        fill=(22, 23, 28, 255),
        outline=(86, 90, 102, 255),
        width=3,
    )
    # Subtle inner black lip
    d.rounded_rectangle(
        [x0 - 4, y0 - 4, x0 + screen_w + 4, y0 + screen_h + 4],
        radius=inner_r + 3,
        fill=(4, 4, 5, 255),
    )
    # Screen
    paste_rounded(base, screen_img, (x0, y0, x0 + screen_w, y0 + screen_h), radius=inner_r)
    # Punch-hole front camera dot
    d.ellipse([cx - 10, y0 + 16, cx + 10, y0 + 36], fill=(6, 7, 9, 255), outline=(36, 38, 44, 255), width=2)


def render_app_camera_screen(
    tiles: dict[str, Image.Image],
    viewfinder_img: Image.Image,
    selected_name: str,
    subtitle: str,
    tray_names: list[str],
    recording: bool = False,
    show_fx_dock: bool = False,
    show_import_dock: bool = False,
    fx_pill_text: str = "FX",
    fx_active: bool = False,
    rec_time: str = "00:08",
    iso_pill: str | None = None,
) -> Image.Image:
    """Pixel-accurate English Tovi Camera live screen (720x1540)."""
    sw, sh = 720, 1540
    im = Image.new("RGBA", (sw, sh), (10, 10, 12, 255))
    d = draw_rgba(im)

    # Top RetroDisplay HUD
    hud_y = 48
    mf = font(18, "mono")
    d.rectangle([28, hud_y - 8, 60, hud_y + 8], outline=(190, 230, 195), width=2)
    d.rectangle([32, hud_y - 4, 52, hud_y + 4], fill=(138, 224, 150))
    d.text((70, hud_y), "82%", font=mf, fill=TEXT, anchor="lm")
    d.text((195, hud_y), "[9999+]", font=mf, fill=TEXT, anchor="mm")
    d.text((310, hud_y), "STD", font=mf, fill=TEXT, anchor="mm")
    d.text((420, hud_y), "REC" if recording else "STBY", font=mf, fill=RED if recording else GOLD, anchor="mm")
    d.text((sw - 28, hud_y), "26.12.15", font=mf, fill=GOLD, anchor="rm")

    # Header bar (camera pill + flash + settings)
    d.rounded_rectangle([20, 78, 390, 150], radius=36, fill=(22, 23, 27, 255), outline=(44, 46, 52, 255), width=1)
    # Tiny gold camera glyph
    d.rounded_rectangle([38, 102, 68, 126], radius=4, outline=GOLD, width=2)
    d.ellipse([47, 108, 59, 120], outline=GOLD, width=2)
    d.text((84, 102), selected_name, font=font(22, "bold"), fill=GOLD, anchor="lm")
    d.text((84, 129), subtitle, font=font(15, "med"), fill=MUTED, anchor="lm")

    # Flash & Settings circles
    for cx_b in (sw - 122, sw - 52):
        d.ellipse([cx_b - 26, 88, cx_b + 26, 140], fill=(22, 23, 27, 255), outline=(48, 50, 56, 255), width=1)
    # Flash bolt
    d.line([(sw - 128, 102), (sw - 116, 126)], fill=TEXT, width=2)
    d.line([(sw - 134, 102), (sw - 110, 126)], fill=TEXT, width=2)
    # Settings hexagon
    d.ellipse([sw - 62, 104, sw - 42, 124], outline=TEXT, width=2)

    # Viewfinder area (y=168 .. 1136)
    vf_box = (0, 168, sw, 1136)
    vf = cover_crop(viewfinder_img, sw, 1136 - 168)
    im.paste(vf, (0, 168))

    # Top overlay pills inside viewfinder
    px = 20
    py = 192
    pf = font(18, "demi")
    pills = []
    if iso_pill:
        pills.append((iso_pill, TEXT, (14, 15, 18, 220), None))
    pills.append(("AF", TEXT, (14, 15, 18, 220), None))
    if recording:
        pills.append((f"   {rec_time}", RED, (48, 12, 14, 235), RED))
    else:
        pills.append(("8mm", TEXT, (14, 15, 18, 220), None))
    pills.append(("IMPORT", TEXT, (14, 15, 18, 220), None))
    for label, col, bg_c, bd_c in pills:
        bb = d.textbbox((0, 0), label, font=pf)
        pw = (bb[2] - bb[0]) + 34
        d.rounded_rectangle([px, py, px + pw, py + 44], radius=22, fill=bg_c, outline=bd_c, width=2 if bd_c else 0)
        if bd_c == RED:
            d.ellipse([px + 14, py + 15, px + 28, py + 29], fill=RED)
        d.text((px + pw // 2, py + 22), label, font=pf, fill=col, anchor="mm")
        px += pw + 10

    # Right EV pill
    d.rounded_rectangle([sw - 168, py, sw - 20, py + 44], radius=22, fill=(14, 15, 18, 220))
    d.text((sw - 94, py + 22), "EV +0.0", font=pf, fill=TEXT, anchor="mm")

    # Optional Dark-Gold FX Dock inside viewfinder
    if show_fx_dock:
        dx0, dy0, dx1, dy1 = 22, 760, sw - 22, 1030
        d.rounded_rectangle([dx0, dy0, dx1, dy1], radius=24, fill=(16, 17, 21, 240), outline=(255, 198, 41, 110), width=2)
        d.text((dx0 + 22, dy0 + 28), "RETRO FX", font=font(18, "bold"), fill=GOLD, anchor="lm")
        d.rounded_rectangle([dx1 - 88, dy0 + 14, dx1 - 18, dy0 + 42], radius=14, fill=(255, 255, 255, 26))
        d.text((dx1 - 53, dy0 + 28), "Done", font=font(15, "med"), fill=MUTED, anchor="mm")
        d.text((dx0 + 22, dy0 + 64), "RETRO FRAME (LIVE PREVIEW)", font=font(14, "med"), fill=MUTED, anchor="lm")
        f_opts = ["Off", "35mm", "Instant", "CCD"]
        fw = (dx1 - dx0 - 44 - 24) // 4
        for i, fl in enumerate(f_opts):
            bx = dx0 + 22 + i * (fw + 8)
            sel = (fl == "35mm")
            d.rounded_rectangle([bx, dy0 + 82, bx + fw, dy0 + 132], radius=14,
                                fill=GOLD if sel else (255, 255, 255, 24),
                                outline=GOLD if sel else (255, 255, 255, 42), width=1)
            d.text((bx + fw // 2, dy0 + 107), fl, font=font(17, "bold" if sel else "med"),
                   fill=(10, 10, 12) if sel else TEXT, anchor="mm")
        d.text((dx0 + 22, dy0 + 158), "LIGHT LEAK & QUARTZ DATE", font=font(14, "med"), fill=MUTED, anchor="lm")
        d.rounded_rectangle([dx0 + 22, dy0 + 178, dx0 + 176, dy0 + 226], radius=14, fill=ORANGE)
        d.text((dx0 + 99, dy0 + 202), "☀ Leak ON", font=font(16, "bold"), fill=(10, 10, 12), anchor="mm")
        stamps = ["Off", "Now", "'98", "'06", "'09"]
        sx0 = dx0 + 188
        stw = (dx1 - 22 - sx0 - 24) // 5
        for i, st in enumerate(stamps):
            bx = sx0 + i * (stw + 6)
            sel = (st == "'98")
            d.rounded_rectangle([bx, dy0 + 178, bx + stw, dy0 + 226], radius=14,
                                fill=GOLD if sel else (255, 255, 255, 24))
            d.text((bx + stw // 2, dy0 + 202), st, font=font(15, "bold" if sel else "med"),
                   fill=(10, 10, 12) if sel else TEXT, anchor="mm")

    if show_import_dock:
        dx0, dy0, dx1, dy1 = 22, 830, sw - 22, 1030
        d.rounded_rectangle([dx0, dy0, dx1, dy1], radius=24, fill=(16, 17, 21, 242), outline=(255, 198, 41, 110), width=2)
        d.text((dx0 + 22, dy0 + 28), f"IMPORT · {selected_name}", font=font(18, "bold"), fill=GOLD, anchor="lm")
        cw = (dx1 - dx0 - 54) // 2
        d.rounded_rectangle([dx0 + 20, dy0 + 62, dx0 + 20 + cw, dy1 - 20], radius=16, fill=(28, 30, 36, 255), outline=(255, 198, 41, 110), width=2)
        d.text((dx0 + 38, dy0 + 96), "Develop Photo", font=font(21, "bold"), fill=GOLD, anchor="lm")
        d.text((dx0 + 38, dy0 + 132), "Physical ISP + Frame/Date", font=font(15, "med"), fill=MUTED, anchor="lm")
        x2 = dx0 + 34 + cw
        d.rounded_rectangle([x2, dy0 + 62, x2 + cw, dy1 - 20], radius=16, fill=(28, 30, 36, 255), outline=(255, 122, 47, 130), width=2)
        d.text((x2 + 18, dy0 + 96), "Video to 8mm", font=font(21, "bold"), fill=ORANGE, anchor="lm")
        d.text((x2 + 18, dy0 + 132), "12fps + Lo-Fi Tape Audio", font=font(15, "med"), fill=MUTED, anchor="lm")

    # Zoom 1x | 2x pill + bottom-right FX pill inside lower viewfinder
    zy = 1054
    d.rounded_rectangle([sw // 2 - 96, zy, sw // 2 + 96, zy + 56], radius=28, fill=(14, 15, 18, 225))
    d.ellipse([sw // 2 - 90, zy + 5, sw // 2 - 2, zy + 51], fill=GOLD)
    d.text((sw // 2 - 46, zy + 28), "1×", font=font(19, "bold"), fill=(10, 10, 12), anchor="mm")
    d.text((sw // 2 + 46, zy + 28), "2×", font=font(19, "med"), fill=TEXT, anchor="mm")
    # FX pill
    fxf = font(18, "demi")
    fb = d.textbbox((0, 0), fx_pill_text, font=fxf)
    fpw = max(84, (fb[2] - fb[0]) + 36)
    d.rounded_rectangle([sw - 18 - fpw, zy + 4, sw - 18, zy + 52], radius=24, fill=(14, 15, 18, 225),
                        outline=GOLD if fx_active else None, width=1 if fx_active else 0)
    d.text((sw - 18 - fpw // 2, zy + 28), fx_pill_text, font=fxf, fill=GOLD if fx_active else TEXT, anchor="mm")

    # Bottom camera tray (6 visible photorealistic icons)
    tray_y = 1154
    tile_s = 96
    gap = 16
    start_x = (sw - (len(tray_names) * tile_s + (len(tray_names) - 1) * gap)) // 2
    for idx, tname in enumerate(tray_names):
        tx = start_x + idx * (tile_s + gap)
        sel = (tname == selected_name)
        paste_rounded(im, tiles[tname], (tx, tray_y, tx + tile_s, tray_y + tile_s), radius=16,
                      stroke=GOLD if sel else (52, 54, 62), stroke_w=4 if sel else 1)
        # Lock badge on paid styles
        if tname in ("CCD 2003", "CLASSIC NC", "DIGITAL 01", "PLASTIC 82", "STREET 84", "FISHEYE 05"):
            lx, ly = tx + tile_s - 18, tray_y + tile_s - 18
            d.ellipse([lx - 14, ly - 14, lx + 14, ly + 14], fill=(12, 13, 16, 235))
            d.rounded_rectangle([lx - 6, ly - 2, lx + 6, ly + 7], radius=2, outline=TEXT, width=2)
            d.arc([lx - 4, ly - 8, lx + 4, ly], 180, 360, fill=TEXT, width=2)
        parts = tname.replace(" COLOR", "\nCOLOR").replace(" MONO", "\nMONO")
        if "DH" not in tname:
            parts = tname.replace(" ", "\n")
        lines = parts.split("\n")
        for li, ltxt in enumerate(lines[:2]):
            d.text((tx + tile_s // 2, tray_y + tile_s + 18 + li * 19), ltxt, font=font(15, "demi"),
                   fill=GOLD if sel else TEXT, anchor="mm")

    # Bottom shutter bar
    sh_y = 1412
    # Thumbnail on left
    paste_rounded(im, viewfinder_img, (48, sh_y - 42, 132, sh_y + 42), radius=14, stroke=(96, 98, 106), stroke_w=2)
    # Center shutter
    if recording:
        d.ellipse([sw // 2 - 64, sh_y - 64, sw // 2 + 64, sh_y + 64], outline=RED, width=6)
        d.rounded_rectangle([sw // 2 - 26, sh_y - 26, sw // 2 + 26, sh_y + 26], radius=10, fill=RED)
    else:
        d.ellipse([sw // 2 - 64, sh_y - 64, sw // 2 + 64, sh_y + 64], outline=GOLD, width=6)
        d.ellipse([sw // 2 - 52, sh_y - 52, sw // 2 + 52, sh_y + 52], fill=(244, 245, 248))
    # Flip camera icon on right
    fx_c = sw - 90
    d.ellipse([fx_c - 42, sh_y - 42, fx_c + 42, sh_y + 42], fill=(16, 17, 20), outline=(58, 60, 68), width=2)
    d.arc([fx_c - 20, sh_y - 20, fx_c + 20, sh_y + 20], 205, 345, fill=TEXT, width=3)
    d.arc([fx_c - 20, sh_y - 20, fx_c + 20, sh_y + 20], 25, 165, fill=TEXT, width=3)

    return im.convert("RGB")


def build_01_hero(tiles, imgs):
    base = make_backdrop((W // 2, 520, 620, GOLD, 70), (W // 2, 1680, 560, (55, 120, 210), 65))
    draw_header(
        base,
        kicker="TRUE PHYSICS · NOT FLAT FILTERS",
        line1="Real CCD & 35mm",
        line2="Film On Your Phone",
        subtitle="4 Free Cameras · Free Pro Trials · Zero Ads",
    )
    vf = imgs["street_ccd_2003"]
    screen = render_app_camera_screen(
        tiles=tiles,
        viewfinder_img=vf,
        selected_name="CCD 2003",
        subtitle="Y2K Flash Digicam · Cool Silver Tone",
        tray_names=["DH 2++ COLOR", "CCD 2003", "CLASSIC NC", "DH 2++ MONO", "PLASTIC 82", "AGFA 505"],
        fx_pill_text="FX",
    )
    draw_phone_frame(base, screen, W // 2, 428, 670, 1430)

    # Floating crisp badges left & right
    d = draw_rgba(base)
    for bx, by, txt, col in [
        (36, 760, "5-Stage\nPhysics ISP", GOLD),
        (W - 222, 920, "Free Trials\nNo Watermark", GREEN),
    ]:
        d.rounded_rectangle([bx, by, bx + 186, by + 94], radius=22, fill=(18, 19, 24, 245), outline=(*col, 180), width=2)
        d.text((bx + 93, by + 47), txt, font=font(22, "bold"), fill=col, anchor="mm", align="center")
    base.convert("RGB").save(OUT_DIR / "01_hero_retro_camera.png", "PNG")


def build_02_ten_cameras(tiles, imgs):
    base = make_backdrop((260, 420, 560, GOLD, 65), (840, 1520, 580, (58, 158, 118), 65))
    draw_header(
        base,
        kicker="10 COLLECTIBLE CAMERAS",
        line1="Rare Toy Digicams",
        line2="& Classic Film",
        subtitle="Digital Harinezumi 2++ · CCD 2003 · Classic NC & More",
    )
    catalog = [
        ("DH 2++ COLOR", "2009 Cult Toy · Warm Glow", True),
        ("DH 2++ MONO", "Hard-Grain Monochrome", True),
        ("AGFA 505", "Soft Pastel Pocket Digicam", True),
        ("PIENI 8", "1.2MP Keychain Mini Toy", True),
        ("CCD 2003", "Y2K Flash-Ready Silver CCD", False),
        ("CLASSIC NC", "Japanese Negative Teal-Warm", False),
        ("DIGITAL 01", "2001 Blue-Silver Street CCD", False),
        ("PLASTIC 82", "1982 Lomo Rich Vignette", False),
        ("STREET 84", "Warm Golden Street Film", False),
        ("FISHEYE 05", "180° Spherical Y2K Wide", False),
    ]
    d = draw_rgba(base)
    margin_x = 58
    gap_x, gap_y = 26, 24
    cw = (W - margin_x * 2 - gap_x) // 2
    ch = 246
    start_y = 436
    for i, (cname, desc, is_free) in enumerate(catalog):
        row, col = divmod(i, 2)
        x0 = margin_x + col * (cw + gap_x)
        y0 = start_y + row * (ch + gap_y)
        d.rounded_rectangle([x0, y0, x0 + cw, y0 + ch], radius=26, fill=(18, 19, 24, 245),
                            outline=(255, 198, 41, 100) if is_free else (72, 75, 86, 255), width=2)
        paste_rounded(base, tiles[cname], (x0 + 18, y0 + 26, x0 + 18 + 194, y0 + 26 + 194), radius=20,
                      stroke=(255, 198, 41, 140) if is_free else (82, 85, 96), stroke_w=2)
        tx = x0 + 228
        # Badge
        btxt = "FREE" if is_free else "PRO · 1×"
        bfill = (20, 48, 30, 240) if is_free else (46, 37, 16, 240)
        bcol = GREEN if is_free else GOLD
        d.rounded_rectangle([tx, y0 + 34, tx + (88 if is_free else 118), y0 + 68], radius=12, fill=bfill, outline=(*bcol, 150), width=1)
        d.text((tx + (44 if is_free else 59), y0 + 51), btxt, font=font(18, "bold"), fill=bcol, anchor="mm")
        # Name & tagline
        d.text((tx, y0 + 106), cname, font=font(27, "bold"), fill=TEXT, anchor="lm")
        words = desc.split(" ")
        mid = len(words) // 2
        l1 = " ".join(words[:mid + 1])
        l2 = " ".join(words[mid + 1:])
        d.text((tx, y0 + 148), l1, font=font(20, "med"), fill=MUTED, anchor="lm")
        if l2:
            d.text((tx, y0 + 178), l2, font=font(20, "med"), fill=MUTED, anchor="lm")

    # Bottom summary pill
    pill_txt = "No Watermarks"
    pf_bot = font(26, "demi")
    pb = d.textbbox((0, 0), pill_txt, font=pf_bot)
    pw_bot = (pb[2] - pb[0]) + 88
    px_bot = (W - pw_bot) // 2
    d.rounded_rectangle([px_bot, 1804, px_bot + pw_bot, 1872], radius=34, fill=(44, 36, 16, 240), outline=(255, 198, 41, 150), width=2)
    d.text((W // 2, 1838), pill_txt, font=pf_bot, fill=GOLD, anchor="mm")
    base.convert("RGB").save(OUT_DIR / "02_ten_iconic_cameras.png", "PNG")


def build_03_before_after(tiles, imgs):
    base = make_backdrop((200, 560, 580, (55, 150, 120), 65), (860, 1460, 560, GOLD, 70))
    draw_header(
        base,
        kicker="5-STAGE OPTICAL & SENSOR ENGINE",
        line1="Real Optics, Grain",
        line2="& Film Halation",
        subtitle="True physical camera simulation — never flat overlays",
    )
    d = draw_rgba(base)

    # Large hero Before / After split card (Japanese street: RAW vs CLASSIC NC)
    x0, y0, x1, y1 = 68, 438, W - 68, 1236
    cw, ch = x1 - x0, y1 - y0
    raw_s = cover_crop(imgs["street_raw"], cw, ch)
    dev_s = cover_crop(imgs["street_classic_nc"], cw, ch)
    split_x = cw // 2
    combined = Image.new("RGB", (cw, ch))
    combined.paste(raw_s.crop((0, 0, split_x, ch)), (0, 0))
    combined.paste(dev_s.crop((split_x, 0, cw, ch)), (split_x, 0))
    paste_rounded(base, combined, (x0, y0, x1, y1), radius=30, stroke=(255, 198, 41, 160), stroke_w=3)

    # Split divider line + crisp vector arrows inside gold handle
    mx = x0 + split_x
    my = (y0 + y1) // 2
    d.line([(mx, y0 + 2), (mx, y1 - 2)], fill=GOLD, width=4)
    d.ellipse([mx - 34, my - 34, mx + 34, my + 34], fill=GOLD, outline=(12, 12, 14), width=4)
    d.polygon([(mx - 18, my), (mx - 6, my - 10), (mx - 6, my + 10)], fill=(10, 10, 12))
    d.polygon([(mx + 18, my), (mx + 6, my - 10), (mx + 6, my + 10)], fill=(10, 10, 12))

    # Left / Right top labels
    d.rounded_rectangle([x0 + 24, y0 + 24, x0 + 228, y0 + 74], radius=25, fill=(12, 13, 16, 220), outline=(255, 255, 255, 90), width=1)
    d.text((x0 + 126, y0 + 49), "RAW PHONE", font=font(21, "bold"), fill=TEXT, anchor="mm")
    d.rounded_rectangle([x1 - 246, y0 + 24, x1 - 24, y0 + 74], radius=25, fill=(12, 13, 16, 230), outline=GOLD, width=2)
    d.text((x1 - 135, y0 + 49), "CLASSIC NC", font=font(21, "bold"), fill=GOLD, anchor="mm")

    # Bottom 2 real-engine sample cards: DH 2++ COLOR & DH 2++ MONO (true B&W!)
    by0, by1 = 1272, 1838
    bw = (W - 68 * 2 - 28) // 2
    for idx, (img_key, badge_txt, sub_txt) in enumerate([
        ("portrait_dh2_color", "DH 2++ COLOR", "Warm 2009 Toy Digital"),
        ("portrait_dh2_mono", "DH 2++ MONO", "Hard-Grain Monochrome"),
    ]):
        bx0 = 68 + idx * (bw + 28)
        bx1 = bx0 + bw
        paste_rounded(base, imgs[img_key], (bx0, by0, bx1, by1), radius=26, stroke=(76, 80, 92), stroke_w=2)
        d.rounded_rectangle([bx0 + 18, by0 + 18, bx0 + 226, by0 + 62], radius=22, fill=(12, 13, 16, 225), outline=GOLD, width=2)
        d.text((bx0 + 122, by0 + 40), badge_txt, font=font(19, "bold"), fill=GOLD, anchor="mm")
        d.rounded_rectangle([bx0 + 18, by1 - 60, bx1 - 18, by1 - 16], radius=14, fill=(12, 13, 16, 215))
        d.text(((bx0 + bx1) // 2, by1 - 38), sub_txt, font=font(19, "med"), fill=TEXT, anchor="mm")

    base.convert("RGB").save(OUT_DIR / "03_physics_before_after.png", "PNG")


def build_04_frames_leaks_dates(tiles, imgs):
    base = make_backdrop((220, 680, 620, ORANGE, 75), (820, 1460, 580, GOLD, 65))
    draw_header(
        base,
        kicker="LIVE DARKROOM FX",
        line1="35mm Frames, Leaks",
        line2="& Quartz Dates",
        subtitle="Preview 35mm sprockets, instant borders & light leaks live",
    )
    p_35mm = wrap_35mm(apply_date_stamp(apply_light_leak(imgs["street_dh2_color"], "left"), "'98 12 15"), "DH2")
    p_pol = wrap_polaroid(apply_date_stamp(imgs["portrait_classic_nc"], "'26 12 15"), "CLASSIC NC", "'26 12 15")
    p_ccd = wrap_ccd_hud(apply_date_stamp(imgs["street_ccd_2003"], "'06 12 15"), "C03")

    def place_tilted(img: Image.Image, target_w: int, cx: int, cy: int, angle: float):
        scale = target_w / img.width
        rs = img.resize((target_w, int(img.height * scale)), Image.Resampling.LANCZOS).convert("RGBA")
        rot = rs.rotate(angle, resample=Image.Resampling.BICUBIC, expand=True)
        sh = Image.new("RGBA", rot.size, (0, 0, 0, 0))
        sh.paste((0, 0, 0, 140), (0, 0), rot.split()[3])
        sh = sh.filter(ImageFilter.GaussianBlur(18))
        base.alpha_composite(sh, (cx - rot.width // 2, cy - rot.height // 2 + 16))
        base.alpha_composite(rot, (cx - rot.width // 2, cy - rot.height // 2))

    place_tilted(p_35mm, 410, 250, 860, 8.5)
    place_tilted(p_ccd, 410, 830, 890, -8.0)
    place_tilted(p_pol, 470, W // 2, 910, 1.5)

    # Bottom live Dark-Gold FX Dock graphic (crisp alpha-blended dark obsidian pills!)
    d = draw_rgba(base)
    dx0, dy0, dx1, dy1 = 68, 1345, W - 68, 1825
    d.rounded_rectangle([dx0, dy0, dx1, dy1], radius=34, fill=(16, 17, 21, 245), outline=(255, 198, 41, 145), width=3)
    d.text((dx0 + 36, dy0 + 48), "RETRO DARKROOM FX", font=font(26, "bold"), fill=GOLD, anchor="lm")
    d.rounded_rectangle([dx1 - 144, dy0 + 24, dx1 - 32, dy0 + 70], radius=23, fill=(24, 48, 32, 245), outline=(100, 232, 120, 130), width=1)
    d.ellipse([dx1 - 124, dy0 + 40, dx1 - 110, dy0 + 54], fill=GREEN)
    d.text((dx1 - 74, dy0 + 47), "Live", font=font(22, "demi"), fill=GREEN, anchor="mm")

    d.text((dx0 + 36, dy0 + 114), "RETRO FRAME BORDER", font=font(20, "med"), fill=MUTED, anchor="lm")
    opts = ["Off", "35mm Film", "Instant", "CCD HUD"]
    ow = (dx1 - dx0 - 72 - 36) // 4
    for i, opt in enumerate(opts):
        bx = dx0 + 36 + i * (ow + 12)
        sel = (opt == "35mm Film")
        d.rounded_rectangle([bx, dy0 + 144, bx + ow, dy0 + 224], radius=20,
                            fill=GOLD if sel else (32, 34, 40, 255),
                            outline=GOLD if sel else (68, 70, 80, 255), width=2)
        d.text((bx + ow // 2, dy0 + 184), opt, font=font(24, "bold" if sel else "med"),
               fill=(10, 10, 12) if sel else TEXT, anchor="mm")

    d.text((dx0 + 36, dy0 + 278), "OPTICAL LIGHT LEAK & GLOWING QUARTZ DATE", font=font(20, "med"), fill=MUTED, anchor="lm")
    d.rounded_rectangle([dx0 + 36, dy0 + 312, dx0 + 292, dy0 + 392], radius=20, fill=ORANGE)
    # Crisp sun circle icon
    d.ellipse([dx0 + 62, dy0 + 342, dx0 + 82, dy0 + 362], fill=(10, 10, 12))
    d.text((dx0 + 178, dy0 + 352), "Light Leak ON", font=font(23, "bold"), fill=(10, 10, 12), anchor="mm")
    stamps = ["Off", "Now", "'98", "'06", "'09"]
    sx0 = dx0 + 312
    stw = (dx1 - 36 - sx0 - 40) // 5
    for i, st in enumerate(stamps):
        bx = sx0 + i * (stw + 10)
        sel = (st == "'98")
        d.rounded_rectangle([bx, dy0 + 312, bx + stw, dy0 + 392], radius=20,
                            fill=GOLD if sel else (32, 34, 40, 255),
                            outline=GOLD if sel else (68, 70, 80, 255), width=2)
        d.text((bx + stw // 2, dy0 + 352), st, font=font(23, "bold" if sel else "med"),
               fill=(10, 10, 12) if sel else TEXT, anchor="mm")

    base.convert("RGB").save(OUT_DIR / "04_frames_leaks_dates.png", "PNG")


def build_05_8mm_lofi_video(tiles, imgs):
    base = make_backdrop((W // 2, 540, 620, RED, 55), (W // 2, 1600, 600, ORANGE, 65))
    draw_header(
        base,
        kicker="8MM CAMCORDER + LO-FI AUDIO",
        line1="Shoot & Convert",
        line2="8mm Retro Video",
        subtitle="12 FPS vintage motion with warm analog tape audio DSP",
    )
    vf = apply_light_leak(imgs["portrait_dh2_color"], "right")
    screen = render_app_camera_screen(
        tiles=tiles,
        viewfinder_img=vf,
        selected_name="DH 2++ COLOR",
        subtitle="960×720 · Virtual Toy Sensor",
        tray_names=["DH 2++ COLOR", "DH 2++ MONO", "AGFA 505", "PIENI 8", "CCD 2003", "CLASSIC NC"],
        recording=True,
        rec_time="00:08",
        iso_pill="ISO 100",
        fx_pill_text="Leak",
        fx_active=True,
    )
    draw_phone_frame(base, screen, W // 2, 434, 650, 1388)

    # Floating Lo-Fi Audio Waveform + Video Import Callout Card
    d = draw_rgba(base)
    cx0, cy0, cx1, cy1 = 64, 1090, W - 64, 1272
    d.rounded_rectangle([cx0, cy0, cx1, cy1], radius=26, fill=(16, 17, 22, 245), outline=(255, 122, 47, 180), width=3)
    d.text((cx0 + 34, cy0 + 44), "LO-FI VINTAGE TAPE AUDIO DSP", font=font(22, "bold"), fill=ORANGE, anchor="lm")
    d.text((cx0 + 34, cy0 + 82), "Convert gallery videos to 12fps 8mm MP4 + warm tape sound", font=font(21, "med"), fill=TEXT, anchor="lm")
    wx = cx0 + 34
    wy = cy0 + 138
    for i in range(44):
        bh = int(12 + 28 * abs(math.sin(i * 0.42) * math.cos(i * 0.17)))
        col = ORANGE if i < 26 else GOLD
        d.rounded_rectangle([wx + i * 20, wy - bh // 2, wx + i * 20 + 10, wy + bh // 2], radius=4, fill=col)

    base.convert("RGB").save(OUT_DIR / "05_8mm_lofi_video.png", "PNG")


def draw_comparison_slide(
    base: Image.Image,
    kicker: str,
    line1: str,
    line2: str,
    subtitle: str,
    top_left_img: Image.Image,
    top_right_img: Image.Image,
    top_left_label: str,
    top_right_label: str,
    bottom_cards: list[tuple[Image.Image, str, str]],
    out_name: str,
):
    draw_header(base, kicker=kicker, line1=line1, line2=line2, subtitle=subtitle)
    d = draw_rgba(base)

    # Large hero Before / After split card
    x0, y0, x1, y1 = 68, 438, W - 68, 1236
    cw, ch = x1 - x0, y1 - y0
    raw_s = cover_crop(top_left_img, cw, ch)
    dev_s = cover_crop(top_right_img, cw, ch)
    split_x = cw // 2
    combined = Image.new("RGB", (cw, ch))
    combined.paste(raw_s.crop((0, 0, split_x, ch)), (0, 0))
    combined.paste(dev_s.crop((split_x, 0, cw, ch)), (split_x, 0))
    paste_rounded(base, combined, (x0, y0, x1, y1), radius=30, stroke=(255, 198, 41, 160), stroke_w=3)

    # Split divider line + crisp vector arrows inside gold handle
    mx = x0 + split_x
    my = (y0 + y1) // 2
    d.line([(mx, y0 + 2), (mx, y1 - 2)], fill=GOLD, width=4)
    d.ellipse([mx - 34, my - 34, mx + 34, my + 34], fill=GOLD, outline=(12, 12, 14), width=4)
    d.polygon([(mx - 18, my), (mx - 6, my - 10), (mx - 6, my + 10)], fill=(10, 10, 12))
    d.polygon([(mx + 18, my), (mx + 6, my - 10), (mx + 6, my + 10)], fill=(10, 10, 12))

    # Left / Right top labels
    lf = font(21, "bold")
    lb = d.textbbox((0, 0), top_left_label, font=lf)
    lw = (lb[2] - lb[0]) + 48
    d.rounded_rectangle([x0 + 24, y0 + 24, x0 + 24 + lw, y0 + 74], radius=25, fill=(12, 13, 16, 220), outline=(255, 255, 255, 90), width=1)
    d.text((x0 + 24 + lw // 2, y0 + 49), top_left_label, font=lf, fill=TEXT, anchor="mm")

    rb = d.textbbox((0, 0), top_right_label, font=lf)
    rw = (rb[2] - rb[0]) + 48
    d.rounded_rectangle([x1 - 24 - rw, y0 + 24, x1 - 24, y0 + 74], radius=25, fill=(12, 13, 16, 230), outline=GOLD, width=2)
    d.text((x1 - 24 - rw // 2, y0 + 49), top_right_label, font=lf, fill=GOLD, anchor="mm")

    # Bottom 2 real-engine sample cards
    by0, by1 = 1272, 1838
    bw = (W - 68 * 2 - 28) // 2
    bf = font(19, "bold")
    for idx, (card_img, badge_txt, sub_txt) in enumerate(bottom_cards):
        bx0 = 68 + idx * (bw + 28)
        bx1 = bx0 + bw
        paste_rounded(base, card_img, (bx0, by0, bx1, by1), radius=26, stroke=(76, 80, 92), stroke_w=2)
        bb = d.textbbox((0, 0), badge_txt, font=bf)
        bpw = (bb[2] - bb[0]) + 40
        d.rounded_rectangle([bx0 + 18, by0 + 18, bx0 + 18 + bpw, by0 + 62], radius=22, fill=(12, 13, 16, 225), outline=GOLD, width=2)
        d.text((bx0 + 18 + bpw // 2, by0 + 40), badge_txt, font=bf, fill=GOLD, anchor="mm")
        d.rounded_rectangle([bx0 + 18, by1 - 60, bx1 - 18, by1 - 16], radius=14, fill=(12, 13, 16, 215))
        d.text(((bx0 + bx1) // 2, by1 - 38), sub_txt, font=font(19, "med"), fill=TEXT, anchor="mm")

    base.convert("RGB").save(OUT_DIR / out_name, "PNG")


def build_06_ccd_digicam_looks(tiles, imgs):
    base = make_backdrop((220, 520, 600, (68, 136, 228), 70), (840, 1520, 580, GOLD, 65))
    draw_comparison_slide(
        base=base,
        kicker="Y2K CCD & POCKET DIGICAM",
        line1="Crisp Y2K Silver",
        line2="& Dreamy Pastel",
        subtitle="Authentic early-2000s digital color, glow & cool flash tones",
        top_left_img=imgs["portrait_raw"],
        top_right_img=imgs["portrait_ccd_2003"],
        top_left_label="RAW PHONE",
        top_right_label="CCD 2003",
        bottom_cards=[
            (imgs["street_agfa_505"], "AGFA 505", "Soft 2009 Pastel Tone"),
            (imgs["street_digital_01"], "DIGITAL 01", "2001 Blue-Silver Street"),
        ],
        out_name="06_ccd_digicam_looks.png",
    )


def build_07_lomo_fisheye_looks(tiles, imgs):
    base = make_backdrop((240, 520, 620, ORANGE, 72), (820, 1540, 600, (196, 78, 146), 62))
    draw_comparison_slide(
        base=base,
        kicker="LOMO · MINI TOY · 180° FISHEYE",
        line1="Bold Toy Vignette",
        line2="& Wild Fisheye",
        subtitle="Zero Ads · Zero Subscriptions · 100% Offline Camera",
        top_left_img=imgs["cafe_raw"],
        top_right_img=imgs["cafe_plastic_82"],
        top_left_label="RAW PHONE",
        top_right_label="PLASTIC 82",
        bottom_cards=[
            (imgs["portrait_pieni_8"], "PIENI 8", "1.2MP Keychain Mini Toy"),
            (imgs["street_fisheye_05"], "FISHEYE 05", "180° Spherical Y2K Wide"),
        ],
        out_name="07_lomo_fisheye_looks.png",
    )


def build_08_social_sharing(tiles, imgs):
    base = make_backdrop((220, 520, 620, (214, 72, 138), 68), (840, 1520, 620, GOLD, 72))
    draw_header(
        base,
        kicker="ONE-TAP SOCIAL SHARING",
        line1="Share Your Retro",
        line2="Shots Everywhere",
        subtitle="Ready for Posts, Stories, Reels & Friends — No Watermarks",
    )

    # Fanned hero share preview: 35mm framed street photo + Polaroid portrait + 8mm video badge
    p_left = wrap_35mm(apply_date_stamp(apply_light_leak(imgs["street_classic_nc"], "left"), "'98 12 15"), "CNC")
    p_right = wrap_polaroid(apply_date_stamp(imgs["portrait_ccd_2003"], "'26 12 15"), "CCD 2003", "'26 12 15")

    def place_card(img: Image.Image, target_w: int, cx: int, cy: int, angle: float):
        scale = target_w / img.width
        rs = img.resize((target_w, int(img.height * scale)), Image.Resampling.LANCZOS).convert("RGBA")
        rot = rs.rotate(angle, resample=Image.Resampling.BICUBIC, expand=True)
        sh = Image.new("RGBA", rot.size, (0, 0, 0, 0))
        sh.paste((0, 0, 0, 145), (0, 0), rot.split()[3])
        sh = sh.filter(ImageFilter.GaussianBlur(18))
        base.alpha_composite(sh, (cx - rot.width // 2, cy - rot.height // 2 + 16))
        base.alpha_composite(rot, (cx - rot.width // 2, cy - rot.height // 2))

    place_card(p_left, 430, 320, 770, 6.5)
    place_card(p_right, 430, 738, 780, -5.5)

    d = draw_rgba(base)
    # Floating 8mm MP4 ready pill cleanly below the Polaroid chin
    d.rounded_rectangle([W // 2 - 176, 1106, W // 2 + 176, 1160], radius=27, fill=(18, 19, 24, 245), outline=GOLD, width=2)
    d.ellipse([W // 2 - 152, 1126, W // 2 - 138, 1140], fill=RED)
    d.text((W // 2 + 10, 1133), "Photos & 8mm MP4 Ready", font=font(21, "bold"), fill=GOLD_SOFT, anchor="mm")

    # Sleek Dark-Gold Native Share Sheet Card
    sx0, sy0, sx1, sy1 = 68, 1184, W - 68, 1848
    d.rounded_rectangle([sx0, sy0, sx1, sy1], radius=36, fill=(16, 17, 22, 248), outline=(255, 198, 41, 145), width=3)
    # Handle bar at top of sheet
    d.rounded_rectangle([W // 2 - 44, sy0 + 18, W // 2 + 44, sy0 + 26], radius=4, fill=(76, 80, 92, 255))

    d.text((sx0 + 38, sy0 + 68), "SHARE INSTANTLY", font=font(26, "bold"), fill=GOLD, anchor="lm")
    d.rounded_rectangle([sx1 - 214, sy0 + 46, sx1 - 36, sy0 + 90], radius=22, fill=(20, 48, 30, 245), outline=(100, 232, 120, 145), width=1)
    d.text((sx1 - 125, sy0 + 68), "No Watermark", font=font(20, "bold"), fill=GREEN, anchor="mm")

    # 2x4 Grid of stylized crisp social platform icons
    platforms = [
        ("Instagram", (225, 68, 132), "ig"),
        ("TikTok", (56, 214, 210), "tt"),
        ("Stories", (255, 134, 62), "story"),
        ("Reels", (176, 98, 255), "reel"),
        ("X", (236, 238, 244), "x"),
        ("Shorts", (255, 76, 76), "yt"),
        ("Messages", (92, 224, 128), "msg"),
        ("More Apps", GOLD, "more"),
    ]
    pad_x = 46
    cols = 4
    cell_w = (sx1 - sx0 - pad_x * 2) // cols
    row_ys = [sy0 + 186, sy0 + 382]

    for idx, (label, accent, kind) in enumerate(platforms):
        row, col = divmod(idx, cols)
        cx = sx0 + pad_x + col * cell_w + cell_w // 2
        cy = row_ys[row]
        r_box = 56
        # Tinted dark glass square icon container
        bg_tint = (int(accent[0] * 0.16 + 18), int(accent[1] * 0.16 + 19), int(accent[2] * 0.16 + 24), 255)
        d.rounded_rectangle([cx - r_box, cy - r_box, cx + r_box, cy + r_box], radius=30,
                            fill=bg_tint, outline=(*accent, 180), width=2)

        # Crisp custom vector glyph per platform
        if kind == "ig":
            d.rounded_rectangle([cx - 26, cy - 26, cx + 26, cy + 26], radius=14, outline=accent, width=4)
            d.ellipse([cx - 12, cy - 12, cx + 12, cy + 12], outline=accent, width=4)
            d.ellipse([cx + 11, cy - 19, cx + 19, cy - 11], fill=accent)
        elif kind == "tt":
            # Stylized dual-tone music note
            d.line([(cx + 6, cy - 26), (cx + 6, cy + 12)], fill=accent, width=6)
            d.arc([cx - 18, cy + 2, cx + 8, cy + 28], 0, 360, fill=accent, width=6)
            d.arc([cx + 6, cy - 30, cx + 32, cy - 4], 90, 180, fill=(255, 88, 146), width=6)
        elif kind == "story":
            d.ellipse([cx - 27, cy - 27, cx + 27, cy + 27], outline=accent, width=4)
            d.ellipse([cx - 18, cy - 18, cx + 18, cy + 18], outline=GOLD_SOFT, width=3)
            d.line([(cx - 8, cy), (cx + 8, cy)], fill=TEXT, width=4)
            d.line([(cx, cy - 8), (cx, cy + 8)], fill=TEXT, width=4)
        elif kind == "reel":
            d.rounded_rectangle([cx - 26, cy - 24, cx + 26, cy + 24], radius=12, outline=accent, width=4)
            d.line([(cx - 24, cy - 10), (cx + 24, cy - 10)], fill=accent, width=3)
            d.polygon([(cx - 6, cy - 2), (cx - 6, cy + 16), (cx + 12, cy + 7)], fill=accent)
        elif kind == "x":
            d.line([(cx - 20, cy - 20), (cx + 20, cy + 20)], fill=accent, width=6)
            d.line([(cx + 20, cy - 20), (cx - 20, cy + 20)], fill=accent, width=6)
        elif kind == "yt":
            d.rounded_rectangle([cx - 28, cy - 20, cx + 28, cy + 20], radius=12, outline=accent, width=4)
            d.polygon([(cx - 7, cy - 10), (cx - 7, cy + 10), (cx + 13, cy)], fill=accent)
        elif kind == "msg":
            d.rounded_rectangle([cx - 26, cy - 22, cx + 26, cy + 16], radius=14, outline=accent, width=4)
            d.polygon([(cx - 12, cy + 16), (cx - 22, cy + 27), (cx + 2, cy + 16)], fill=accent)
            for dx in (-11, 0, 11):
                d.ellipse([cx + dx - 3, cy - 6, cx + dx + 3, cy], fill=accent)
        else:
            # Share nodes icon
            d.line([(cx - 16, cy), (cx + 14, cy - 18)], fill=accent, width=4)
            d.line([(cx - 16, cy), (cx + 14, cy + 18)], fill=accent, width=4)
            for nx, ny in [(cx - 16, cy), (cx + 14, cy - 18), (cx + 14, cy + 18)]:
                d.ellipse([nx - 8, ny - 8, nx + 8, ny + 8], fill=accent)

        d.text((cx, cy + r_box + 26), label, font=font(21, "demi"), fill=TEXT, anchor="mm")

    # Bottom export format tags strip inside share sheet
    d.line([(sx0 + 38, sy1 - 114), (sx1 - 38, sy1 - 114)], fill=(44, 46, 54), width=2)
    tags = ["35mm & Instant", "8mm Lo-Fi MP4", "Original Raw Copy"]
    tw = (sx1 - sx0 - 76 - 24) // 3
    for i, t in enumerate(tags):
        tx = sx0 + 38 + i * (tw + 12)
        d.rounded_rectangle([tx, sy1 - 86, tx + tw, sy1 - 32], radius=16, fill=(28, 30, 36, 255), outline=(64, 68, 78, 255), width=1)
        d.text((tx + tw // 2, sy1 - 59), t, font=font(19, "demi"), fill=GOLD_SOFT, anchor="mm")

    base.convert("RGB").save(OUT_DIR / "08_instant_social_sharing.png", "PNG")


def main():
    tiles = load_all_camera_tiles()
    imgs = {p.stem: Image.open(p).convert("RGB") for p in DEV_DIR.glob("*.png")}
    build_01_hero(tiles, imgs)
    build_02_ten_cameras(tiles, imgs)
    build_03_before_after(tiles, imgs)
    build_04_frames_leaks_dates(tiles, imgs)
    build_05_8mm_lofi_video(tiles, imgs)
    build_06_ccd_digicam_looks(tiles, imgs)
    build_07_lomo_fisheye_looks(tiles, imgs)
    build_08_social_sharing(tiles, imgs)
    for out in sorted(OUT_DIR.glob("*.png")):
        im = Image.open(out)
        print(f"Generated {out.name}: {im.size[0]}x{im.size[1]} ({out.stat().st_size / 1024:.0f} KB)")


if __name__ == "__main__":
    main()
