"""Begin a named release once, then build and verify it. Same release id = retry."""
import argparse,json,re,subprocess,os
from pathlib import Path
from zipfile import ZipFile
from hashlib import sha256
root=Path(__file__).resolve().parents[1]

def begin(folder,key,override=None):
    state=folder/'release.json';version=folder/'VERSION'
    info=json.loads(state.read_text('utf8')); history=info['history']
    if key in history and info['current']!=key: raise ValueError('Retired release id')
    prev=history[info['current']]
    if override and not re.fullmatch(r'\d+\.\d+\.\d+',override): raise ValueError('Expected x.y.z')
    if key!=info['current']:
        major,minor,patch=prev.split('.')
        candidate=override or f'{major}.{minor}.{int(patch)+1}'
        if candidate in history.values(): raise ValueError('Version already published')
        info['current']=key;history[key]=candidate
    elif override and override!=prev: raise ValueError('Use a new release id for an explicit version change')
    tmp=state.with_suffix('.tmp');tmp.write_text(json.dumps(info,indent=2,ensure_ascii=False)+'\n',encoding='utf8');tmp.replace(state)
    version.write_text(history[key]+'\n',encoding='ascii');return history[key]

def verify(jar,v):
    if jar.name!='BinahSigils-1.20.1-'+v+'.jar':raise ValueError(jar)
    with ZipFile(jar) as z:
        if z.testzip():raise ValueError('Corrupt JAR')
        if b'Mozilla Public License Version 2.0' not in z.read('LICENSE') or b'license="MPL-2.0"' not in z.read('META-INF/mods.toml'):raise ValueError('License')
        toml=z.read('META-INF/mods.toml').decode().split('[[mods]]')[1].split('[[dependencies.')[0]
        for k,t in dict(version=v,modId='binah_sigils',authors='EsKaler, ChatGPT',displayName='BinahSigils').items():
            if f'{k}="{t}"' not in toml.splitlines():raise ValueError(k)
        if 'Implementation-Version: '+v not in z.read('META-INF/MANIFEST.MF').decode().splitlines():raise ValueError('Manifest')
    return sha256(jar.read_bytes()).hexdigest()
if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('release_id');p.add_argument('--version');p.add_argument('--verify-only',action='store_true');args=p.parse_args()
    if args.verify_only:
        info=json.loads((root/'release.json').read_text('utf8'));v=(root/'VERSION').read_text().strip()
        if args.release_id!=info['current'] or info['history'][args.release_id]!=v:raise ValueError('Wrong release')
    else:
        v=begin(root,args.release_id,args.version)
        subprocess.run([str(root/('gradlew.bat' if os.name=='nt' else 'gradlew')),'build'],cwd=root,check=True)
    jar=root/'build/libs'/f'BinahSigils-1.20.1-{v}.jar';print(jar,verify(jar,v))
