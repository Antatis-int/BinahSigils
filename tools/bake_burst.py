"""Keep the original burst tiles above the ink-and-gold shove tiles."""
from pathlib import Path
from PIL import Image, ImageDraw

here = Path(__file__).resolve().parent
atlas = Image.new('RGBA', (512, 512))
source = Image.open(here / 'burst_runes.png').convert('RGBA')
assert source.size == (1344, 64)


def tile(i, image):
    atlas.paste(image, ((i % 8)*64, (i // 8)*64))


ink, copper, gold, light = '#0b090e', '#ae732e', '#ffbf47', '#ffe6a2'

for i in range(24):
    glyph = source.crop((56*i, 0, 56*i+56, 64))
    frame = Image.new('RGBA', (64, 64))
    frame.paste(glyph, (4, 0))
    tile(i, frame)

for i in [24, 25, 27, 28]:
    frame = Image.new('RGBA', (256, 256))
    draw = ImageDraw.Draw(frame)
    if i == 24:
        draw.polygon([(128, 4), (250,128), (128,252), (6,128)], ink, light, 13)
        draw.polygon([(128,63), (175,128), (128,193), (81,128)], gold)
    elif i == 27:
        draw.polygon([(3,129), (65,6), (253,126), (65,250)], light)
    else:
        draw.polygon([(161,3), (244,159), (112,252), (8,142)], ink if i==25 else gold, light, 13)
    tile(i, frame.resize((64,64), Image.Resampling.LANCZOS))

halo = Image.new('RGBA',(64,64))
for y in range(64):
    for x in range(64):
        d = ((x-31.5)**2+(y-31.5)**2)**.5 / 32
        halo.putpixel((x,y), (255,191,71,round(255*max(0,1-d)**2.5)))
tile(26,halo)
tile(29,Image.new('RGBA',(64,64),'white'))
# Vertical sections of the standing inscription band and horizontal edge of the shockwave.
for i, layers in [(30, [(64,light),(61,copper),(60,ink),(6,copper),(5,gold),(2,light)]),
                  (31, [(64,ink),(13,copper),(11,gold),(5,light)])]:
    frame = Image.new('RGBA',(64,64))
    for height, color in layers:
        ImageDraw.Draw(frame).rectangle((0,0,63,height-1),fill=color)
    tile(i,frame)

# Horizontal sampling moves the reflection along the rim without touching
# the ink fill or the original solid-gold glyphs.
for i, border in [(32, 3), (33, 6)]:
    frame = Image.new('RGBA', (64, 64), ink)
    for x in range(64):
        strength = max(0, 1-abs(x-31.5)/10)
        strength *= strength * (3-2*strength)
        for y in range(border):
            t = strength + (1-strength)*.34*(1-y/border)
            color = (255, round(191+57*t), round(71+141*t), 255)
            frame.putpixel((x,y), color)
            frame.putpixel((x,63-y), color)
    tile(i, frame)
atlas.save(here.parent/'src/main/resources/assets/binah_sigils/textures/fx/pillar_burst.png',optimize=True)
