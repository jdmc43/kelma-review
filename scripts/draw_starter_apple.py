#!/usr/bin/env python3
# Draws the apple picture of Kelma Review's starter deck
# (shared/src/commonMain/composeResources/files/starter/kelma-starter-apple.png).
# The drawing is original, made for the starter deck from plain shapes; no third-party artwork. Apache-2.0
# like the rest of the app. Run from the repository root with Pillow installed; development tooling only.
from PIL import Image, ImageDraw, ImageFilter
S = 1600
img = Image.new("RGBA", (S, S), (0, 0, 0, 0))

def layer():
    return Image.new("RGBA", (S, S), (0, 0, 0, 0))

def ellipse(im, box, fill):
    ImageDraw.Draw(im).ellipse(box, fill=fill)

# Body: two lobes and a rounded bottom, filled with a deep red.
body = layer()
red = (206, 38, 52, 255)
ellipse(body, (250, 430, 900, 1330), red)
ellipse(body, (700, 430, 1350, 1330), red)
ellipse(body, (420, 800, 1180, 1440), red)
# Shading: a darker right/bottom edge, then a lighter left face.
shade = layer()
ellipse(shade, (760, 560, 1350, 1360), (150, 20, 36, 150))
ellipse(shade, (480, 1050, 1160, 1450), (140, 18, 32, 120))
shade = shade.filter(ImageFilter.GaussianBlur(70))
light = layer()
ellipse(light, (300, 500, 900, 1250), (236, 80, 84, 130))
light = light.filter(ImageFilter.GaussianBlur(110))
mask = body.split()[3]
body.alpha_composite(Image.composite(shade, layer(), mask))
body.alpha_composite(Image.composite(light, layer(), mask))
# Highlight.
hi = layer()
ellipse(hi, (430, 600, 600, 860), (255, 255, 255, 150))
hi = hi.filter(ImageFilter.GaussianBlur(18))
body.alpha_composite(Image.composite(hi, layer(), mask))
# The dimple where the stem meets the apple.
dimple = layer()
ellipse(dimple, (690, 440, 910, 560), (120, 14, 28, 200))
dimple = dimple.filter(ImageFilter.GaussianBlur(22))
body.alpha_composite(Image.composite(dimple, layer(), mask))
img.alpha_composite(body)

# Stem.
stem = layer()
ImageDraw.Draw(stem).polygon([(780, 520), (830, 520), (880, 230), (840, 220)], fill=(110, 72, 40, 255))
ImageDraw.Draw(stem).ellipse((836, 205, 884, 245), fill=(110, 72, 40, 255))
img.alpha_composite(stem)

# Leaf: an almond shape with a vein, tilted.
leaf = Image.new("RGBA", (600, 300), (0, 0, 0, 0))
d = ImageDraw.Draw(leaf)
d.ellipse((20, 40, 580, 260), fill=(64, 160, 72, 255))
d.ellipse((60, 70, 560, 170), fill=(92, 186, 92, 255))
d.line((40, 150, 560, 150), fill=(40, 120, 52, 255), width=10)
leaf = leaf.rotate(28, expand=True, resample=Image.BICUBIC)
img.alpha_composite(leaf, (800, 70))

out = img.resize((400, 400), Image.LANCZOS)
out.save("shared/src/commonMain/composeResources/files/starter/kelma-starter-apple.png", optimize=True)
