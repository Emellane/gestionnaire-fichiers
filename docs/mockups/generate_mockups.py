#!/usr/bin/env python3
"""Generate the Gestionnaire 1.7 UI mockup, README screenshots and overview banner.

The mockup is a self-contained HTML/CSS reproduction of the native Android UI:
real colours and dimensions from ``Ui.kt`` / ``Widgets.kt``, icon path data
read from ``app/src/main/res/drawable/ic_*.xml``, and the French copy of the
app with fictional sample data. Chrome / Chromium / Edge (headless) renders
1080x2400 PNG masters, then Pillow exports responsive WebP variants
(360/540/720/1080 px) for the website and README, plus a 1200x630 JPEG
overview banner. No device or emulator is used, so the images are
representative mockup renders, not device screenshots.
"""
from __future__ import annotations

import argparse
import base64
import html
import os
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path

SCRIPT_DIR = Path(__file__).resolve().parent
REPO_ROOT = SCRIPT_DIR.parents[1]
SCREENSHOT_DIR = REPO_ROOT / "docs" / "screenshots"
MOCKUP_OUTPUT = SCRIPT_DIR / "gestionnaire-mockup.html"
DRAWABLE_DIR = REPO_ROOT / "app" / "src" / "main" / "res" / "drawable"
VERSION = "1.7"
WEBP_WIDTHS = (360, 540, 720, 1080)
WEBP_QUALITY = 80
OVERVIEW_JPEG_QUALITY = 85

ANDROID_NS = "{http://schemas.android.com/apk/res/android}"


# ---------------------------------------------------------------------------
# Icons: real vector drawables from the Android app
# ---------------------------------------------------------------------------
def _tag(el: ET.Element) -> str:
    return el.tag.split("}")[-1]


def _fmt(value: float) -> str:
    text = f"{value:.4f}".rstrip("0").rstrip(".")
    return text if text not in ("-0", "") else "0"


def _vector_children(el: ET.Element) -> str:
    out: list[str] = []
    for child in el:
        name = _tag(child)
        if name == "path":
            d = child.attrib.get(ANDROID_NS + "pathData", "").strip()
            if not d:
                continue
            fill = child.attrib.get(ANDROID_NS + "fillColor", "#FFFFFFFF").strip()
            if fill.upper() in ("#FFFFFFFF", "#FFF", "#FFFFFF"):
                fill = "currentColor"
            out.append(f'<path fill="{fill}" d="{d}"/>')
        elif name == "group":
            transforms: list[str] = []
            tx = float(child.attrib.get(ANDROID_NS + "translateX", 0))
            ty = float(child.attrib.get(ANDROID_NS + "translateY", 0))
            sx = float(child.attrib.get(ANDROID_NS + "scaleX", 1))
            sy = float(child.attrib.get(ANDROID_NS + "scaleY", 1))
            rot = float(child.attrib.get(ANDROID_NS + "rotation", 0))
            px = float(child.attrib.get(ANDROID_NS + "pivotX", 0))
            py = float(child.attrib.get(ANDROID_NS + "pivotY", 0))
            if tx or ty or px or py:
                transforms.append(f"translate({_fmt(tx + px)} {_fmt(ty + py)})")
            if rot:
                transforms.append(f"rotate({_fmt(rot)})")
            if sx != 1 or sy != 1:
                transforms.append(f"scale({_fmt(sx)} {_fmt(sy)})")
            if px or py:
                transforms.append(f"translate({_fmt(-px)} {_fmt(-py)})")
            inner = _vector_children(child)
            if transforms:
                out.append(f'<g transform="{" ".join(transforms)}">{inner}</g>')
            else:
                out.append(inner)
    return "".join(out)


def _load_drawables() -> dict[str, tuple[str, str, str]]:
    drawables: dict[str, tuple[str, str, str]] = {}
    if not DRAWABLE_DIR.is_dir():
        return drawables
    for path in sorted(DRAWABLE_DIR.glob("ic_*.xml")):
        try:
            root = ET.parse(path).getroot()
        except ET.ParseError:
            continue
        if _tag(root) != "vector":
            continue
        vw = root.attrib.get(ANDROID_NS + "viewportWidth", "24")
        vh = root.attrib.get(ANDROID_NS + "viewportHeight", "24")
        drawables[path.stem[3:]] = (vw, vh, _vector_children(root))
    return drawables


DRAWABLES = _load_drawables()


def ic(name: str, size: int = 22, cls: str = "", color: str | None = None, style: str = "") -> str:
    """Inline SVG built from the app's real vector drawable (currentColor tint)."""
    if name not in DRAWABLES:
        raise KeyError(f"Unknown drawable ic_{name}.xml")
    vw, vh, inner = DRAWABLES[name]
    classes = "ic" + (f" {cls}" if cls else "")
    extra = style
    if color:
        extra = f"color:var(--{color});" + extra
    style_attr = f' style="{extra}"' if extra else ""
    return (
        f'<svg class="{classes}" width="{size}" height="{size}" viewBox="0 0 {vw} {vh}" '
        f'fill="currentColor" aria-hidden="true"{style_attr}>{inner}</svg>'
    )


def launcher_logo(size: int) -> str:
    """Adaptive launcher foreground (champagne folder on the app icon)."""
    if "launcher_foreground" not in DRAWABLES:
        return ic("folder", size, color="accent")
    vw, vh, inner = DRAWABLES["launcher_foreground"]
    return (
        f'<svg class="ic" width="{size}" height="{size}" viewBox="0 0 {vw} {vh}" '
        f'aria-hidden="true">{inner}</svg>'
    )


# ---------------------------------------------------------------------------
# Palette ("Graphite doux", exact values from Ui.kt)
# ---------------------------------------------------------------------------
COLORS: dict[str, str] = {
    "bg": "#1A1C22",
    "surface": "#262A33",
    "surface-high": "#30343F",
    "stroke": "#424755",
    "stroke-soft": "#343946",
    "text": "#F4F0E8",
    "text2": "#B7B5AE",
    "text3": "#8B8C92",
    "accent": "#E0C08A",
    "accent-strong": "#B8935C",
    "accent-soft": "#3B3325",
    "on-accent": "#1E1B16",
    "ice": "#BEC9DD",
    "green": "#8FC9AA",
    "amber": "#DDB07A",
    "red": "#E98D8D",
    "purple": "#BCA9E8",
    "cyan": "#8CC1DA",
    "pink": "#E3A5BB",
    "orange": "#E5A682",
}


def _rgb_hex(hex_color: str) -> str:
    h = hex_color.lstrip("#")
    return f"{int(h[0:2], 16)},{int(h[2:4], 16)},{int(h[4:6], 16)}"


def _root_vars() -> str:
    lines = []
    for key, value in COLORS.items():
        lines.append(f"--{key}:{value};--{key}-rgb:{_rgb_hex(value)};")
    return ":root{" + "".join(lines)


def rgba(color: str, alpha: float) -> str:
    return f"rgba(var(--{color}-rgb),{alpha})"


# Category metadata mirroring Ui.kt
CATEGORY_COLOR = {
    "images": "green",
    "videos": "purple",
    "audio": "pink",
    "documents": "accent",
    "downloads": "cyan",
    "apk": "orange",
    "archives": "ice",
    "other": "text2",
}
CATEGORY_ICON = {
    "images": "image",
    "videos": "video",
    "audio": "audio",
    "documents": "document",
    "downloads": "download",
    "apk": "apk",
    "archives": "archive",
    "other": "file",
}
CATEGORY_LABEL = {
    "images": "Images",
    "videos": "Vidéos",
    "audio": "Audio",
    "documents": "Documents",
    "apk": "Applications",
    "archives": "Archives",
    "other": "Autres",
}


# ---------------------------------------------------------------------------
# French formatters mirroring Formatters.kt / EntryTexts.kt
# ---------------------------------------------------------------------------
UNITS = ["Ko", "Mo", "Go", "To"]
MONTHS = ["janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.", "déc."]
KO = 1024
MO = 1024 ** 2
GO = 1024 ** 3


def kb(value: float) -> int:
    return int(round(value * KO))


def mb(value: float) -> int:
    return int(round(value * MO))


def gb(value: float) -> int:
    return int(round(value * GO))


def format_size(n: int) -> str:
    if n < 0:
        return "0 o"
    if n < 1024:
        return f"{n} o"
    value = n / 1024.0
    unit = 0
    while value >= 1024.0 and unit < len(UNITS) - 1:
        value /= 1024.0
        unit += 1
    if value >= 100.0:
        text = str(int(value + 0.5))
    else:
        tenths = int(value * 10.0 + 0.5)
        whole, frac = divmod(tenths, 10)
        text = str(whole) if frac == 0 else f"{whole},{frac}"
    return f"{text} {UNITS[unit]}"


def format_count(n: int) -> str:
    return f"{n:,}".replace(",", "\u202f")


def percent(part: int, total: int) -> int:
    if total <= 0:
        return 0
    return max(0, min(100, int(part * 100.0 / total + 0.5)))


def fmt_datetime(day: int, month: int, year: int, hour: int, minute: int) -> str:
    return f"{day} {MONTHS[month - 1]} {year} à {hour:02d}:{minute:02d}"


def fmt_date(day: int, month: int, year: int) -> str:
    return f"{day} {MONTHS[month - 1]} {year}"


def esc(text: str) -> str:
    return html.escape(text, quote=True)


# ---------------------------------------------------------------------------
# Base CSS
# ---------------------------------------------------------------------------
BASE_CSS = (
    _root_vars()
    + """
--sans:"Roboto","Segoe UI Variable Text","Segoe UI",system-ui,-apple-system,sans-serif;
--mono:"Roboto Mono","Cascadia Mono","Segoe UI Mono",Consolas,monospace;
}
"""
    + """
*{box-sizing:border-box}
html,body{margin:0;padding:0}
body{font-family:var(--sans);color:var(--text);background:#111216;-webkit-font-smoothing:antialiased;text-rendering:optimizeLegibility}
.ic{display:block;flex:none;overflow:visible}
.bold{font-weight:700}
.c-text{color:var(--text)} .c-text2{color:var(--text2)} .c-text3{color:var(--text3)}
.c-accent{color:var(--accent)} .c-green{color:var(--green)} .c-amber{color:var(--amber)}
.c-red{color:var(--red)} .c-purple{color:var(--purple)} .c-cyan{color:var(--cyan)}
.mono{font-family:var(--mono)}
.t{display:block;min-width:0}
.ellipsis{white-space:nowrap;overflow:hidden;text-overflow:ellipsis;min-width:0}
.grow{flex:1 1 0%;min-width:0}
.row{display:flex;min-width:0}
.center{align-items:center}
.tilebox{display:flex;align-items:center;justify-content:center;flex:none}

/* Phone shell */
.phone{position:relative;display:flex;flex-direction:column;width:360px;height:800px;background:var(--bg);color:var(--text);overflow:hidden;font-family:var(--sans);font-size:14px;line-height:20px}
.statusbar{flex:none;height:26px;display:flex;align-items:center;justify-content:space-between;padding:2px 16px 0 20px;font-size:12.5px;line-height:16px;font-weight:600;letter-spacing:.1px;color:var(--text)}
.sicons{display:flex;align-items:center;gap:5px;opacity:.92}
.topbar{flex:none;display:flex;align-items:center;min-height:64px;padding:10px 8px 6px 20px}
.topbar.with-back{padding-left:6px}
.iconbtn{width:44px;height:44px;border-radius:22px;display:flex;align-items:center;justify-content:center;flex:none;color:var(--text)}
.title-col{flex:1 1 0%;min-width:0;padding-left:2px;display:flex;flex-direction:column;justify-content:center}
.screen-title{font-size:24px;line-height:29px;font-weight:700;letter-spacing:-.25px;color:var(--text)}
.with-back .screen-title{font-size:21px;line-height:26px;letter-spacing:-.15px}
.screen-sub{padding-top:3px;font-size:12.5px;line-height:16px;color:var(--text2)}
.text-action{display:flex;align-items:center;justify-content:center;min-height:48px;padding:8px 12px;font-size:13.5px;line-height:18px;font-weight:700;color:var(--accent);white-space:nowrap;flex:none}
.content{position:relative;flex:1 1 0%;min-height:0;overflow:hidden}
.page{position:absolute;left:0;right:0;top:0;display:flex;flex-direction:column;min-width:0}
.scrollpage{position:absolute;left:0;right:0;top:0;display:flex;flex-direction:column;min-width:0;padding:4px 16px 24px}

/* Section headers */
.sec-head{flex:none;padding:18px 4px 8px;font-size:13px;line-height:17px;font-weight:700;letter-spacing:.06em;color:var(--text2)}
.sec-row{flex:none;display:flex;align-items:center;min-height:56px;padding:8px 4px 0}
.sec-row .lbl{flex:1 1 0%;min-width:0;font-size:13px;line-height:17px;font-weight:700;letter-spacing:.06em;color:var(--text2)}
.row-action{display:flex;align-items:center;min-height:48px;padding:8px 12px;font-size:13.5px;line-height:18px;font-weight:700;color:var(--accent);white-space:nowrap;flex:none}

/* Home: recents, categories */
.hscroll{display:flex;gap:10px;flex:none;overflow:hidden;min-width:0}
.rcard{flex:none;width:136px;display:flex;flex-direction:column;padding:12px;border-radius:16px;background:var(--surface);box-shadow:inset 0 0 0 1px var(--stroke-soft)}
.rcard .name{margin-top:10px;font-size:13px;line-height:17.5px;color:var(--text);display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden;overflow-wrap:anywhere}
.rcard .size{margin-top:4px;font-size:11.5px;line-height:15px;color:var(--text2);white-space:nowrap}
.cat{flex:none;width:104px;display:flex;flex-direction:column;align-items:center;padding:12px 6px 10px;border-radius:16px;background:var(--surface);box-shadow:inset 0 0 0 1px var(--stroke-soft)}
.cat .box{width:46px;height:46px;border-radius:14px;display:flex;align-items:center;justify-content:center;flex:none}
.cat .label{margin-top:8px;font-size:11.5px;line-height:15px;color:var(--text);white-space:nowrap;max-width:100%;overflow:hidden;text-overflow:ellipsis}
.cat .count{margin-top:3px;font-size:11px;line-height:14px;white-space:nowrap}

/* Volume cards */
.vcard{flex:none;display:flex;flex-direction:column;padding:14px;margin-bottom:10px;border-radius:16px;background:var(--surface);box-shadow:inset 0 0 0 1px var(--stroke-soft)}
.vhead{display:flex;align-items:center;min-width:0}
.vcol{flex:1 1 0%;min-width:0;margin-left:12px;display:flex;flex-direction:column}
.vtitle{font-size:15px;line-height:20px;font-weight:700;color:var(--text);white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.vsub{margin-top:3px;font-size:12.5px;line-height:17px;color:var(--text2);white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.gauge{height:8px;border-radius:4px;overflow:hidden;flex:none}
.gauge i{display:block;height:100%;border-radius:4px}
.g6{height:6px;border-radius:3px}
.g6 i{border-radius:3px}
.vfoot{display:flex;justify-content:space-between;gap:8px;margin-top:6px;font-size:12px;line-height:16px;color:var(--text2)}

/* Info rows */
.info-row{flex:none;display:flex;align-items:center;padding:11px 12px;margin-bottom:8px;border-radius:14px;background:var(--surface);box-shadow:inset 0 0 0 1px var(--stroke-soft);min-width:0}
.info-col{flex:1 1 0%;min-width:0;margin-left:12px;display:flex;flex-direction:column}
.info-title{font-size:15px;line-height:20px;color:var(--text);overflow:hidden;display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical}
.info-sub{margin-top:2px;font-size:12.5px;line-height:17px;color:var(--text2);overflow:hidden;display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical}
.note{margin:0 2px;padding:10px 6px 4px;font-size:12.5px;line-height:18.5px;color:var(--text3)}

/* Bottom navigation and bars */
.divider{height:1px;background:var(--stroke-soft);flex:none}
.bottomnav{flex:none;display:flex;flex-direction:column}
.navrow{display:flex;padding:4px 0}
.navitem{flex:1 1 0%;min-width:0;display:flex;flex-direction:column;align-items:center;padding:8px 0;color:var(--text2)}
.navitem.on{color:var(--accent)}
.navitem .lbl{margin-top:4px;font-size:11px;line-height:14px;white-space:nowrap}
.navitem.on .lbl{font-weight:700}
.bottombar{flex:none;display:flex;flex-direction:column}
.btnrow{display:flex;align-items:center;gap:10px;padding:8px 12px}
.pill{display:flex;align-items:center;justify-content:center;padding:12px 18px;border-radius:14px;font-size:14.5px;line-height:20px;font-weight:700;white-space:nowrap;text-align:center;flex:none}
.pill.primary{background:var(--accent);color:var(--on-accent)}
.pill.danger{background:rgba(var(--red-rgb),.18);box-shadow:inset 0 0 0 1px rgba(var(--red-rgb),.45);color:var(--red)}
.pill.secondary{background:var(--surface-high);color:var(--text);box-shadow:inset 0 0 0 1px var(--stroke)}
.pill.grow{flex:1 1 0%;min-width:0}
.navspace{flex:none;height:20px;position:relative}
.navspace i{position:absolute;left:50%;bottom:7px;width:108px;height:4px;margin-left:-54px;border-radius:2px;background:rgba(var(--text-rgb),.42)}

/* Browser */
.crumbs{flex:none;display:flex;align-items:center;padding:2px 12px;overflow:hidden;white-space:nowrap}
.crumb{flex:none;display:flex;align-items:center;min-height:48px;padding:6px 10px;border-radius:10px;font-size:13px;line-height:16px;color:var(--text2);background:var(--surface);box-shadow:inset 0 0 0 1px var(--stroke-soft)}
.crumb.cur{color:var(--accent);font-weight:700;background:var(--accent-soft);box-shadow:inset 0 0 0 1px rgba(var(--accent-rgb),.30)}
.crumb-sep{flex:none;display:flex;align-items:center;margin:0 2px;color:var(--text3)}
.listwrap{flex:none;display:flex;flex-direction:column;min-width:0;padding:2px 8px 10px}
.lrow{flex:none;display:flex;align-items:center;padding:8px 10px;min-width:0}
.lcol{flex:1 1 0%;min-width:0;margin-left:12px;display:flex;flex-direction:column}
.ltitle{font-size:15px;line-height:20px;color:var(--text);overflow:hidden;display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow-wrap:anywhere}
.lsub{margin-top:3px;font-size:12.5px;line-height:16px;color:var(--text2);overflow:hidden;display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical}

/* Storage analysis */
.ovcard{flex:none;display:flex;flex-direction:column;padding:16px;border-radius:16px;background:var(--surface);box-shadow:inset 0 0 0 1px var(--stroke-soft)}
.bigstat{font-size:30px;line-height:36px;font-weight:700;letter-spacing:-.4px;color:var(--text)}
.ov-sub{margin-top:4px;font-size:12.5px;line-height:17px;color:var(--text2)}
.ov-count{margin-top:12px;font-size:13px;line-height:18px;color:var(--text)}
.ov-hint{margin-top:4px;font-size:12px;line-height:16px;color:var(--text3)}
.ov-root{margin-top:14px;font-size:12.5px;line-height:17px;color:var(--text2)}
.cardbox{flex:none;display:flex;flex-direction:column;padding:12px 14px;border-radius:16px;background:var(--surface);box-shadow:inset 0 0 0 1px var(--stroke-soft)}
.bdrow{display:flex;align-items:center;padding:9px 0;min-width:0}
.bdcol{flex:1 1 0%;min-width:0;margin-left:10px;display:flex;flex-direction:column}
.bdhead{display:flex;align-items:baseline;justify-content:space-between;gap:8px}
.bdname{font-size:14px;line-height:20px;color:var(--text);white-space:nowrap}
.bdval{font-size:12.5px;line-height:17px;color:var(--text2);white-space:nowrap}
.bdcol .gauge{margin-top:7px}
.lgrow{display:flex;align-items:center;padding:9px 0;min-width:0}
.rank{flex:none;width:22px;display:flex;align-items:center;justify-content:center;font-size:13px;line-height:18px;font-weight:700;color:var(--text3)}
.lgcol{flex:1 1 0%;min-width:0;margin-left:10px;display:flex;flex-direction:column}
.lgname{font-size:14px;line-height:20px;color:var(--text);white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.lgsub{margin-top:2px;font-size:12px;line-height:16px;color:var(--text2);white-space:nowrap;overflow:hidden;text-overflow:ellipsis}

/* Duplicates */
.dupnote{flex:none;padding:10px 18px 8px;font-size:12.5px;line-height:18.5px;color:var(--text2)}
.duplist{flex:none;display:flex;flex-direction:column;min-width:0;padding:0 8px 8px}
.duphead{display:flex;flex-direction:column;padding:16px 10px 6px}
.duphead .t1{font-size:13.5px;line-height:18px;font-weight:700;color:var(--text)}
.duphead .t2{margin-top:3px;font-size:12px;line-height:16px;color:var(--amber)}
.dupitem{display:flex;align-items:center;padding:8px 10px;min-width:0}
.dupitem .tilebox{margin-left:10px}
.dupcol{flex:1 1 0%;min-width:0;margin-left:10px;display:flex;flex-direction:column}
.dupname{font-size:14.5px;line-height:20px;color:var(--text);white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.dupsub{margin-top:2px;font-size:12px;line-height:16px;color:var(--text2);white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.dupsize{flex:none;margin-left:8px;font-size:12.5px;line-height:17px;color:var(--text2);white-space:nowrap}
.dupbar{flex:none;display:flex;flex-direction:column}
.duprow{display:flex;align-items:center;gap:10px;padding:8px 12px 8px 14px}
.duplabel{flex:1 1 0%;min-width:0;font-size:13px;line-height:18px;color:var(--text)}

/* Trash */
.trashsummary{flex:none;padding:8px 18px 6px;font-size:12.5px;line-height:17px;color:var(--text2)}
.trashlist{flex:none;display:flex;flex-direction:column;min-width:0;padding:0 8px 8px}
.trashrow{display:flex;align-items:center;padding:8px 10px;min-width:0}
.tcol{flex:1 1 0%;min-width:0;margin-left:12px;display:flex;flex-direction:column}
.ttitle{font-size:15px;line-height:20px;color:var(--text);display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden;overflow-wrap:anywhere}
.tsub{margin-top:3px;font-size:12px;line-height:16.5px;color:var(--text2);display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden}
"""
)

SINGLE_CSS = """
html,body{width:360px;height:800px;overflow:hidden;background:var(--bg)}
"""


# ---------------------------------------------------------------------------
# Reusable HTML pieces
# ---------------------------------------------------------------------------
def tile_box(icon_name: str, color: str, size: int = 42, isz: int = 22, radius: int = 12) -> str:
    style = (
        f"width:{size}px;height:{size}px;border-radius:{radius}px;color:var(--{color});"
        f"background:{rgba(color, 0.16)};box-shadow:inset 0 0 0 1px {rgba(color, 0.22)};"
    )
    return f'<div class="tilebox" style="{style}">{ic(icon_name, isz)}</div>'


def gauge(fraction: float, color: str, margin_top: int, small: bool = False) -> str:
    width = max(0.5, min(100.0, fraction * 100.0))
    style = (
        f"margin-top:{margin_top}px;background:{rgba(color, 0.16)};"
        + ("height:6px;border-radius:3px;" if small else "")
    )
    return (
        f'<div class="gauge{" g6" if small else ""}" style="{style}">'
        f'<i style="width:{width:.2f}%;background:var(--{color})"></i></div>'
    )


def status_bar() -> str:
    signal = (
        '<svg width="13" height="13" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">'
        '<path d="M2 22h20V2z"/></svg>'
    )
    wifi = (
        '<svg width="15" height="15" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">'
        '<path d="M1 9l2 2c4.97-4.97 13.03-4.97 18 0l2-2C16.93 2.93 7.08 2.93 1 9zm8 8l3 3 3-3a4.237 4.237 0 0 0-6 0zm-4-4l2 2a7.074 7.074 0 0 1 10 0l2-2C15.14 9.14 8.87 9.14 5 13z"/>'
        "</svg>"
    )
    battery = (
        '<svg width="23" height="12" viewBox="0 0 26 12" fill="none" aria-hidden="true">'
        '<rect x=".6" y=".6" width="21.8" height="10.8" rx="3" stroke="currentColor" stroke-opacity=".55" stroke-width="1.2"/>'
        '<rect x="2.4" y="2.4" width="15.5" height="7.2" rx="1.6" fill="currentColor"/>'
        '<path d="M24 4.2v3.6c.8-.3 1.4-1 1.4-1.8S24.8 4.5 24 4.2z" fill="currentColor" fill-opacity=".65"/>'
        "</svg>"
    )
    return f'<div class="statusbar"><span>9:41</span><span class="sicons">{signal}{wifi}{battery}</span></div>'


def iconbtn(icon_name: str, color: str = "text", size: int = 22) -> str:
    return f'<span class="iconbtn" style="color:var(--{color})">{ic(icon_name, size)}</span>'


def text_action(label: str, color: str = "accent") -> str:
    return f'<span class="text-action" style="color:var(--{color})">{esc(label)}</span>'


def topbar(title: str, subtitle: str | None = None, back: bool = False, actions: str = "") -> str:
    left = iconbtn("back") if back else ""
    sub = f'<div class="screen-sub ellipsis">{esc(subtitle)}</div>' if subtitle else ""
    cls = "topbar with-back" if back else "topbar"
    return (
        f'<div class="{cls}">{left}'
        f'<div class="title-col"><div class="screen-title ellipsis">{esc(title)}</div>{sub}</div>'
        f"{actions}</div>"
    )


def section_head(label: str) -> str:
    return f'<div class="sec-head">{esc(label)}</div>'


def section_row(label: str, action: str | None = None) -> str:
    act = f'<span class="row-action">{esc(action)}</span>' if action else ""
    return f'<div class="sec-row"><span class="lbl">{esc(label)}</span>{act}</div>'


def bottom_nav(active: str) -> str:
    items = [
        ("Accueil", "home"),
        ("Favoris", "star_outline"),
        ("Stockage", "storage"),
        ("Corbeille", "trash"),
    ]
    cells = []
    for label, icon_name in items:
        selected = label == active
        if selected and label == "Favoris":
            icon_name = "star"
        cells.append(
            f'<div class="navitem{" on" if selected else ""}">{ic(icon_name, 22)}'
            f'<span class="lbl">{esc(label)}</span></div>'
        )
    return (
        '<div class="bottomnav"><div class="divider"></div>'
        f'<div class="navrow">{"".join(cells)}</div></div>'
    )


def navspace() -> str:
    return '<div class="navspace"><i></i></div>'


def phone(top: str, content: str, below: str = "") -> str:
    return f'<div class="phone">{status_bar()}{top}<div class="content">{content}</div>{below}{navspace()}</div>'


def recent_card(name: str, category: str, size_text: str) -> str:
    color = CATEGORY_COLOR[category]
    return (
        f'<div class="rcard">{tile_box(CATEGORY_ICON[category], color, 40, 21, 12)}'
        f'<div class="name">{esc(name)}</div><div class="size">{esc(size_text)}</div></div>'
    )


def category_tile(label: str, category: str, count: int) -> str:
    color = CATEGORY_COLOR[category]
    return (
        f'<div class="cat"><div class="box" style="color:var(--{color});background:{rgba(color, 0.16)};'
        f'box-shadow:inset 0 0 0 1px {rgba(color, 0.22)}">{ic(CATEGORY_ICON[category], 24)}</div>'
        f'<div class="label">{esc(label)}</div>'
        f'<div class="count" style="color:var(--{color})">{format_count(count)}</div></div>'
    )


def volume_card(label: str, icon_name: str, color: str, used: int, total: int) -> str:
    pct = percent(used, total)
    free = total - used
    fraction = used / total if total > 0 else 0.0
    return (
        '<div class="vcard"><div class="vhead">'
        f'{tile_box(icon_name, color, 42, 22, 12)}'
        f'<div class="vcol"><div class="vtitle">{esc(label)}</div>'
        f'<div class="vsub">{format_size(used)} utilisés sur {format_size(total)}</div></div>'
        f'{ic("chevron_right", 18, color="text3")}</div>'
        f"{gauge(fraction, color, 12)}"
        f'<div class="vfoot"><span>{pct} % utilisés</span><span>{format_size(free)} libres</span></div>'
        "</div>"
    )


def info_row(icon_name: str, title: str, subtitle: str, color: str) -> str:
    return (
        f'<div class="info-row">{tile_box(icon_name, color, 38, 20, 11)}'
        f'<div class="info-col"><div class="info-title">{esc(title)}</div>'
        f'<div class="info-sub">{esc(subtitle)}</div></div>'
        f'{ic("chevron_right", 18, color="text3")}</div>'
    )


def list_row(icon_name: str, color: str, title: str, subtitle: str) -> str:
    return (
        f'<div class="lrow">{tile_box(icon_name, color, 42, 22, 12)}'
        f'<div class="lcol"><div class="ltitle">{esc(title)}</div>'
        f'<div class="lsub">{esc(subtitle)}</div></div></div>'
    )


def largest_row(rank: int, icon_name: str, color: str, name: str, subtitle: str) -> str:
    return (
        f'<div class="lgrow"><div class="rank">{rank}</div>'
        f'{tile_box(icon_name, color, 34, 18, 10)}'
        f'<div class="lgcol"><div class="lgname">{esc(name)}</div>'
        f'<div class="lgsub">{esc(subtitle)}</div></div></div>'
    )


# ---------------------------------------------------------------------------
# Sample data (fictional, French)
# ---------------------------------------------------------------------------
ROOT_LABEL = "Stockage interne"
INTERNAL_TOTAL = gb(128)
INTERNAL_USED = gb(46.2)
SD_TOTAL = gb(64)
SD_USED = gb(9.4)

RECENTS = [
    ("IMG_20261118_142233.jpg", "images", mb(6.8)),
    ("Contrat_location.pdf", "documents", mb(1.2)),
    ("Vidéo_anniversaire_Emma.mp4", "videos", mb(42.6)),
    ("playlist_voiture.m3u", "audio", kb(4.1)),
    ("Budget_2027.xlsx", "documents", kb(38.9)),
]

CATEGORIES = [
    ("Images", "images", 412),
    ("Vidéos", "videos", 38),
    ("Audio", "audio", 156),
    ("Documents", "documents", 214),
    ("Téléchargements", "downloads", 27),
    ("APK", "apk", 12),
    ("Archives", "archives", 9),
]

HOME_SCROLL = 0
BROWSER_SCROLL = 0
STORAGE_SCROLL = 0
ANALYSIS_SCROLL = 0


def screen_home() -> str:
    recents = "".join(recent_card(name, category, format_size(size)) for name, category, size in RECENTS)
    cats = "".join(category_tile(label, key, count) for label, key, count in CATEGORIES)
    body = (
        f'<div class="scrollpage" style="transform:translateY(-{HOME_SCROLL}px)">'
        f'{section_row("Récents", "Tout voir")}'
        f'<div class="hscroll">{recents}</div>'
        f'{section_head("Catégories")}'
        f'<div class="hscroll">{cats}</div>'
        f'{section_row("Stockage", "Détails")}'
        f'{volume_card("Stockage interne", "phone", "accent", INTERNAL_USED, INTERNAL_TOTAL)}'
        f'{volume_card("Carte SD", "sdcard", "cyan", SD_USED, SD_TOTAL)}'
        f'{section_head("Outils")}'
        f'{info_row("pie", "Analyse du stockage", "Répartition par type, plus gros fichiers, doublons", "cyan")}'
        f'{info_row("duplicates", "Fichiers en double", "Repérer les copies identiques pour libérer de l\'espace", "purple")}'
        f'{info_row("settings", "Paramètres", "Tri, affichage, corbeille, à propos", "text2")}'
        "</div>"
    )
    top = topbar("Accueil", "Mes fichiers, en local", actions=iconbtn("search"))
    return phone(top, body, bottom_nav("Accueil"))


BROWSER_ROWS = [
    ("folder", "amber", "Factures", "Dossier · " + fmt_datetime(22, 12, 2026, 18, 40)),
    ("document", "accent", "Contrat_location.pdf", f"{format_size(mb(1.2))} · " + fmt_datetime(21, 12, 2026, 11, 5)),
    ("document", "accent", "CV_Martin_2026.pdf", f"{format_size(kb(248.6))} · " + fmt_datetime(19, 12, 2026, 9, 12)),
    ("document", "accent", "Notes_réunion.txt", f"{format_size(kb(12.4))} · " + fmt_datetime(17, 12, 2026, 16, 48)),
    ("document", "accent", "Remboursement_mutuelle.pdf", f"{format_size(kb(86.2))} · " + fmt_datetime(14, 12, 2026, 10, 21)),
    ("document", "accent", "Budget_2027.xlsx", f"{format_size(kb(38.9))} · " + fmt_datetime(10, 12, 2026, 20, 2)),
    ("document", "accent", "Attestation_assurance.pdf", f"{format_size(kb(112.3))} · " + fmt_datetime(4, 12, 2026, 8, 31)),
    ("document", "accent", "Inventaire_appartement.odt", f"{format_size(kb(54.7))} · " + fmt_datetime(28, 11, 2026, 15, 17)),
    ("document", "accent", "Justificatif_domicile.pdf", f"{format_size(kb(73.8))} · " + fmt_datetime(21, 11, 2026, 9, 44)),
]


def screen_browser() -> str:
    rows = "".join(list_row(icon_name, color, name, sub) for icon_name, color, name, sub in BROWSER_ROWS)
    body = (
        '<div class="page">'
        '<div class="crumbs">'
        f'<div class="crumb">{ROOT_LABEL}</div>'
        f'<span class="crumb-sep">{ic("chevron_right", 14)}</span>'
        '<div class="crumb cur">Documents</div>'
        "</div>"
        f'<div class="listwrap">{rows}</div>'
        "</div>"
    )
    count = len(BROWSER_ROWS)
    top = topbar(
        "Documents",
        f"{format_count(count)} éléments",
        back=True,
        actions=iconbtn("search") + iconbtn("more"),
    )
    bottom = (
        '<div class="bottombar"><div class="divider"></div>'
        '<div class="btnrow"><div class="pill primary grow">Nouveau dossier</div></div></div>'
    )
    return phone(top, body, bottom)


def screen_storage() -> str:
    note = (
        "Les dossiers « Android » et « .thumbnails » ne sont pas inclus dans les catégories ni dans "
        "l'analyse, mais restent accessibles depuis le navigateur de dossiers. Les volumes amovibles "
        "apparaissent lorsqu'ils sont connectés."
    )
    body = (
        f'<div class="scrollpage" style="transform:translateY(-{STORAGE_SCROLL}px)">'
        f'{section_head("Volumes")}'
        f'{volume_card("Stockage interne", "phone", "accent", INTERNAL_USED, INTERNAL_TOTAL)}'
        f'{volume_card("Carte SD", "sdcard", "cyan", SD_USED, SD_TOTAL)}'
        f'{section_head("Analyse")}'
        f'{info_row("pie", "Analyse du stockage", "Répartition par type, plus gros fichiers, doublons", "cyan")}'
        f'<div class="note">{esc(note)}</div>'
        "</div>"
    )
    top = topbar("Stockage", "Volumes et espace disponible", actions=iconbtn("search"))
    return phone(top, body, bottom_nav("Stockage"))


ANALYSIS_BREAKDOWN = [
    ("images", gb(19.6)),
    ("videos", gb(11.4)),
    ("audio", gb(4.2)),
    ("documents", gb(2.1)),
    ("archives", gb(1.3)),
]

ANALYSIS_LARGEST = [
    ("videos", "Mariage_Julie_2026.mp4", gb(1.8), "Movies"),
    ("videos", "Vacances_Lisbonne_4K.mp4", gb(1.2), "DCIM › Camera"),
    ("videos", "Concert_2026_1080p.mp4", mb(684.2), "Download"),
    ("images", "Panorama_Paris.jpg", mb(18.4), "Pictures"),
    ("images", "Soirée_équipe_2026.heic", mb(9.6), "DCIM › Camera"),
]


def screen_analysis() -> str:
    total = sum(size for _, size in ANALYSIS_BREAKDOWN)
    max_size = max(size for _, size in ANALYSIS_BREAKDOWN)
    overview = (
        '<div class="ovcard">'
        f'<div class="bigstat">{format_size(total)}</div>'
        '<div class="ov-sub">Taille des fichiers indexés</div>'
        '<div class="ov-count">1\u202f248 fichiers · 142 dossiers</div>'
        '<div class="ov-hint">Les fichiers cachés sont exclus de l\'analyse.</div>'
        f'<div class="ov-root">{ROOT_LABEL} : {format_size(INTERNAL_USED)} utilisés sur '
        f'{format_size(INTERNAL_TOTAL)} ({percent(INTERNAL_USED, INTERNAL_TOTAL)} %)</div>'
        f"{gauge(INTERNAL_USED / INTERNAL_TOTAL, 'accent', 8)}"
        "</div>"
    )
    bd_rows = []
    for category, size in ANALYSIS_BREAKDOWN:
        color = CATEGORY_COLOR[category]
        bd_rows.append(
            '<div class="bdrow">'
            f'{tile_box(CATEGORY_ICON[category], color, 32, 17, 10)}'
            '<div class="bdcol"><div class="bdhead">'
            f'<span class="bdname">{esc(CATEGORY_LABEL[category])}</span>'
            f'<span class="bdval">{format_size(size)} · {percent(size, total)} %</span></div>'
            f"{gauge(size / max_size, color, 7, small=True)}"
            "</div></div>"
        )
    largest_rows = []
    for i, (category, name, size, location) in enumerate(ANALYSIS_LARGEST, start=1):
        color = CATEGORY_COLOR[category]
        largest_rows.append(
            largest_row(
                i,
                CATEGORY_ICON[category],
                color,
                name,
                f"{format_size(size)} · {ROOT_LABEL} › {location}",
            )
        )
    body = (
        f'<div class="scrollpage" style="transform:translateY(-{ANALYSIS_SCROLL}px)">'
        f'{section_head("Vue d\'ensemble")}{overview}'
        f'{section_head("Répartition par type")}'
        f'<div class="cardbox">{"".join(bd_rows)}</div>'
        f'{section_head("Plus gros fichiers")}'
        f'<div class="cardbox">{"".join(largest_rows)}</div>'
        f'{section_head("Doublons")}'
        f'{info_row("duplicates", "Rechercher les doublons", "Identifier les fichiers identiques pour libérer de l\'espace", "purple")}'
        "</div>"
    )
    top = topbar("Analyse du stockage", "Répartition et gros fichiers", back=True)
    return phone(top, body)


DUP_GROUPS = [
    {
        "size": mb(6.8),
        "ext": ".JPG",
        "category": "images",
        "items": [
            ("IMG_20261118_142233.jpg", "DCIM › Camera", False),
            ("IMG_20261118_142233.jpg", "Download", True),
            ("IMG_20261118_142233.jpg", "Pictures › Sauvegarde", True),
        ],
    },
    {
        "size": mb(1.4),
        "ext": ".PDF",
        "category": "documents",
        "items": [
            ("Facture_EDF_novembre.pdf", "Documents › Factures", False),
            ("Facture_EDF_novembre.pdf", "Download", True),
        ],
    },
    {
        "size": mb(42.6),
        "ext": ".MP4",
        "category": "videos",
        "items": [
            ("Vidéo_anniversaire_Emma.mp4", "DCIM › Camera", False),
            ("Vidéo_anniversaire_Emma.mp4", "Download", True),
        ],
    },
]


def screen_duplicates() -> str:
    rows: list[str] = []
    checked_count = 0
    reclaim = 0
    for group in DUP_GROUPS:
        size = group["size"]
        count = len(group["items"])
        rows.append(
            '<div class="duphead">'
            f'<div class="t1">{count} copies · {format_size(size)} chacune</div>'
            f'<div class="t2">{group["ext"]} · {format_size(size * count)} au total</div>'
            "</div>"
        )
        for name, folder, checked in group["items"]:
            if checked:
                checked_count += 1
                reclaim += size
            check_color = "accent" if checked else "text3"
            check_icon = "check_circle" if checked else "circle_outline"
            color = CATEGORY_COLOR[group["category"]]
            rows.append(
                '<div class="dupitem">'
                f'<span style="display:flex;flex:none;color:var(--{check_color})">{ic(check_icon, 22)}</span>'
                f'{tile_box(CATEGORY_ICON[group["category"]], color, 38, 20, 10)}'
                f'<div class="dupcol"><div class="dupname">{esc(name)}</div>'
                f'<div class="dupsub">{ROOT_LABEL} › {esc(folder)}</div></div>'
                f'<div class="dupsize">{format_size(size)}</div></div>'
            )
    noun = "fichier" if checked_count == 1 else "fichiers"
    adjective = "récupérable" if checked_count == 1 else "récupérables"
    label = f"{format_count(checked_count)} {noun} · {format_size(reclaim)} {adjective}"
    body = (
        '<div class="page">'
        '<div class="dupnote">Les fichiers cochés seront déplacés dans la corbeille. Décochez les copies '
        "à conserver : au moins une copie reste toujours en place par groupe.</div>"
        f'<div class="duplist">{"".join(rows)}</div>'
        "</div>"
    )
    top = topbar("Doublons", f"{len(DUP_GROUPS)} groupes de doublons", back=True)
    bottom = (
        '<div class="dupbar"><div class="divider"></div>'
        f'<div class="duprow"><div class="duplabel">{esc(label)}</div>'
        '<div class="pill danger">Supprimer</div></div></div>'
    )
    return phone(top, body, bottom)


TRASH_ITEMS = [
    ("file", "text2", "Vidéo_anniversaire_Emma.mp4", f"{format_size(mb(42.6))} · Supprimé le {fmt_date(23, 12, 2026)} · expire dans 29 jours"),
    ("folder", "amber", "Anciennes captures", f"Dossier ({format_size(mb(24.8))}) · Supprimé le {fmt_date(22, 12, 2026)} · expire dans 28 jours"),
    ("file", "text2", "IMG_20261118_142233.jpg", f"{format_size(mb(6.8))} · Supprimé le {fmt_date(20, 12, 2026)} · expire dans 26 jours"),
    ("file", "text2", "Facture_EDF_novembre.pdf", f"{format_size(mb(1.4))} · Supprimé le {fmt_date(18, 12, 2026)} · expire dans 24 jours"),
    ("file", "text2", "brouillon_lettre.txt", f"{format_size(kb(12.4))} · Supprimé le {fmt_date(14, 12, 2026)} · expire dans 20 jours"),
]


def screen_trash() -> str:
    total = mb(42.6) + mb(24.8) + mb(6.8) + mb(1.4) + kb(12.4)
    rows = []
    for icon_name, color, name, subtitle in TRASH_ITEMS:
        rows.append(
            f'<div class="trashrow">{tile_box(icon_name, color, 42, 22, 12)}'
            f'<div class="tcol"><div class="ttitle">{esc(name)}</div>'
            f'<div class="tsub">{esc(subtitle)}</div></div></div>'
        )
    summary = f"{format_count(len(TRASH_ITEMS))} éléments · {format_size(total)} · conservés 30 jours"
    body = (
        '<div class="page">'
        f'<div class="trashsummary">{esc(summary)}</div>'
        f'<div class="trashlist">{"".join(rows)}</div>'
        "</div>"
    )
    top = topbar(
        "Corbeille",
        f"{format_count(len(TRASH_ITEMS))} éléments · conservés 30 jours",
        actions=iconbtn("search") + text_action("Vider", "red"),
    )
    return phone(top, body, bottom_nav("Corbeille"))


SCREEN_DEFS = [
    {
        "slug": "home",
        "title": "Accueil — Home",
        "desc": "Recents, category tiles with counts, storage gauges and maintenance tools.",
        "build": screen_home,
    },
    {
        "slug": "browser",
        "title": "Navigateur — Folder browser",
        "desc": "Date-sorted list, breadcrumb chips and the “Nouveau dossier” action.",
        "build": screen_browser,
    },
    {
        "slug": "storage",
        "title": "Stockage — Storage",
        "desc": "Per-volume usage for internal storage and the removable SD card.",
        "build": screen_storage,
    },
    {
        "slug": "analysis",
        "title": "Analyse du stockage — Storage analysis",
        "desc": "Indexed size overview, breakdown by type and the largest files.",
        "build": screen_analysis,
    },
    {
        "slug": "duplicates",
        "title": "Doublons — Duplicate files",
        "desc": "Identical groups with one copy kept by default, reclaim summary and delete bar.",
        "build": screen_duplicates,
    },
    {
        "slug": "trash",
        "title": "Corbeille — Trash",
        "desc": "Deleted items kept for 30 days, each with its own expiry countdown.",
        "build": screen_trash,
    },
]


def single_page(screen_def: dict) -> str:
    return (
        '<!doctype html><html lang="fr"><head><meta charset="utf-8">'
        '<meta name="viewport" content="width=360, initial-scale=1">'
        f"<title>Gestionnaire {VERSION} — {esc(screen_def['title'])}</title>"
        f"<style>{BASE_CSS}{SINGLE_CSS}</style></head><body>{screen_def['build']()}</body></html>"
    )


# ---------------------------------------------------------------------------
# Gallery mockup page (docs/mockups/gestionnaire-mockup.html)
# ---------------------------------------------------------------------------
GALLERY_CSS = """
body.gallery{min-height:100vh;padding:56px 32px 80px;background:
  radial-gradient(900px 480px at 86% -8%,rgba(var(--accent-rgb),.10),transparent 65%),
  radial-gradient(820px 520px at 4% 106%,rgba(var(--purple-rgb),.07),transparent 62%),
  var(--bg);}
.gal-head{max-width:1232px;margin:0 auto 48px}
.gal-top{display:flex;align-items:flex-start;justify-content:space-between;gap:28px;flex-wrap:wrap}
.gal-brand{display:flex;align-items:center;gap:20px;min-width:0}
.gal-logo{width:72px;height:72px;border-radius:20px;background:#20232A;display:flex;align-items:center;justify-content:center;flex:none;box-shadow:inset 0 0 0 1px rgba(var(--text-rgb),.08),0 18px 40px rgba(0,0,0,.35)}
.gal-kicker{font-family:var(--mono);font-size:12px;line-height:16px;font-weight:600;letter-spacing:1.6px;color:var(--accent);text-transform:uppercase}
.gal-brand h1{margin:6px 0 0;font-size:42px;line-height:46px;font-weight:700;letter-spacing:-1.2px;color:var(--text)}
.gal-brand h1 span{font-weight:400;color:var(--text2);letter-spacing:-.6px}
.gal-lead{margin:10px 0 0;max-width:780px;font-size:15px;line-height:24px;color:var(--text2)}
.gal-lead b{color:var(--text);font-weight:600}
.gal-ver{display:inline-flex;align-items:center;gap:8px;padding:8px 12px;border-radius:12px;font-family:var(--mono);font-size:12px;line-height:16px;font-weight:600;color:var(--accent);background:rgba(var(--accent-rgb),.10);box-shadow:inset 0 0 0 1px rgba(var(--accent-rgb),.30);white-space:nowrap}
.gal-ver .dot{width:7px;height:7px;border-radius:50%;background:currentColor}
.gal-palette{display:flex;flex-wrap:wrap;gap:10px 12px;margin-top:30px}
.swatch{display:flex;align-items:center;gap:8px;padding:6px 10px 6px 6px;border-radius:12px;background:rgba(var(--surface-rgb),.65);box-shadow:inset 0 0 0 1px rgba(var(--stroke-soft-rgb),.9)}
.swatch i{display:block;width:22px;height:22px;border-radius:7px;box-shadow:inset 0 0 0 1px rgba(var(--text-rgb),.14)}
.swatch span{font-family:var(--mono);font-size:11px;line-height:14px;color:var(--text2);white-space:nowrap}
.swatch span b{color:var(--text);font-weight:600}
.gal-note{margin-top:22px;padding:12px 16px;border-radius:14px;background:rgba(var(--accent-rgb),.05);box-shadow:inset 0 0 0 1px rgba(var(--accent-rgb),.14);font-size:12px;line-height:18px;color:var(--text2)}
.gal-note b{color:var(--text);font-weight:600}
.gal-grid{max-width:1232px;margin:0 auto;display:grid;grid-template-columns:repeat(3,376px);gap:52px 52px;justify-content:center}
.mock{display:flex;flex-direction:column;align-items:stretch;min-width:0}
.mock-head{display:flex;align-items:center;gap:12px;margin:0 2px 16px;min-height:44px}
.mock-num{font-family:var(--mono);font-size:12px;line-height:16px;font-weight:600;letter-spacing:1.2px;color:var(--accent);padding:6px 8px;border-radius:9px;background:rgba(var(--accent-rgb),.10);box-shadow:inset 0 0 0 1px rgba(var(--accent-rgb),.28);flex:none}
.mock-title{font-size:16px;line-height:22px;font-weight:600;color:var(--text)}
.mock-desc{font-size:12px;line-height:17px;color:var(--text2)}
.device{width:360px;padding:7px;border-radius:40px;background:#0B0C0F;box-shadow:inset 0 0 0 1px rgba(var(--text-rgb),.11),0 26px 54px rgba(0,0,0,.42)}
.device .phone{border-radius:33px}
.gal-foot{max-width:1232px;margin:56px auto 0;display:flex;justify-content:space-between;gap:20px;flex-wrap:wrap;font-family:var(--mono);font-size:11px;line-height:16px;letter-spacing:.3px;color:var(--text3)}
@media (max-width:1280px){.gal-grid{grid-template-columns:repeat(2,376px)}}
@media (max-width:920px){.gal-grid{grid-template-columns:376px}.gal-brand h1{font-size:34px;line-height:38px}}
"""


def gallery_page() -> str:
    palette = [
        ("Graphite", "#1A1C22"),
        ("Surface", "#262A33"),
        ("Surface high", "#30343F"),
        ("Stroke", "#424755"),
        ("Text", "#F4F0E8"),
        ("Accent", "#E0C08A"),
        ("Sage", "#8FC9AA"),
        ("Lavender", "#BCA9E8"),
        ("Dusty pink", "#E3A5BB"),
        ("Sky", "#8CC1DA"),
        ("Peach", "#E5A682"),
        ("Amber", "#DDB07A"),
        ("Rose", "#E98D8D"),
        ("Mist", "#BEC9DD"),
    ]
    swatches = "".join(
        f'<div class="swatch"><i style="background:{value}"></i><span><b>{name}</b> {value}</span></div>'
        for name, value in palette
    )
    mocks = []
    for index, screen in enumerate(SCREEN_DEFS, start=1):
        mocks.append(
            f"""
<section class="mock">
  <div class="mock-head">
    <div class="mock-num">{index:02d}</div>
    <div>
      <div class="mock-title">{screen['title']}</div>
      <div class="mock-desc">{screen['desc']}</div>
    </div>
  </div>
  <div class="device">{screen['build']()}</div>
</section>"""
        )
    return f"""<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Gestionnaire — UI Mockup {VERSION}</title>
<style>{BASE_CSS}{GALLERY_CSS}</style>
</head>
<body class="gallery">
<header class="gal-head">
  <div class="gal-top">
    <div class="gal-brand">
      <div class="gal-logo">{launcher_logo(46)}</div>
      <div>
        <div class="gal-kicker">Android · Local-only file manager</div>
        <h1>Gestionnaire <span>— UI Mockup</span></h1>
        <p class="gal-lead">High-fidelity HTML/CSS reproduction of the <b>{VERSION}</b> interface: 360 × 800 dp screens, the “Graphite doux” dark palette, pastel category accents, the real vector icons and the real French UI copy. These mockups are rendered to produce the WebP previews used in the README and on the website.</p>
      </div>
    </div>
    <div class="gal-ver"><span class="dot"></span>v{VERSION} · minSdk 26</div>
  </div>
  <div class="gal-palette">{swatches}</div>
  <div class="gal-note"><b>Source of truth:</b> every screen below is a self-contained HTML/CSS mockup generated from the app’s real theme (<code>Ui.kt</code>), dimensions, icon path data (<code>res/drawable/ic_*.xml</code>) and French screen copy. No device or emulator was attached: the WebP files in <code>docs/screenshots/</code> are headless-Chrome renders of these mockups (1080 × 2400 masters exported at 360/540/720/1080 px) and are representative previews. All file names, counts and dates are fictional sample data.</div>
</header>
<main class="gal-grid">{''.join(mocks)}
</main>
<footer class="gal-foot">
  <span>Gestionnaire {VERSION} · fr.gestionnaire.fichiers · Android 8.0+ (API 26) → Android 16 (API 36)</span>
  <span>Generated by docs/mockups/generate_mockups.py · representative mockup renders, not device screenshots</span>
</footer>
</body>
</html>
"""


# ---------------------------------------------------------------------------
# README overview banner (1200 × 630)
# ---------------------------------------------------------------------------
OVERVIEW_CSS = """
html,body{width:1200px;height:630px;overflow:hidden;background:#0F1116}
.banner{position:relative;width:1200px;height:630px;overflow:hidden;background:
  radial-gradient(560px 440px at 80% 46%,rgba(var(--accent-rgb),.15),transparent 70%),
  radial-gradient(480px 380px at 99% 8%,rgba(var(--green-rgb),.08),transparent 72%),
  radial-gradient(520px 380px at 2% 104%,rgba(var(--purple-rgb),.07),transparent 70%),
  linear-gradient(135deg,#1A1C22 0%,#15171C 58%,#101216 100%)}
.banner:before{content:"";position:absolute;inset:0;background-image:radial-gradient(rgba(var(--text-rgb),.11) 1px,transparent 1.3px);background-size:26px 26px;opacity:.5;-webkit-mask-image:linear-gradient(105deg,rgba(0,0,0,.9) 0%,rgba(0,0,0,.32) 46%,transparent 72%);mask-image:linear-gradient(105deg,rgba(0,0,0,.9) 0%,rgba(0,0,0,.32) 46%,transparent 72%)}
.b-left{position:absolute;left:64px;top:52px;width:440px;z-index:3}
.b-brand{display:flex;align-items:center;gap:14px}
.b-logo{width:58px;height:58px;border-radius:17px;background:#20232A;display:flex;align-items:center;justify-content:center;flex:none;box-shadow:inset 0 0 0 1px rgba(var(--text-rgb),.09),0 14px 30px rgba(0,0,0,.35)}
.b-eyebrow{font-family:var(--mono);font-size:11.5px;line-height:16px;font-weight:600;letter-spacing:2.1px;color:var(--accent);text-transform:uppercase}
.b-eyebrow small{display:block;margin-top:3px;font-size:10.5px;letter-spacing:1.5px;color:var(--text3)}
.b-title{margin:22px 0 0;font-size:68px;line-height:72px;font-weight:700;letter-spacing:-2.4px;color:var(--text)}
.b-tag{margin-top:4px;font-size:24px;line-height:31px;font-weight:600;letter-spacing:-.3px;color:var(--text)}
.b-tag em{font-style:normal;color:var(--accent)}
.b-desc{margin-top:12px;font-size:14.5px;line-height:23px;color:var(--text2);max-width:420px}
.b-chips{display:flex;gap:8px;margin-top:20px;flex-wrap:wrap}
.b-chip{display:inline-flex;align-items:center;gap:7px;padding:7px 11px;border-radius:10px;font-family:var(--mono);font-size:11.5px;line-height:16px;font-weight:600;letter-spacing:.2px;white-space:nowrap}
.b-chip.accent{color:var(--accent);background:rgba(var(--accent-rgb),.10);box-shadow:inset 0 0 0 1px rgba(var(--accent-rgb),.30)}
.b-chip.green{color:var(--green);background:rgba(var(--green-rgb),.10);box-shadow:inset 0 0 0 1px rgba(var(--green-rgb),.30)}
.b-chip.neutral{color:var(--text2);background:rgba(var(--text-rgb),.05);box-shadow:inset 0 0 0 1px rgba(var(--text-rgb),.13)}
.b-feats{display:flex;flex-direction:column;gap:9px;margin-top:20px}
.b-feat{display:flex;align-items:center;gap:9px;font-size:13px;line-height:18px;color:var(--text2)}
.b-feat .ic{color:var(--green)}
.b-feat b{color:var(--text);font-weight:600}
.b-foot{position:absolute;left:64px;bottom:28px;z-index:3;font-family:var(--mono);font-size:10.5px;line-height:14px;letter-spacing:1px;color:var(--text3);text-transform:uppercase}
.b-right{position:absolute;left:520px;top:0;width:660px;height:630px;z-index:2}
.b-glow{position:absolute;left:40px;top:90px;width:580px;height:470px;border-radius:50%;background:radial-gradient(closest-side,rgba(var(--accent-rgb),.16),rgba(var(--green-rgb),.04) 58%,transparent);filter:blur(6px)}
.b-device{position:absolute;padding:6px;border-radius:36px;background:#090B0F;box-shadow:inset 0 0 0 1px rgba(var(--text-rgb),.14),0 30px 60px rgba(0,0,0,.6),0 4px 14px rgba(0,0,0,.4)}
.b-device img{display:block;width:100%;height:auto;border-radius:30px}
.b-device.side{width:194px;top:112px;z-index:1}
.b-device.left{left:0;transform:rotate(-4deg);transform-origin:100% 100%}
.b-device.right{left:446px;transform:rotate(4deg);transform-origin:0% 100%}
.b-device.center{left:216px;top:38px;width:224px;padding:7px;border-radius:40px;z-index:3}
.b-device.center img{border-radius:33px}
"""


def _data_uri(path: Path) -> str:
    return "data:image/png;base64," + base64.b64encode(path.read_bytes()).decode("ascii")


def overview_page(screenshot_paths: dict[str, Path]) -> str:
    img = {slug: _data_uri(path) for slug, path in screenshot_paths.items()}
    return f"""<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<title>Gestionnaire {VERSION} — overview</title>
<style>{BASE_CSS}{OVERVIEW_CSS}</style>
</head>
<body>
<div class="banner">
  <div class="b-left">
    <div class="b-brand">
      <div class="b-logo">{launcher_logo(38)}</div>
      <div class="b-eyebrow">Android · Local-only file manager<small>French UI · 100% offline</small></div>
    </div>
    <h1 class="b-title">Gestionnaire</h1>
    <div class="b-tag">Your files. <em>Strictly offline.</em></div>
    <div class="b-desc">A native Kotlin file manager for Android with a soft graphite theme — browse, organize, analyze storage and clean up duplicates without a single network permission.</div>
    <div class="b-chips">
      <span class="b-chip accent">v{VERSION}</span>
      <span class="b-chip green">Android 8.0+</span>
      <span class="b-chip neutral">Kotlin · single activity</span>
    </div>
    <div class="b-feats">
      <div class="b-feat">{ic('check_circle', 16)}<span><b>No INTERNET permission</b> — no network code, no ads</span></div>
      <div class="b-feat">{ic('check_circle', 16)}<span><b>SHA-256 duplicates</b> — one copy always kept per group</span></div>
      <div class="b-feat">{ic('check_circle', 16)}<span><b>30-day trash</b>, ZIP archives and SD card support</span></div>
    </div>
  </div>
  <div class="b-right">
    <div class="b-glow"></div>
    <div class="b-device side left"><img src="{img['browser']}" alt="Folder browser mockup"></div>
    <div class="b-device center"><img src="{img['home']}" alt="Home screen mockup"></div>
    <div class="b-device side right"><img src="{img['duplicates']}" alt="Duplicate files mockup"></div>
  </div>
  <div class="b-foot">Gestionnaire {VERSION} · fr.gestionnaire.fichiers · Android 8.0+ · UI mockup renders</div>
</div>
</body>
</html>
"""


# ---------------------------------------------------------------------------
# Rendering helpers
# ---------------------------------------------------------------------------
def find_browser(explicit: str | None) -> Path:
    if explicit:
        path = Path(explicit)
        if path.is_file():
            return path
        raise SystemExit(f"Browser not found: {explicit}")
    env = os.environ.get("CHROME_PATH") or os.environ.get("BROWSER_PATH")
    if env and Path(env).is_file():
        return Path(env)
    candidates = [
        Path(r"C:\Program Files\Google\Chrome\Application\chrome.exe"),
        Path(r"C:\Program Files (x86)\Google\Chrome\Application\chrome.exe"),
        Path(os.environ.get("LOCALAPPDATA", "")) / "Google/Chrome/Application/chrome.exe",
        Path(r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"),
        Path(r"C:\Program Files\Microsoft\Edge\Application\msedge.exe"),
        Path("/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"),
        Path("/usr/bin/google-chrome"),
        Path("/usr/bin/chromium"),
        Path("/usr/bin/chromium-browser"),
    ]
    for candidate in candidates:
        if candidate.is_file():
            return candidate
    for name in ("google-chrome", "google-chrome-stable", "chromium", "chromium-browser", "microsoft-edge"):
        found = None
        for directory in os.environ.get("PATH", "").split(os.pathsep):
            probe = Path(directory) / name
            if probe.is_file():
                found = probe
                break
        if found:
            return found
    raise SystemExit("No Chrome/Chromium/Edge browser found. Pass --browser <path> or set CHROME_PATH.")


def png_dimensions(path: Path) -> tuple[int, int]:
    data = path.read_bytes()[:24]
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError(f"{path} is not a PNG file")
    return int.from_bytes(data[16:20], "big"), int.from_bytes(data[20:24], "big")


def render(
    browser: Path,
    html_path: Path,
    png_path: Path,
    width: int,
    height: int,
    scale: int,
    profile_dir: Path,
) -> None:
    png_path.parent.mkdir(parents=True, exist_ok=True)
    if png_path.exists():
        png_path.unlink()
    args = [
        str(browser),
        "--headless=new",
        "--disable-gpu",
        "--hide-scrollbars",
        "--no-first-run",
        "--no-default-browser-check",
        "--disable-extensions",
        "--force-color-profile=srgb",
        f"--user-data-dir={profile_dir}",
        f"--window-size={width},{height}",
        f"--force-device-scale-factor={scale}",
        "--virtual-time-budget=1500",
        f"--screenshot={png_path}",
        html_path.resolve().as_uri(),
    ]
    result = subprocess.run(args, capture_output=True, text=True, timeout=120)
    if result.returncode != 0 or not png_path.exists():
        sys.stderr.write(result.stdout[-2000:] + "\n" + result.stderr[-2000:] + "\n")
        raise SystemExit(f"Browser render failed for {html_path.name} (exit {result.returncode})")
    dw, dh = png_dimensions(png_path)
    expected = (width * scale, height * scale)
    if (dw, dh) != expected:
        raise SystemExit(f"Unexpected PNG size for {png_path.name}: {dw}x{dh}, expected {expected[0]}x{expected[1]}")


def _require_pillow():
    try:
        from PIL import Image
    except ImportError as exc:  # pragma: no cover - developer tooling
        raise SystemExit("Pillow is required to export WebP/JPEG images: pip install pillow") from exc
    return Image


def export_webp_variants(png_path: Path, slug: str, Image) -> list[Path]:
    """Export a 1080x2400 PNG master as 360/540/720/1080 px WebP files."""
    resample = getattr(Image, "Resampling", Image).LANCZOS
    written: list[Path] = []
    with Image.open(png_path) as im:
        rgb = im.convert("RGB")
        for width in WEBP_WIDTHS:
            height = round(rgb.height * width / rgb.width)
            target = SCREENSHOT_DIR / f"{slug}-{width}.webp"
            rgb.resize((width, height), resample).save(
                target, "WEBP", quality=WEBP_QUALITY, method=6
            )
            written.append(target)
    return written


def export_overview_jpeg(png_path: Path, Image) -> Path:
    """Export the 1200x630 overview PNG master as an optimised baseline JPEG."""
    target = SCREENSHOT_DIR / "overview.jpg"
    with Image.open(png_path) as im:
        im.convert("RGB").save(
            target, "JPEG", quality=OVERVIEW_JPEG_QUALITY, optimize=True, progressive=True
        )
    return target


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--browser", help="Path to Chrome/Chromium/Edge executable")
    parser.add_argument("--html-only", action="store_true", help="Only write the gallery HTML, skip image rendering")
    parser.add_argument("--skip-overview", action="store_true", help="Skip the 1200x630 overview banner")
    args = parser.parse_args()

    SCRIPT_DIR.mkdir(parents=True, exist_ok=True)
    SCREENSHOT_DIR.mkdir(parents=True, exist_ok=True)

    # 1. Gallery mockup (committed source)
    MOCKUP_OUTPUT.write_text(gallery_page(), encoding="utf-8")
    print(f"wrote {MOCKUP_OUTPUT.relative_to(REPO_ROOT)} ({MOCKUP_OUTPUT.stat().st_size:,} bytes)")
    if args.html_only:
        return

    Image = _require_pillow()
    browser = find_browser(args.browser)
    print(f"browser: {browser}")
    with tempfile.TemporaryDirectory(prefix="gestionnaire_mockup_", ignore_cleanup_errors=True) as tmp:
        tmp_dir = Path(tmp)
        render_dir = tmp_dir / "pages"
        render_dir.mkdir()
        masters_dir = tmp_dir / "masters"
        masters_dir.mkdir()
        profile_dir = tmp_dir / "profile"
        profile_dir.mkdir()

        # 2. Per-screen 360x800 mockups rendered at 3x -> 1080x2400 PNG master
        #    (kept in the temp dir), exported as responsive WebP variants.
        for screen in SCREEN_DEFS:
            slug = screen["slug"]
            html_path = render_dir / f"{slug}.html"
            html_path.write_text(single_page(screen), encoding="utf-8")
            master_png = masters_dir / f"{slug}.png"
            render(browser, html_path, master_png, 360, 800, 3, profile_dir)
            variants = export_webp_variants(master_png, slug, Image)
            legacy_png = SCREENSHOT_DIR / f"{slug}.png"
            if legacy_png.exists():
                legacy_png.unlink()
            widths = "/".join(str(w) for w in WEBP_WIDTHS)
            total = sum(v.stat().st_size for v in variants)
            print(f"exported {slug}-<{widths}>.webp ({total:,} bytes total, 1080x2400 master)")

        # 3. Overview banner 1200x630 -> JPEG master in the repo
        if not args.skip_overview:
            paths = {screen["slug"]: masters_dir / f"{screen['slug']}.png" for screen in SCREEN_DEFS}
            overview_html = render_dir / "overview.html"
            overview_html.write_text(overview_page(paths), encoding="utf-8")
            overview_master = masters_dir / "overview.png"
            render(browser, overview_html, overview_master, 1200, 630, 1, profile_dir)
            overview_jpg = export_overview_jpeg(overview_master, Image)
            legacy_overview = SCREENSHOT_DIR / "overview.png"
            if legacy_overview.exists():
                legacy_overview.unlink()
            print(f"exported {overview_jpg.relative_to(REPO_ROOT)} ({overview_jpg.stat().st_size:,} bytes, 1200x630)")


if __name__ == "__main__":
    main()
