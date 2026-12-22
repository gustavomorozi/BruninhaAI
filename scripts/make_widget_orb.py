"""Draw the floating orb's frames from the window's sphere (frontend/src/lib/neuralSphere.ts).

Needs the frontend dev server (default http://127.0.0.1:5174) and Playwright with Chrome or
Edge. Writes src/ultron/widget_orb/<state>.zip, which src/ultron/orbe.py plays: 3 s loops of
JPEG frames over black, about 3 MB each. Run it again after changing the sphere.

    python scripts/make_widget_orb.py [vite_url] [chrome|msedge]
"""

import base64
import io
import sys
import zipfile
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFilter
from playwright.sync_api import sync_playwright

VITE = sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:5174"
BROWSER = sys.argv[2] if len(sys.argv) > 2 else "chrome"
OUT = Path(__file__).resolve().parents[1] / "src" / "ultron" / "widget_orb"
FRAMES, SEAM = 90, 24  # at 30 per second; the last SEAM frames fade into the first ones
RENDER, SIZE, QUALITY = 1120, 560, 60  # drawn larger, then shrunk
COLOR = "#2f9bff"  # orbe.DRAWN: other colours are tinted while it plays
# state -> (voice level, sparks fired at a time)
STATES = {"hearing": (0.30, 1), "thinking": (0.10, 5), "speaking": (0.55, 2)}

JS = """async ([level, sparks, from, to, px, color]) => {
  const S = await import('/src/lib/neuralSphere.ts');
  if (from < 0) {
    window.big = document.createElement('canvas');
    big.width = big.height = px;
    window.mesh = S.makeMesh();
  }
  const g = big.getContext('2d');
  const small = document.createElement('canvas');
  small.width = small.height = px / 2;
  const h = small.getContext('2d');
  h.imageSmoothingQuality = 'high';
  const out = [];
  for (let i = from; i < to; i++) {
    const t = 20000 + i * 33.33;
    const voice = level * (0.55 + 0.45 * Math.abs(Math.sin(t * 0.0042) * Math.sin(t * 0.0023 + 1)));
    if (i % 12 === 0) S.fire(mesh, sparks, 4);
    mesh.kick = 0;
    g.globalAlpha = 1;
    g.fillStyle = '#000';
    g.fillRect(0, 0, px, px);
    S.drawSphere(g, mesh, px / 2, px * 0.262, t, voice, color);
    if (i >= 0) {
      h.drawImage(big, 0, 0, px / 2, px / 2);
      out.push(small.toDataURL('image/png'));
    }
  }
  return out;
}"""


def round_mask() -> Image.Image:
    """Fades the corners out, so the picture never shows its square."""
    mask = Image.new("L", (SIZE, SIZE))
    ImageDraw.Draw(mask).ellipse((30, 30, SIZE - 30, SIZE - 30), fill=255)
    return Image.merge("RGB", (mask.filter(ImageFilter.GaussianBlur(14)),) * 3)


def main() -> None:
    OUT.mkdir(exist_ok=True)
    mask = round_mask()
    clean = [0 if v < 5 else v for v in range(256)] * 3  # black must stay fully see-through

    def frame(url: str) -> Image.Image:
        img = Image.open(io.BytesIO(base64.b64decode(url.split(",", 1)[1]))).convert("RGB")
        return ImageChops.multiply(img, mask)

    with sync_playwright() as p:
        browser = p.chromium.launch(channel=BROWSER)
        for state, (level, sparks) in STATES.items():
            page = browser.new_page()
            page.goto(VITE)
            args = [RENDER, COLOR]
            page.evaluate(JS, [level, sparks, -20, 0, *args])  # settle first
            raw: list[Image.Image] = []
            for a in range(0, FRAMES + SEAM, 19):
                b = min(a + 19, FRAMES + SEAM)
                raw += [frame(u) for u in page.evaluate(JS, [level, sparks, a, b, *args])]
            page.close()
            path = OUT / f"{state}.zip"
            with zipfile.ZipFile(path, "w", zipfile.ZIP_STORED) as z:
                for i in range(FRAMES):
                    img = Image.blend(raw[FRAMES + i], raw[i], i / SEAM) if i < SEAM else raw[i]
                    data = io.BytesIO()
                    img.point(clean).save(data, "JPEG", quality=QUALITY, optimize=True)
                    z.writestr(zipfile.ZipInfo(f"{i:03}.jpg"), data.getvalue())
            print(f"{state}: {path.stat().st_size / 1e6:.1f} MB")
        browser.close()


if __name__ == "__main__":
    main()
