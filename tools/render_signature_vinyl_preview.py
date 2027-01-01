#!/usr/bin/env python3
"""Illustrative 1024 px preview for FRMUSIC's Signature Vinyl 4.0 widget.

This script mirrors the shipped geometry and palette so store listings and docs can be regenerated
without a device. It is a design asset generator, not a runtime renderer and does not replace the
Android Canvas implementation in SignatureVinylRenderer.kt.
"""
from __future__ import annotations

import math
import random
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

W = 1024
S = 2  # supersampling
C = W * S
CENTER = C / 2.0
R = CENTER

SAFE = 0.955
OUTER_BOUNDARY = 0.946
RING = 0.878
RING_STROKE = 0.006
PLATTER = 0.535
VINYL = 0.455
ART = 0.185
LABEL_RING = 0.203
SPECTRUM_START = 0.610
SPECTRUM_END = 0.824
BAR_WIDTH = 0.0145

PALETTE = {
    "primary": 0xFF5546F2,
    "secondary": 0xFFF04FE0,
    "highlight": 0xFFFF8AE6,
    "ring": 0xFF48D7FF,
    "control": 0xFFFFC57A,
    "background": 0xFF080B22,
    "background_deep": 0xFF03040D,
    "text": 0xFFF7EFE3,
}


def rgb(hex_value: int) -> tuple[int, int, int]:
    return ((hex_value >> 16) & 0xFF, (hex_value >> 8) & 0xFF, hex_value & 0xFF)


def rgba(hex_value: int, alpha: int = 255) -> tuple[int, int, int, int]:
    r, g, b = rgb(hex_value)
    return r, g, b, alpha


def blend(a: int, b: int, t: float) -> int:
    ar, ag, ab = rgb(a)
    br, bg, bb = rgb(b)
    return (
        (round(ar + (br - ar) * t) << 16)
        | (round(ag + (bg - ag) * t) << 8)
        | round(ab + (bb - ab) * t)
    )


def color_at(angle: float) -> int:
    focus = math.radians(-118)
    weight = 0.5 + 0.5 * math.cos(angle - focus)
    if weight >= 0.5:
        return blend(PALETTE["secondary"], PALETTE["highlight"], (weight - 0.5) * 2)
    return blend(PALETTE["primary"], PALETTE["secondary"], weight * 2)


def font(name: str, size: float) -> ImageFont.FreeTypeFont:
    candidates = [
        Path("C:/Windows/Fonts") / name,
        Path("/usr/share/fonts/truetype/dejavu") / name,
    ]
    for path in candidates:
        if path.exists():
            return ImageFont.truetype(str(path), round(size * S))
    return ImageFont.load_default()


def radial_background() -> Image.Image:
    yy, xx = np.mgrid[0:C, 0:C].astype(np.float32)
    dx = xx - CENTER
    dy = yy - (CENTER - R * 0.12)
    radius = np.sqrt(dx * dx + dy * dy) / (R * OUTER_BOUNDARY)
    stops = [0.0, 0.25, 0.66, 1.0]
    colors = [
        rgb(blend(PALETTE["background"], PALETTE["primary"], 0.16)),
        rgb(blend(PALETTE["background"], PALETTE["primary"], 0.09)),
        rgb(PALETTE["background"]),
        rgb(blend(PALETTE["background_deep"], PALETTE["background"], 0.34)),
    ]
    channel = 0
    image = np.zeros((C, C, 4), dtype=np.float32)
    for idx in range(3):
        mask = (radius >= stops[idx]) & (radius <= stops[idx + 1])
        t = np.clip((radius - stops[idx]) / (stops[idx + 1] - stops[idx]), 0, 1)
        for ch in range(3):
            image[..., ch][mask] = colors[idx][ch] + (colors[idx + 1][ch] - colors[idx][ch]) * t[mask]
    image[..., 3] = np.clip((1 - (radius - 0.985) / 0.015), 0, 1) * 255
    return Image.fromarray(np.clip(image, 0, 255).astype(np.uint8), "RGBA")


def ellipse(draw: ImageDraw.ImageDraw, cx: float, cy: float, radius: float, fill=None, outline=None, width=0):
    box = [cx - radius, cy - radius, cx + radius, cy + radius]
    draw.ellipse(box, fill=fill, outline=outline, width=max(0, round(width)))


def draw_artwork() -> Image.Image:
    """Procedural sunset label so the preview has artwork without shipping third-party covers."""
    size = round(R * ART * 2)
    yy, xx = np.mgrid[0:size, 0:size].astype(np.float32)
    t = yy / size
    top = np.array(rgb(0x16265C), dtype=np.float32)
    mid = np.array(rgb(0xD95B67), dtype=np.float32)
    low = np.array(rgb(0xFFC37A), dtype=np.float32)
    arr = np.zeros((size, size, 4), dtype=np.uint8)
    arr[..., 3] = 255
    for idx, (a, b, start, end) in enumerate([(top, mid, 0.0, 0.62), (mid, low, 0.62, 0.78)]):
        mask = (t >= start) & (t <= end)
        local = np.clip((t - start) / (end - start), 0, 1)
        for ch in range(3):
            arr[..., ch][mask] = (a[ch] + (b[ch] - a[ch]) * local[mask]).astype(np.uint8)
    arr[t > 0.78, 0] = 24
    arr[t > 0.78, 1] = 24
    arr[t > 0.78, 2] = 58
    img = Image.fromarray(arr, "RGBA")
    d = ImageDraw.Draw(img, "RGBA")
    sun_x, sun_y, sun_r = size * 0.68, size * 0.55, size * 0.24
    for ring in range(12, 0, -1):
        rr = sun_r * ring / 12
        d.ellipse(
            [sun_x - rr, sun_y - rr, sun_x + rr, sun_y + rr],
            fill=rgba(0xFFE7A7 if ring > 6 else 0xFFC77D, alpha=int(24 * (13 - ring))),
        )
    # Simple horizon shapes.
    d.rectangle([0, size * 0.79, size, size], fill=rgba(0x071324))
    d.polygon(
        [(0, size * 0.82), (size * 0.32, size * 0.75), (size * 0.68, size * 0.84), (size, size * 0.77), (size, size)],
        fill=rgba(0x0A1830),
    )
    d.arc([-size * 0.2, size * 0.65, size * 1.2, size * 1.6], 195, 345, fill=rgba(0xFFD49A, 130), width=max(2, size // 80))
    # Tiny boat mast and reflection.
    d.line([(size * 0.36, size * 0.76), (size * 0.36, size * 0.60)], fill=rgba(0x091426), width=max(2, size // 70))
    d.polygon([(size * 0.36, size * 0.60), (size * 0.36, size * 0.72), (size * 0.47, size * 0.72)], fill=rgba(0xF7E4C3, 205))
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).ellipse([0, 0, size - 1, size - 1], fill=255)
    img.putalpha(mask)
    return img


def bezier(points, steps=140):
    out = []
    p0, p1, p2, p3 = points
    for i in range(steps + 1):
        t = i / steps
        mt = 1 - t
        out.append(
            (
                mt**3 * p0[0] + 3 * mt**2 * t * p1[0] + 3 * mt * t**2 * p2[0] + t**3 * p3[0],
                mt**3 * p0[1] + 3 * mt**2 * t * p1[1] + 3 * mt * t**2 * p2[1] + t**3 * p3[1],
            )
        )
    return out


def main() -> None:
    out = radial_background()
    draw = ImageDraw.Draw(out, "RGBA")

    # Soft primary spill.
    spill = Image.new("RGBA", (C, C), (0, 0, 0, 0))
    sd = ImageDraw.Draw(spill, "RGBA")
    ellipse(sd, CENTER - R * 0.18, CENTER - R * 0.24, R * 0.62, fill=rgba(PALETTE["primary"], 34))
    ellipse(sd, CENTER + R * 0.24, CENTER + R * 0.15, R * 0.45, fill=rgba(PALETTE["secondary"], 22))
    out = Image.alpha_composite(out, spill.filter(ImageFilter.GaussianBlur(R * 0.11)))

    # Glass boundary.
    boundary = R * OUTER_BOUNDARY
    glass = Image.new("RGBA", (C, C), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glass, "RGBA")
    ellipse(gd, CENTER, CENTER, boundary, fill=rgba(0xFFFFFF, 7))
    ellipse(gd, CENTER, CENTER, boundary, outline=rgba(0xFFFFFF, 58), width=max(2, round(R * 0.0024)))
    ellipse(gd, CENTER, CENTER, boundary * 0.955, outline=rgba(0x9AD6FF, 22), width=max(2, round(R * 0.010)))
    out = Image.alpha_composite(out, glass.filter(ImageFilter.GaussianBlur(R * 0.004)))

    # Ambient aura behind the bars.
    aura = Image.new("RGBA", (C, C), (0, 0, 0, 0))
    ad = ImageDraw.Draw(aura, "RGBA")
    ellipse(ad, CENTER, CENTER, R * 0.725, outline=rgba(blend(PALETTE["primary"], PALETTE["ring"], 0.25), 76),
            width=round(R * 0.20))
    for angle_deg in range(0, 360, 4):
        a = math.radians(angle_deg)
        c = color_at(a)
        rr = R * 0.78
        x1, y1 = CENTER + math.cos(a) * rr, CENTER + math.sin(a) * rr
        ellipse(ad, x1, y1, R * 0.03, fill=rgba(c, 70))
    out = Image.alpha_composite(out, aura.filter(ImageFilter.GaussianBlur(R * 0.05)))

    # Spectrum bars.
    random.seed(42)
    count = 60
    phase = 0.7
    bars_glow = Image.new("RGBA", (C, C), (0, 0, 0, 0))
    bars = Image.new("RGBA", (C, C), (0, 0, 0, 0))
    bgd = ImageDraw.Draw(bars_glow, "RGBA")
    bd = ImageDraw.Draw(bars, "RGBA")
    bars_clip = Image.new("L", (C, C), 0)
    ImageDraw.Draw(bars_clip).ellipse(
        [CENTER - R * 0.862, CENTER - R * 0.862, CENTER + R * 0.862, CENTER + R * 0.862], fill=255
    )
    for i in range(count):
        theta = i / count
        angle = theta * 2 * math.pi + phase * 0.12
        dna = random.random()
        coherence = 0.5 + 0.29 * math.sin(theta * 2 * math.pi * 3 + 1.4) + 0.19 * math.sin(theta * 2 * math.pi * 7 + 2.2)
        pattern = 0.5 + 0.30 * math.sin(theta * 2 * math.pi * 2 - 0.45 + phase) + 0.20 * math.sin(
            theta * 2 * math.pi * 3 + 0.65
        )
        shape = max(0.0, min(1.0, 0.50 * pattern + 0.31 * coherence + 0.19 * dna))
        sculpted = (0.08 + 0.92 * shape) ** 1.5
        beam = math.exp(-(((math.radians(i * 360 / count) - math.radians(238)) / 0.34) ** 2))
        length = 0.014 + (0.224 - 0.014) * sculpted + 0.03 * beam
        start_r = R * (SPECTRUM_START + (random.random() - 0.5) * 0.004)
        end_r = R * min(SPECTRUM_END, SPECTRUM_START + length)
        x1, y1 = CENTER + math.cos(angle) * start_r, CENTER + math.sin(angle) * start_r
        x2, y2 = CENTER + math.cos(angle) * end_r, CENTER + math.sin(angle) * end_r
        base = color_at(angle)
        color = blend(base, PALETTE["highlight"], min(0.36, 0.10 + 0.28 * (0.35 + 0.65 * beam)))
        width = R * BAR_WIDTH * (0.90 + 0.15 * beam)
        bgd.line([(x1, y1), (x2, y2)], fill=rgba(color, 96), width=round(width * 1.8))
        bd.line([(x1, y1), (x2, y2)], fill=rgba(blend(color, 0xFFFFFF, 0.07), 236), width=round(width))
        if beam > 0.55:
            bd.line([(x1, y1), (x2, y2)], fill=rgba(blend(color, 0xFFFFFF, 0.34), 100), width=max(1, round(width * 0.26)))
    bars_glow = bars_glow.filter(ImageFilter.GaussianBlur(R * 0.0075))
    bars_glow.putalpha(Image.composite(bars_glow.getchannel("A"), Image.new("L", (C, C), 0), bars_clip))
    bars.putalpha(Image.composite(bars.getchannel("A"), Image.new("L", (C, C), 0), bars_clip))
    out = Image.alpha_composite(out, bars_glow)
    out = Image.alpha_composite(out, bars)
    draw = ImageDraw.Draw(out, "RGBA")

    # Platter.
    platter_r = R * PLATTER
    platter = Image.new("RGBA", (C, C), (0, 0, 0, 0))
    pd = ImageDraw.Draw(platter, "RGBA")
    ellipse(pd, CENTER, CENTER + R * 0.01, platter_r * 1.01, fill=rgba(0x000000, 150))
    out = Image.alpha_composite(out, platter.filter(ImageFilter.GaussianBlur(R * 0.018)))
    for step in range(24, 0, -1):
        t = step / 24
        ellipse(
            ImageDraw.Draw(out, "RGBA"),
            CENTER,
            CENTER,
            platter_r * t,
            fill=None,
        )
    # Radial-ish platter fill with several nested discs.
    for frac, color in [
        (1.0, blend(PALETTE["background"], PALETTE["primary"], 0.26)),
        (0.95, blend(PALETTE["background_deep"], PALETTE["primary"], 0.30)),
        (0.80, blend(PALETTE["background"], PALETTE["primary"], 0.20)),
    ]:
        ellipse(draw, CENTER, CENTER, platter_r * frac, fill=rgba(color, 255))

    # Metallic platter edge with gradient-ish segments.
    for i in range(180):
        a0 = 2 * math.pi * i / 180
        a1 = a0 + 2 * math.pi / 180 * 1.4
        shade = 0.5 + 0.5 * math.cos(a0 - 0.72)
        metal = blend(0x12141D, blend(0xDDD9D2, PALETTE["primary"], 0.12), shade)
        draw.arc(
            [CENTER - platter_r, CENTER - platter_r, CENTER + platter_r, CENTER + platter_r],
            math.degrees(a0),
            math.degrees(a1),
            fill=rgba(metal, 255),
            width=max(2, round(R * 0.010)),
        )

    aura_ring = Image.new("RGBA", (C, C), (0, 0, 0, 0))
    ard = ImageDraw.Draw(aura_ring, "RGBA")
    ellipse(ard, CENTER, CENTER, platter_r * 0.972, outline=rgba(blend(PALETTE["primary"], PALETTE["ring"], 0.26), 80),
            width=round(R * 0.035))
    out = Image.alpha_composite(out, aura_ring.filter(ImageFilter.GaussianBlur(R * 0.012)))
    draw = ImageDraw.Draw(out, "RGBA")
    ellipse(draw, CENTER, CENTER, platter_r * 0.943, outline=rgba(PALETTE["highlight"], 70), width=max(2, round(R * 0.003)))

    # Vinyl.
    vinyl_r = R * VINYL
    vinyl = Image.new("RGBA", (C, C), (0, 0, 0, 0))
    vd = ImageDraw.Draw(vinyl, "RGBA")
    ellipse(vd, CENTER, CENTER, vinyl_r, fill=rgba(0x0B0B10, 255))
    for ring in range(42):
        t = ring / 41
        rr = vinyl_r * (0.50 + 0.47 * math.sqrt(t))
        variation = 0.5 + 0.5 * math.sin(ring * 1.73 + 0.4)
        vd.ellipse(
            [CENTER - rr, CENTER - rr, CENTER + rr, CENTER + rr],
            outline=rgba(blend(0xD8D8E2, PALETTE["primary"], 0.12), int(20 + 30 * variation)),
            width=max(1, round(R * (0.001 + 0.0007 * variation))),
        )
        if ring % 7 == 0:
            rr += R * 0.0018
            vd.ellipse(
                [CENTER - rr, CENTER - rr, CENTER + rr, CENTER + rr],
                outline=rgba(0x000000, 85),
                width=max(1, round(R * 0.0012)),
            )
    # Vinyl sheen.
    sheen = Image.new("RGBA", (C, C), (0, 0, 0, 0))
    shd = ImageDraw.Draw(sheen, "RGBA")
    shd.arc(
        [CENTER - vinyl_r * 0.82, CENTER - vinyl_r * 0.82, CENTER + vinyl_r * 0.82, CENTER + vinyl_r * 0.82],
        -164,
        -116,
        fill=rgba(0xFFFFFF, 20),
        width=round(R * 0.052),
    )
    shd.arc(
        [CENTER - vinyl_r * 0.9, CENTER - vinyl_r * 0.9, CENTER + vinyl_r * 0.9, CENTER + vinyl_r * 0.9],
        18,
        50,
        fill=rgba(0xFFFFFF, 16),
        width=round(R * 0.03),
    )
    out = Image.alpha_composite(out, vinyl)
    out = Image.alpha_composite(out, sheen.filter(ImageFilter.GaussianBlur(R * 0.006)))
    draw = ImageDraw.Draw(out, "RGBA")

    # Label artwork and collar.
    label_r = R * LABEL_RING
    art_r = R * ART
    art = draw_artwork().rotate(-11, resample=Image.BICUBIC, expand=False)
    art_mask = Image.new("L", art.size, 0)
    ImageDraw.Draw(art_mask).ellipse([0, 0, art.size[0] - 1, art.size[1] - 1], fill=255)
    art.putalpha(Image.composite(art.getchannel("A"), Image.new("L", art.size, 0), art_mask))
    out.alpha_composite(art, (round(CENTER - art.width / 2), round(CENTER - art.height / 2)))
    draw = ImageDraw.Draw(out, "RGBA")
    for i in range(180):
        a0 = 2 * math.pi * i / 180
        a1 = a0 + 2 * math.pi / 180 * 1.5
        shade = 0.5 + 0.5 * math.cos(a0 - 0.72)
        metal = blend(0x12141D, blend(0xDDD9D2, PALETTE["primary"], 0.12), shade)
        draw.arc(
            [CENTER - label_r, CENTER - label_r, CENTER + label_r, CENTER + label_r],
            math.degrees(a0),
            math.degrees(a1),
            fill=rgba(metal, 255),
            width=max(2, round(label_r - art_r)),
        )
    ellipse(draw, CENTER, CENTER, label_r * 0.997, outline=rgba(PALETTE["highlight"], 115), width=max(1, round(R * 0.0026)))
    ellipse(draw, CENTER, CENTER, art_r, outline=rgba(PALETTE["background_deep"], 200), width=max(2, round(R * 0.0032)))
    ellipse(draw, CENTER, CENTER, R * 0.0105, fill=rgba(0x07070B))
    ellipse(draw, CENTER - R * 0.0025, CENTER - R * 0.003, R * 0.0028, fill=rgba(0xFFFFFF, 170))

    # Outer ring.
    ring_r = R * RING
    ring_layer = Image.new("RGBA", (C, C), (0, 0, 0, 0))
    rd = ImageDraw.Draw(ring_layer, "RGBA")
    for i in range(240):
        a0 = 2 * math.pi * i / 240
        a1 = a0 + 2 * math.pi / 240 * 1.6
        c = blend(color_at(a0), PALETTE["ring"], 0.56)
        rd.arc([CENTER - ring_r, CENTER - ring_r, CENTER + ring_r, CENTER + ring_r],
               math.degrees(a0), math.degrees(a1), fill=rgba(c, 255), width=max(2, round(R * RING_STROKE)))
    glow = ring_layer.filter(ImageFilter.GaussianBlur(R * 0.016))
    glow.putalpha(glow.getchannel("A").point(lambda v: int(v * 0.36)))
    out = Image.alpha_composite(out, glow)
    out = Image.alpha_composite(out, ring_layer)
    draw = ImageDraw.Draw(out, "RGBA")

    # Tonearm.
    pivot = (CENTER + R * 0.315, CENTER - R * 0.255)
    elbow_b = (CENTER + R * 0.255, CENTER + R * 0.070)
    head = (CENTER + R * 0.108, CENTER + R * 0.262)
    end = (CENTER + R * 0.088, CENTER + R * 0.300)
    arm = bezier([
        pivot,
        (CENTER + R * 0.283, CENTER - R * 0.125),
        (elbow_b[0] + R * 0.035, elbow_b[1]),
        elbow_b,
    ]) + bezier([
        elbow_b,
        (elbow_b[0] - R * 0.035, elbow_b[1] + R * 0.072),
        (head[0] - R * 0.015, head[1] - R * 0.028),
        end,
    ])
    arm_layer = Image.new("RGBA", (C, C), (0, 0, 0, 0))
    ad = ImageDraw.Draw(arm_layer, "RGBA")
    ad.line([(x + R * 0.006, y + R * 0.008) for x, y in arm], fill=rgba(0x000000, 150), width=round(R * 0.023), joint="curve")
    out = Image.alpha_composite(out, arm_layer.filter(ImageFilter.GaussianBlur(R * 0.009)))
    draw = ImageDraw.Draw(out, "RGBA")
    draw.line(arm, fill=rgba(0x11121A), width=round(R * 0.026), joint="curve")
    draw.line(arm, fill=rgba(0x8D8B99), width=round(R * 0.018), joint="curve")
    draw.line([(x - R * 0.002, y - R * 0.003) for x, y in arm], fill=rgba(0xFFFFFF, 125), width=round(R * 0.0045), joint="curve")

    def metal_circle(x, y, radius, inner=None):
        for t in range(12, 0, -1):
            rr = radius * t / 12
            shade = 0.25 + 0.55 * (1 - t / 12)
            ellipse(draw, x, y, rr, fill=rgba(blend(0x34333F, 0xEDE8DD, shade), 255))
        if inner:
            ellipse(draw, x, y, inner, fill=rgba(0x111118, 255))
            ellipse(draw, x - radius * 0.12, y - radius * 0.12, inner * 0.3, fill=rgba(0xFFFFFF, 165))

    metal_circle(pivot[0], pivot[1], R * 0.052, R * 0.030)
    ellipse(draw, pivot[0], pivot[1], R * 0.052, outline=rgba(0x0C0C12), width=max(2, round(R * 0.006)))
    weight = (pivot[0] + R * 0.035, pivot[1] - R * 0.028)
    metal_circle(weight[0], weight[1], R * 0.038)
    ellipse(draw, weight[0], weight[1], R * 0.031, outline=rgba(0x161620), width=max(2, round(R * 0.004)))

    angle_deg = math.degrees(math.atan2(end[1] - head[1], end[0] - head[0]))
    head_surface = Image.new("RGBA", (C, C), (0, 0, 0, 0))
    hd = ImageDraw.Draw(head_surface, "RGBA")
    hw, hh = R * 0.098, R * 0.038
    hd.rounded_rectangle(
        [end[0] - R * 0.070, end[1] - hh / 2, end[0] + R * 0.028, end[1] + hh / 2],
        radius=R * 0.014,
        fill=rgba(0xB7B1AA),
        outline=rgba(PALETTE["background_deep"], 200),
        width=max(2, round(R * 0.0035)),
    )
    hd.line([(end[0] - R * 0.055, end[1] - R * 0.010), (end[0] + R * 0.010, end[1] - R * 0.010)], fill=rgba(0xFFFFFF, 130), width=max(1, round(R * 0.003)))
    head_surface = head_surface.rotate(-angle_deg, resample=Image.BICUBIC, center=end)
    out = Image.alpha_composite(out, head_surface)
    draw = ImageDraw.Draw(out, "RGBA")
    draw.ellipse([end[0] - R * 0.070, end[1] - R * 0.0055, end[0] - R * 0.059, end[1] + R * 0.0055], fill=rgba(0x1B1A22))
    draw.ellipse([end[0] - R * 0.012, end[1] - R * 0.0045, end[0] - R * 0.003, end[1] + R * 0.0045], fill=rgba(0x1B1A22))
    draw.line([(end[0] + R * 0.028, end[1] + R * 0.004), (end[0] + R * 0.040, end[1] + R * 0.022)], fill=rgba(0xEAE6DF), width=max(2, round(R * 0.004)))
    ellipse(draw, end[0] + R * 0.040, end[1] + R * 0.022, R * 0.0045, fill=rgba(0xB5B3C4))

    # Deck screws and ticks.
    for idx, angle_deg in enumerate((-128, 162, 47)):
        a = math.radians(angle_deg)
        rr = R * (0.500 if idx == 0 else 0.505)
        x, y = CENTER + rr * math.cos(a), CENTER + rr * math.sin(a)
        metal_circle(x, y, R * 0.0145)
        slot_angle = a + 0.65
        draw.line(
            [(x - R * 0.006 * math.cos(slot_angle), y - R * 0.006 * math.sin(slot_angle)),
             (x + R * 0.006 * math.cos(slot_angle), y + R * 0.006 * math.sin(slot_angle))],
            fill=rgba(0x262630), width=max(1, round(R * 0.0025)),
        )
    for idx in range(4):
        a = math.radians(54 + idx * 6)
        r0 = R * 0.462
        r1 = R * (0.486 if idx % 2 == 0 else 0.478)
        draw.line(
            [(CENTER + r0 * math.cos(a), CENTER + r0 * math.sin(a)),
             (CENTER + r1 * math.cos(a), CENTER + r1 * math.sin(a))],
            fill=rgba(PALETTE["highlight"], 85), width=max(2, round(R * 0.0035)),
        )

    # Lower information scrim (same idea as the Canvas renderer).
    scrim = Image.new("RGBA", (C, C), (0, 0, 0, 0))
    sd = ImageDraw.Draw(scrim, "RGBA")
    ellipse(sd, CENTER, CENTER + R * 0.22, R * 0.255, fill=rgba(PALETTE["background_deep"], 130))
    scrim = scrim.filter(ImageFilter.GaussianBlur(R * 0.06))
    vinyl_clip = Image.new("L", (C, C), 0)
    ImageDraw.Draw(vinyl_clip).ellipse([CENTER - vinyl_r, CENTER - vinyl_r, CENTER + vinyl_r, CENTER + vinyl_r], fill=255)
    scrim.putalpha(Image.composite(scrim.getchannel("A"), Image.new("L", (C, C), 0), vinyl_clip))
    out = Image.alpha_composite(out, scrim)
    draw = ImageDraw.Draw(out, "RGBA")

    # Native-style text and controls overlay.
    title_font = font("seguisb.ttf", 31)
    artist_font = font("segoeui.ttf", 20)
    title = "Midnight Drive"
    artist = "F R M U S I C"
    tb = draw.textbbox((0, 0), title, font=title_font)
    draw.text(((C - (tb[2] - tb[0])) / 2, C * 0.594 + tb[1]), title, font=title_font, fill=rgba(PALETTE["text"]))
    ab = draw.textbbox((0, 0), artist, font=artist_font)
    draw.text(((C - (ab[2] - ab[0])) / 2, C * 0.636 + ab[1]), artist, font=artist_font,
              fill=rgba(blend(PALETTE["text"], PALETTE["background"], 0.22)))

    touch = C * 0.120
    visual = touch * 0.84
    gap = C * 0.005
    center_y = C * 0.666 + touch / 2
    centers = [C / 2 - (touch + gap), C / 2, C / 2 + (touch + gap)]
    skip_bg = blend(PALETTE["background_deep"], PALETTE["background"], 0.40)
    skip_outline = blend(PALETTE["background"], PALETTE["highlight"], 0.34)
    for x, kind in zip(centers, ("prev", "play", "next")):
        if kind == "play":
            ellipse(draw, x, center_y, visual / 2, fill=rgba(PALETTE["control"]))
            ellipse(draw, x, center_y, visual / 2, outline=rgba(blend(PALETTE["control"], 0xFFFFFF, 0.35)), width=max(2, round(R * 0.003)))
            icon = rgba(PALETTE["background_deep"])
            bar_w, bar_h = visual * 0.095, visual * 0.28
            for dx in (-visual * 0.095, visual * 0.095):
                draw.rounded_rectangle(
                    [x + dx - bar_w / 2, center_y - bar_h / 2, x + dx + bar_w / 2, center_y + bar_h / 2],
                    radius=bar_w / 2, fill=icon
                )
        else:
            ellipse(draw, x, center_y, visual / 2, fill=rgba(skip_bg))
            ellipse(draw, x, center_y, visual / 2, outline=rgba(skip_outline), width=max(2, round(R * 0.003)))
            sign = -1 if kind == "prev" else 1
            tri = visual * 0.14
            if kind == "prev":
                tx = x + visual * 0.02
                draw.polygon([(tx + tri, center_y - tri), (tx + tri, center_y + tri), (tx - tri * 0.25, center_y)], fill=rgba(PALETTE["text"]))
                draw.rounded_rectangle([tx - tri * 0.92, center_y - tri, tx - tri * 0.52, center_y + tri], radius=tri * 0.2, fill=rgba(PALETTE["text"]))
            else:
                tx = x - visual * 0.02
                draw.polygon([(tx - tri, center_y - tri), (tx - tri, center_y + tri), (tx + tri * 0.25, center_y)], fill=rgba(PALETTE["text"]))
                draw.rounded_rectangle([tx + tri * 0.52, center_y - tri, tx + tri * 0.92, center_y + tri], radius=tri * 0.2, fill=rgba(PALETTE["text"]))

    result = out.resize((W, W), Image.Resampling.LANCZOS)
    final_path = Path("docs/widget-preview-signature-vinyl.png")
    final_path.parent.mkdir(parents=True, exist_ok=True)
    result.save(final_path)
    preview_dir = Path("app/src/main/res/drawable-nodpi")
    preview_dir.mkdir(parents=True, exist_ok=True)
    result.resize((512, 512), Image.Resampling.LANCZOS).save(preview_dir / "widget_preview_signature_vinyl.png")
    print(f"Wrote {final_path} and widget preview asset")


if __name__ == "__main__":
    main()
