"""Rebuild only the spell FX atlas using Python 3 and Pillow."""
from math import cos, sin, radians
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter

DEST = Path(__file__).resolve().parents[1] / 'src/main/resources/assets/binah_sigils/textures/fx/sigils.png'
S = 5
atlas = Image.new("RGBA", (1024, 768))
ink, sheen = '#060509', '#15121b'
warm, gold, light = '#dd8c17', '#ffca43', '#ffec9a'

def begin():
    global tile, d
    tile = Image.new("RGBA", (256*S, 256*S))
    d = ImageDraw.Draw(tile)

def point(v):
    return tuple(round((128+k)*S) for k in v)

def radial(a, r):
    return r*cos(radians(a)), r*sin(radians(a))

def poly(points, color):
    d.polygon([point(v) for v in points], fill=color)

def stroke(points, color, width):
    d.line([point(v) for v in points], fill=color, width=round(S*width), joint='curve')

def ring(r, color, width, lo=0, hi=360):
    radius = r+width/2
    d.arc([point((-radius,-radius)), point((radius,radius))], lo, hi, fill=color, width=round(width*S))

def band(r, width, border, lo=0, hi=360):
    ring(r, gold, width, lo, hi)
    cap = .42 if hi-lo < 360 else 0
    ring(r, ink, width-2*border, lo+cap, hi-cap)

def thorn(angle, radius, length, width, core=.76):
    x,y = radial(angle,radius)
    def diamond(l,w):
        u,v = radial(angle,l)
        i,j = radial(angle+90,w)
        return [(x+u,y+v),(x+i,y+j),(x-u,y-v),(x-i,y-j)]
    outer=diamond(length,width)
    poly(outer,gold)
    poly(outer[:3],light)
    poly(diamond(length*core,width*core),ink)

def save(n, glow=.23):
    # Keep the gold bloom outside the opaque core, even where the blades overlap.
    im = tile.resize((256,256), Image.Resampling.LANCZOS)
    surround = Image.new("RGBA", im.size, (255,166,19,0))
    surround.putalpha(im.getchannel('A').filter(ImageFilter.GaussianBlur(4)).point(lambda a:a*glow))
    surround.alpha_composite(im)
    atlas.paste(surround, (256*(n%4),256*(n//4)))

# Rotating hand seal and the inner orbit used while charging Pillar.
begin()
band(100,21,2.35)
band(82,8,1.35)
for a in range(0,360,45):
    ring(100, warm, 1.3, a+7,a+37)
    ring(109.5,light,1.6,a+8,a+26)
    thorn(a,101,22 if not a%90 else 15,10 if not a%90 else 8)
    for j in range(1,6):
        t=a+j*7.5
        stroke([radial(t,88),radial(t,96 if j==3 else 92)],gold,1.6)
save(0)

begin()
for a in (0,120,240):
    band(111,11,1.75,a+7,a+45)
    ring(107,light,1.5,a+51,a+108)
    v=[radial(a+k,100) for k in (0,120,240,360)]
    if a==0:
        stroke(v,gold,6.8)
        stroke(v,ink,4.6)
    thorn(a,105,19,9)
save(1)

begin()
for a in (138,41):
    for l,w,col in ((111,19,gold),(105,14.8,ink)):
        x,y=radial(a,l)
        u,v=radial(a+90,w)
        poly([(-x,-y),(u+x*.18,v+y*.18),(x,y),(-u*.76,-v*.76)],col)
    x,y=radial(a,109)
    u,v=radial(a+90,18)
    stroke([(u+x*.18,v+y*.18),(x,y)],light,1.5)
thorn(90,0,29,14)
for a in (-90,90):
    thorn(a,45,9,5,.65)
save(2)

begin()
poly([(0,-95),(32,-59),(24,63),(0,95),(-24,63),(-32,-59)],gold)
poly([(0,-89),(28,-57),(20,61),(0,87),(-20,61),(-28,-57)],ink)
poly([(0,-89),(28,-57),(0,-32),(-28,-57)],sheen)
stroke([(-30,-58),(0,-32),(30,-58)],gold,2.2)
stroke([(-30,-58),(0,-94),(30,-58)],light,1.8)
thorn(90,15,37,8)
for a in (0,180):
    thorn(a,46,19,8)
save(3)

def blade(half, skew, tip, filigree=False):
    # Taper the core more gently than the rim to retain a solid black spine at distance.
    def shape(l,w):
        return [(-l,tip),(-skew,-w*.94),(l,-tip),(skew,w*1.06)]
    outer=shape(124,half)
    poly(outer,warm)
    poly(outer[:3],light)
    poly(shape(122,half*.95),gold)
    poly(shape(117,half*.78),ink)
    if filigree:
        poly([(-105,-half*.5),(-40,-half-13),(67,-half-12),(-40,-half-9)],gold)
        poly([(-86,half+8),(43,half+16),(96,half*.55),(45,half+10)],gold)
        poly([(-65,-half-8),(-40,-half-13),(12,-half-12),(-40,-half-10)],light)
        poly([(45,half+16),(96,half*.55),(52,half+11)],light)

begin()
blade(54,16,5)
save(4)

# Blast and grip ring. Keep the centre transparent for the carried creature.
begin()
band(104,22,2.4)
ring(118,gold,1.5)
for a in range(0,360,15):
    ring(114,light,1.7,a+2,a+10)
    ring(85,gold,1.8,a+1,a+12)
    if a%45==0:
        thorn(a,101,23,7)
    else:
        stroke([radial(a,93),radial(a,100)],warm,1.6)
save(5)

begin()
thorn(90,0,116,76,.77)
save(6)

# The fan remapper in Visuals samples the 100-degree source sector at radii up to 122.
begin()
for r in range(48,100,2):
    ring(r,(6,5,9,round(138*((r-46)/54)**2)),2.3,220,320)
band(110,22,2.6,220,320)
ring(120,light,1.35,220,320)
ring(91,gold,1.45,220,320)
for a in range(225,320,5):
    if a%15==0:
        thorn(a,105,16,5.2,.71)
    else:
        stroke([radial(a,99),radial(a,106)],gold,1.6)
save(7,.25)

begin()
blade(44,13,12,True)
save(8)
begin()
thorn(90,0,112,83,.72)
save(9)
begin()
blade(48,4,0)
save(10)
begin()
blade(49,26,8)
save(11)
atlas.save(DEST, optimize=True)
