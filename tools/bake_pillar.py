"""Bake the supplied Blockbench 06 pillar.flight project. Run with python tools/bake_pillar.py MODEL_DIR."""
import base64
import json
import math
import struct
import sys
from collections import Counter
from io import BytesIO
from pathlib import Path

from PIL import Image

ASSETS = Path(__file__).resolve().parents[1] / 'src/main/resources/assets/binah_sigils'
FRAMES, FPS = 36, 60


def read_textures(folder, project):
    sizes = [(2048, 2048), (224, 120), (800, 216), (800, 216), (800, 144)]
    assert len(project['textures']) == len(sizes)
    images = []
    for i, (entry, size) in enumerate(zip(project['textures'], sizes)):
        assert int(entry['id']) == i and (entry['uv_width'], entry['uv_height']) == size
        raw = base64.b64decode(entry['source'].split(',', 1)[1])
        assert raw == (folder/'textures'/entry['name']).read_bytes(), entry['name']
        img = Image.open(BytesIO(raw))
        assert img.size == (size[0], size[1] * (FRAMES if i else 1))
        assert img.mode == ('RGBA' if i else 'RGB')
        if not i:
            body = raw
        else:
            images.append(img)
    wave, *runes = images
    # Tiling avoids GPU size limits on the original 4320- and 7776-pixel tall strips.
    waves = Image.new('RGBA', (3*224, 12*120))
    glow = Image.new('RGBA', (3*800, 4*576))
    for f in range(FRAMES):
        waves.paste(wave.crop((0, f*120, 224, (f+1)*120)), (f%3*224, f//3*120))
        # The three rune sheets each contain three identical runs of 12 frames.
        # Check every pixel before sharing slots in the runtime atlas.
        for i, src in enumerate(runes):
            h = src.height//FRAMES
            part = src.crop((0, f*h, 800, (f+1)*h))
            x, y = f%3*800, (f%12)//3*576 + i*216
            if f < 12:
                glow.paste(part, (x, y))
            else:
                assert part.tobytes() == glow.crop((x,y,x+800,y+h)).tobytes()
    return body, glow, waves


def sample_keys(keys, frame, incoming):
    # A double key has two distinct poses at the same instant. The end of the
    # previous interval uses the first pose. The next interval starts at the last.
    if frame in keys:
        return keys[frame][0 if incoming else -1]
    lo = max(k for k in keys if k < frame)
    hi = min(k for k in keys if k > frame)
    t = (frame-lo)/(hi-lo)
    return tuple(a + (b-a)*t for a,b in zip(keys[lo][-1], keys[hi][0]))


def track(bone, animation):
    channels = {name:{} for name in ('position','rotation','scale')}
    animator = animation['animators'][bone['uuid']]
    assert animator['name'] == bone['name'] and animator['type']=='bone'
    for k in animator['keyframes']:
        assert k['interpolation']=='linear'
        f = round(k['time']*FPS)
        assert abs(f-k['time']*FPS)<1e-5 and 0 <= f <= FRAMES
        keys = channels[k['channel']]
        assert f not in keys and 1 <= len(k['data_points']) <= 2
        keys[f] = [tuple(float(p[a]) for a in 'xyz') for p in k['data_points']]
    for keys in channels.values():
        assert keys[0][-1] == keys[FRAMES][0]
    data = bytearray()
    for f in range(FRAMES):
        for incoming in (False, True):
            pos, rot, scale = (sample_keys(k, f + int(incoming), incoming) for k in channels.values())
            assert pos[:2]==rot[:2]==(0,0) and scale[0]==scale[1] and min(scale)>0
            # Mesh vertices are local to the moving bone. Parent pivots must not be added twice.
            z = (bone['origin'][2]+pos[2])/16
            data += struct.pack('>4f',z,math.radians(rot[2]),scale[0],scale[2])
    return data


def quads(mesh, material):
    assert mesh['type']=='mesh' and not any(mesh['rotation']) and mesh['origin'][:2]==[0,16]
    vertices = mesh['vertices']
    data = bytearray()
    edges = Counter()
    for face in mesh['faces'].values():
        ids = face['vertices']
        assert face['texture']==material and len(ids) in (3,4)
        edges.update(zip(ids,ids[1:]+ids[:1]))
        for key in ids + [ids[-1]]*(4-len(ids)):
            x,y,z = vertices[key]
            u,v = face['uv'][key]
            if material == 0:
                u,v = u/2048, v/2048
            elif material == 1:
                u,v = u/(3*224), v/(12*120)
            else:
                u,v = u/(3*800), (v+(material-2)*216)/(4*576)
            assert 0 <= u <= 1 and 0 <= v <= 1
            data += struct.pack('>5f',x/16,y/16,z/16,u,v)
    if material <= 1:
        assert all(edges[b,a]==n for (a,b),n in edges.items())
    return data


def bake(folder):
    project = json.loads((folder/'Binah_Pillar_06.bbmodel').read_bytes())
    assert project['model_identifier']=='binah_pillar'
    animation, = project['animations']
    assert (animation['name'],animation['loop'],animation['snapping'],animation['length']) == ('pillar.flight','loop',FPS,.6)
    body, glow, waves = read_textures(folder,project)
    meshes = {m['uuid']:m for m in project['elements']}
    pillar, rings, shards, lights = project['outliner']
    assert len(meshes)==10 and len(animation['animators'])==6
    assert all(g['origin']==[0,16,0] and not any(g['rotation']) for g in project['outliner'])
    static = [meshes[key] for key in pillar['children'] + lights['children']]
    assert [len(m['faces']) for m in static] == [120,3,3,2]
    assert all(m['origin']==[0,16,0] for m in static)
    # BPM2: header, body, eight rune faces, then three pairs of independently animated meshes.
    # Each animated mesh contains 36 (start,end) pose pairs followed by its own quads.
    binary = bytearray(struct.pack('>4sI',b'BPM2',FRAMES))
    for mesh, material in zip(static,(0,2,3,4)):
        binary += quads(mesh,material)
    for group in (rings,shards):
        assert len(group['children'])==3
    for i in range(3):
        for group, prefix, faces in ((rings,'Wave',662),(shards,'Shards',184)):
            bone = group['children'][i]
            name, = bone['children']
            m = meshes[name]
            assert bone['name']==f'{prefix}_{i+1}' and not any(bone['rotation'])
            assert bone['origin']==m['origin'] and len(m['faces'])==faces
            binary += track(bone,animation)
            binary += quads(m,1)
    assert len(binary)==8+2666*4*5*4+6*36*8*4
    model = ASSETS/'models/entity/pillar.bin'
    model.parent.mkdir(parents=True,exist_ok=True)
    textures = ASSETS/'textures/entity'
    textures.mkdir(parents=True,exist_ok=True)
    model.write_bytes(binary)
    (textures/'pillar.png').write_bytes(body)
    glow.save(textures/'pillar_glow.png')
    waves.save(textures/'wave_shatter.png')
    print(f'BPM2: {len(meshes)} meshes, 2666 quads, 6 bones, 36 frames, {len(binary)} bytes')


if __name__=='__main__':
    bake(Path(sys.argv[1]))
