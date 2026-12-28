"""The floating animation, in its own process: per-pixel transparent, about 30 fps.

The main program (ultron_desktop.Orbe) writes one JSON object per line on stdin:

    {"state": "hearing"}   hearing | thinking | speaking | boot | hide
    {"x": 10, "y": 10, "size": 560, "color": "#2f9bff"}   real pixels, any monitor
    {"text": "Iniciando"}  words under the drawing ("" for none); "boot" adds moving dots

End of input closes it, so it never outlives the main program. Clicks go through to
whatever is behind. The frames are a glow over black (premultiplied colour), drawn in
DRAWN by scripts/make_widget_orb.py; the brightness is the opacity.
"""

from __future__ import annotations

import ctypes
import io
import json
import sys
import threading
import time
import zipfile
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFont

FPS, IN, OUT, MIX = 30, 0.55, 0.45, 0.30
BOOT_FPS = 6  # starting up can take minutes and needs the processor more than the drawing does
STATES = ("hearing", "thinking", "speaking")
DRAWN = (47, 155, 255)
HERE = Path(__file__).with_name("widget_orb")
LIFT = [0 if v < 4 else min(255, int(v * 1.35)) for v in range(256)]


def tint(colour: str) -> tuple[float, ...] | None:
    """Matrix that takes DRAWN to *colour* and leaves white as it is, so the core stays
    white. Every pixel is some of the colour plus some white: two unknowns, read from the
    red and the blue. None: nothing to change."""
    want = tuple(int(colour[i : i + 2], 16) for i in (1, 3, 5))
    if want == DRAWN:
        return None
    red, _, blue = DRAWN
    rows = ((c - red) / (blue - red) for c in want)
    return tuple(v for k in rows for v in (1 - k, 0, k, 0))


def grow(level: float, showing: bool) -> float:
    """Size for *level* (0 hidden, 1 there): out of a point and a touch past, then settles;
    leaving, it shrinks back."""
    if showing:
        p = level - 1
        return max(0.02, min(1.0, 1 + 2.2 * p**3 + 1.2 * p**2))
    return 0.35 + 0.65 * level * (2 - level)


def wrap(text: str, font, width: int) -> str:  # noqa: ANN001
    """*text* broken in lines of at most *width* pixels."""
    lines = []
    for part in text.split("\n"):
        line = ""
        for word in part.split():
            longer = f"{line} {word}".strip()
            if line and font.getlength(longer) > width:
                lines.append(line)
                line = word
            else:
                line = longer
        lines.append(line)
    return "\n".join(lines)


class Frames:
    """The pictures, ready for Windows: BGRA with the colour premultiplied."""

    def __init__(self, folder: Path = HERE) -> None:
        self.data: dict[str, list[bytes]] = {}
        for name in STATES:
            with zipfile.ZipFile(folder / f"{name}.zip") as z:
                self.data[name] = [z.read(f) for f in sorted(z.namelist())]
        self.setup(560, "#2f9bff")

    def setup(self, size: int, colour: str) -> None:
        self.size, self.matrix = size, tint(colour)
        try:
            self.font = ImageFont.truetype("segoeui.ttf", max(12, round(size * 0.045)))
        except OSError:
            self.font = ImageFont.load_default(max(12, round(size * 0.045)))

    def picture(self, name: str, i: int) -> Image.Image:
        frames = self.data[name]
        im = Image.open(io.BytesIO(frames[i % len(frames)]))
        im.draft("RGB", (self.size, self.size))  # a much smaller one is decoded faster
        im = im.convert("RGB")
        if im.width != self.size:
            im = im.resize((self.size, self.size), Image.Resampling.BILINEAR)
        return im.convert("RGB", self.matrix) if self.matrix else im

    def pixels(self, im: Image.Image, scale: float = 1.0, text: str = "") -> bytes:
        size = self.size
        r, g, b = im.split()
        a = ImageChops.lighter(ImageChops.lighter(r, g), b).point(LIFT)
        px = Image.merge("RGBA", (b, g, r, a))
        if scale < 0.995:
            s = max(8, round(size * scale))
            full = Image.new("RGBA", (size, size))
            full.paste(px.resize((s, s), Image.Resampling.BILINEAR), ((size - s) // 2,) * 2)
            px = full
        if text:
            ImageDraw.Draw(px).multiline_text(
                (size // 2, round(size * 0.97)), wrap(text, self.font, round(size * 0.9)),
                font=self.font, anchor="md", align="center", fill=(255, 250, 245, 255),
                stroke_width=max(2, size // 180), stroke_fill=(24, 12, 6, 255),
            )
        return px.tobytes()


class Wishes:
    """What the main program asked for, read on its own thread."""

    def __init__(self) -> None:
        self.now = {"state": "hide", "text": "", "x": 0, "y": 0, "size": 560, "color": "#2f9bff"}
        self.closed, self.news = False, threading.Event()

    def listen(self, lines) -> None:  # noqa: ANN001
        for line in lines:
            try:
                self.now = {**self.now, **json.loads(line)}
            except (ValueError, TypeError):
                continue
            self.news.set()
        self.closed = True
        self.news.set()


class Glass:
    """A layered window: above everything, no focus, no taskbar button, no clicks."""

    def __init__(self) -> None:
        from ctypes import wintypes as w

        self.w = w
        self.u, self.g = u, g = ctypes.WinDLL("user32"), ctypes.WinDLL("gdi32")
        i, p = ctypes.c_int, ctypes.c_void_p
        u.CreateWindowExW.restype = w.HWND
        u.CreateWindowExW.argtypes = [
            w.DWORD, w.LPCWSTR, w.LPCWSTR, w.DWORD, i, i, i, i, w.HWND, w.HMENU, w.HINSTANCE, p,
        ]
        g.CreateCompatibleDC.restype, g.CreateCompatibleDC.argtypes = w.HDC, [w.HDC]
        g.CreateDIBSection.restype = w.HBITMAP
        g.CreateDIBSection.argtypes = [w.HDC, p, w.UINT, ctypes.POINTER(p), w.HANDLE, w.DWORD]
        g.SelectObject.restype, g.SelectObject.argtypes = w.HGDIOBJ, [w.HDC, w.HGDIOBJ]
        g.DeleteObject.argtypes = [w.HGDIOBJ]
        u.UpdateLayeredWindow.argtypes = [w.HWND, w.HDC, p, p, w.HDC, p, w.DWORD, p, w.DWORD]
        u.SetWindowPos.argtypes = [w.HWND, w.HWND, i, i, i, i, w.UINT]
        u.ShowWindow.argtypes = [w.HWND, i]
        # layered | click-through | topmost | no taskbar button | never takes focus
        style = 0x80000 | 0x20 | 0x8 | 0x80 | 0x8000000
        self.hwnd = u.CreateWindowExW(
            style, "Static", "", 0x80000000, 0, 0, 1, 1, None, None, None, None
        )
        if not self.hwnd:
            raise OSError("the window could not be created")
        self.dc, self.bitmap, self.bits = g.CreateCompatibleDC(None), None, ctypes.c_void_p()

    def resize(self, size: int) -> None:
        head = (ctypes.c_uint32 * 10)(40, size, ctypes.c_uint32(-size).value, 1 | 32 << 16)
        new = self.g.CreateDIBSection(self.dc, head, 0, ctypes.byref(self.bits), None, 0)
        if not new:
            raise OSError("no memory for the picture")
        self.g.SelectObject(self.dc, new)
        if self.bitmap:
            self.g.DeleteObject(self.bitmap)
        self.bitmap, self.size = new, size

    def draw(self, raw: bytes, x: int, y: int, alpha: float) -> None:
        w = self.w
        ctypes.memmove(self.bits, raw, len(raw))
        blend = (ctypes.c_ubyte * 4)(0, 0, max(0, min(255, round(alpha * 255))), 1)
        at, dim, zero = w.POINT(x, y), w.SIZE(self.size, self.size), w.POINT(0, 0)
        self.u.UpdateLayeredWindow(
            self.hwnd, None, ctypes.byref(at), ctypes.byref(dim), self.dc, ctypes.byref(zero),
            0, blend, 2,
        )

    def show(self) -> None:
        self.u.SetWindowPos(self.hwnd, self.w.HWND(-1), 0, 0, 0, 0, 0x1 | 0x2 | 0x10 | 0x40)

    def hide(self) -> None:
        self.u.ShowWindow(self.hwnd, 0)

    def pump(self) -> None:
        msg = self.w.MSG()
        while self.u.PeekMessageW(ctypes.byref(msg), None, 0, 0, 1):
            self.u.DispatchMessageW(ctypes.byref(msg))


def pace(state: str) -> tuple[int, int]:
    """(frames per second, Windows priority class) for *state*."""
    if state == "boot":
        return BOOT_FPS, 0x4000  # below normal
    return FPS, 0x8000  # above normal: smooth while speech is being recognised


def play(wishes: Wishes, frames: Frames, glass: Glass) -> None:
    look, before, changed, level, shown, text = "thinking", None, 0.0, 0.0, False, ""
    size, colour, drawn, worst, fps_now = 0, "", 0, 0.0, FPS
    last = start = time.perf_counter()
    priority = 0
    while not wishes.closed:
        glass.pump()
        now = time.perf_counter()
        step, last = min(now - last, 0.1), now
        ask = wishes.now
        on = ask["state"] != "hide"
        if on:
            fps_now, wanted = pace(ask["state"])
            if wanted != priority and sys.platform == "win32":
                priority = wanted
                ctypes.windll.kernel32.SetPriorityClass(ctypes.c_void_p(-1), priority)
            new = "thinking" if ask["state"] == "boot" else ask["state"]
            text = ask["text"]
            if text and ask["state"] == "boot":
                first, _, rest = text.partition("\n")
                text = f"{first}{'.' * (1 + int(now * 2) % 3)}\n{rest}".strip()
            if new in STATES and new != look:
                before, look, changed = (look if shown else None), new, now
        level = min(1.0, level + step / IN) if on else max(0.0, level - step / OUT)
        if level <= 0:
            if shown:
                glass.hide()
                shown = False
                if drawn > 20:
                    fps = drawn / (now - start)
                    print(f"{fps:.1f} fps, worst {worst * 1000:.0f} ms", file=sys.stderr, flush=True)
            wishes.news.wait(0.5)
            wishes.news.clear()
            last = time.perf_counter()
            continue
        if (ask["size"], ask["color"]) != (size, colour):
            size, colour = ask["size"], ask["color"]
            frames.setup(size, colour)
            glass.resize(size)
        if not shown:
            drawn, worst, start = 0, 0.0, now
        i = int((now - start) * FPS)
        im = frames.picture(look, i)
        mix = (now - changed) / MIX
        if before and mix < 1:
            im = Image.blend(frames.picture(before, i), im, mix)
        else:
            before = None
        raw = frames.pixels(im, grow(level, on), text)
        glass.draw(raw, ask["x"], ask["y"], level * (2 - level))
        if not shown:
            glass.show()
            shown = True
        drawn += 1
        spent = time.perf_counter() - now
        worst = max(worst, spent)
        time.sleep(max(0.001, 1 / fps_now - spent))


def main() -> None:
    try:
        ctypes.windll.shcore.SetProcessDpiAwareness(2)
    except OSError:
        pass
    wishes = Wishes()
    lines = io.TextIOWrapper(sys.stdin.buffer, encoding="utf-8")
    threading.Thread(target=wishes.listen, args=(lines,), daemon=True).start()
    ctypes.windll.winmm.timeBeginPeriod(1)
    play(wishes, Frames(), Glass())


if __name__ == "__main__":
    main()
