"""Personal artwork pack for HackBravia v0.8.5+. No APK or settings changes."""
import collections, getpass, hashlib, io, json, os, re, shutil, subprocess, sys, time, unicodedata
from pathlib import Path
from urllib.parse import urlencode, urlparse, urljoin
from html import unescape
from urllib.request import Request, urlopen
from urllib.error import HTTPError
try:
    from PIL import Image, ImageOps, ImageDraw
except ImportError:
    print('Falta Pillow. Instalarlo en el Python del PC (no en la TV): py -3 -m pip install Pillow')
    sys.exit(2)

ROOT = Path(__file__).resolve().parent
BASE = ROOT / 'app/src/main/assets/keyart'
OUT = ROOT / 'coleccion-local'
OUT.mkdir(exist_ok=True)
TARGET, LIMIT = 100, 150
MAX_BYTES = 16 * 1024 * 1024
UA = 'HackBravia/0.8.5 (personal artwork collection)'
TV = '192.168.1.2:5555'
REMOTE = '/sdcard/Android/data/com.hackbravia.home/files/keyart'
records, fingerprints, hashes, urls = [], [], set(), set()

def fetch(url, headers=None, cap=MAX_BYTES):
    if urlparse(url).scheme != 'https': raise ValueError('URL no HTTPS')
    for i in range(3):
        try:
            with urlopen(Request(url, headers={'User-Agent':UA, **(headers or {})}), timeout=20) as r:
                data=r.read(cap+1)
            if len(data)>cap: raise ValueError('Archivo demasiado grande')
            return data
        except HTTPError as e:
            if e.code not in (429, 502, 503, 504) or i==2: raise
            time.sleep(2**i+1)

def api(url, headers=None):
    return json.loads(fetch(url, headers))

def digest(data): return hashlib.sha256(data).hexdigest()
def fingerprint(im):
    p=list(im.convert('L').resize((9,8), Image.Resampling.LANCZOS).getdata())
    return sum((p[y*9+x]>p[y*9+x+1]) << (y*8+x) for y in range(8) for x in range(8))
def close(a,b): return (a^b).bit_count() <= 5

def normal(s):
    s=unicodedata.normalize('NFKD',s).casefold().replace('½','1/2')
    return ''.join(c for c in s if c.isalnum() and not unicodedata.combining(c))

def save_catalog():
    p=OUT/'catalog.json'; t=p.with_suffix('.tmp')
    t.write_text(json.dumps(records,ensure_ascii=False,indent=2),encoding='utf-8'); t.replace(p)

def keep(data, title, source, url='', filename=None, base=False, group=''):
    if len(records)>=TARGET: return False
    try:
        raw=digest(data)
        if raw in hashes: return False
        with Image.open(io.BytesIO(data)) as original:
            w,h=original.size
            if max(w,h)>10000 or w*h>50_000_000: return False
            ratio=w/h
            if not 1.4<=ratio<=2.15: return False
            k=min(w//16,h//9,120)
            if k<(60 if base else 80): return False
            im=ImageOps.exif_transpose(original).convert('RGB')
            if im.size!=(w,h): return False
            # Crop instead of stretch. Never upscale. 1920x1080 maximum.
            im=ImageOps.fit(im,(16*k,9*k),Image.Resampling.LANCZOS)
            fp=fingerprint(im)
            if any(close(fp,f) for f in fingerprints): return False
            out=io.BytesIO(); im.save(out,'JPEG',quality=87,optimize=True)
            blob=out.getvalue()
            if len(blob)>1024*1024:
                out=io.BytesIO(); im.save(out,'JPEG',quality=78,optimize=True); blob=out.getvalue()
            if base:
                if w*9!=h*16: return False
                blob=data
            sha=digest(blob)
            name=filename if base else 'hb100_'+sha[:20]+'.jpg'
            if not re.fullmatch(r'[A-Za-z0-9_]+\.jpg',name): return False
            (OUT/name).write_bytes(blob)
            records.append(dict(file=name,title=title[:120],source=source,url=url,width=im.width,height=im.height,sha256=sha,approvedFullscreen=True,group=group or title))
            fingerprints.append(fp); hashes.update((raw,sha)); urls.add(url)
            save_catalog()
            print(f'[{len(records):03}/{TARGET}] {title} ({im.width}x{im.height})',flush=True)
            return True
    except (OSError,ValueError,Image.DecompressionBombError): return False

def attempt(url,title,source,group=''):
    if not url or url in urls or len(records)>=TARGET: return False
    urls.add(url)
    try: return keep(fetch(url),title,source,url,group=group)
    except Exception as e:
        print(f'  Omitida {title}: {type(e).__name__}',flush=True); return False

def count(group): return sum(x.get('group')==group for x in records)

def valid_name_year(show,title,year):
    names=[show.get('name',''),show.get('original_name',''),show.get('title',''),show.get('original_title','')]
    y=str(show.get('premiered') or show.get('first_air_date') or show.get('release_date') or '')[:4]
    aliases={'ranma12':{'ranma','ranma12'},'onepunchman':{'onepunchman'},'demonslayerkimetsunoyaiba':{'demonslayerkimetsunoyaiba','kimetsunoyaiba','demonslayer'},'attackontitan':{'attackontitan','shingekinokyojin'},'fistofthenorthstar':{'fistofthenorthstar','hokutonoken'},'sailormoon':{'sailormoon','bishoujosenshisailormoon','prettysoldiersailormoon'}}
    wanted=aliases.get(normal(title),{normal(title)})
    return y==str(year) and any(normal(n) in wanted for n in names)

def maze(title,year,quota):
    group=f'{title} ({year})'
    if count(group)>=quota: return
    try:
        found=api('https://api.tvmaze.com/search/shows?'+urlencode({'q':title}))
        time.sleep(.55)
        show=next((x['show'] for x in found if valid_name_year(x['show'],title,year) and x['show'].get('type')=='Animation'),None)
        if not show: return
        images=api(f'https://api.tvmaze.com/shows/{show["id"]}/images'); time.sleep(.55)
        for entry in images:
            if count(group)>=quota or len(records)>=TARGET: break
            if entry.get('type') not in ('background','banner'): continue
            o=entry.get('resolutions',{}).get('original',{})
            attempt(o.get('url'),title+' · arte de catálogo','TVmaze · '+show.get('url',''),group)
        # Episode stills are a fallback, not promotional illustrations. Spread the
        # sample across the series; never fill one quota from adjacent frames.
        if count(group)<quota and len(records)<TARGET:
            eps=api(f'https://api.tvmaze.com/shows/{show["id"]}/episodes'); time.sleep(.55)
            if eps:
                stride=max(1,len(eps)//12)
                for ep in eps[::stride][:12]:
                    if count(group)>=quota or len(records)>=TARGET: break
                    attempt((ep.get('image') or {}).get('original'),title+' · fotograma','TVmaze · '+ep.get('url',''),group)
    except Exception as e: print('  TVmaze:',title,type(e).__name__)

def tmdb(kind,title,year,quota,token):
    group=f'{title} ({year})'
    if count(group)>=quota: return
    kind=kind.lower(); header={'Authorization':'Bearer '+token} if len(token)>40 else {}
    def request(path,params):
        if not header: params={**params,'api_key':token}
        return api('https://api.themoviedb.org/3/'+path+'?'+urlencode(params),header)
    try:
        found=request('search/'+kind,{'query':title,'year' if kind=='movie' else 'first_air_date_year':year,'include_adult':'false'})
        item=next((x for x in found.get('results',[]) if valid_name_year(x,title,year) and 16 in x.get('genre_ids',[]) and not x.get('adult')),None)
        if not item: return
        backdrops=request(f'{kind}/{item["id"]}/images',{'include_image_language':'null,en,ja'}).get('backdrops',[])
        backdrops.sort(key=lambda x:(x.get('iso_639_1') is not None,-x.get('vote_count',0),-x.get('vote_average',0)))
        for b in backdrops:
            if len(records)>=TARGET or count(group)>=quota: break
            if not b.get('file_path') or b.get('width',0)<1280 or b.get('height',0)<720: continue
            attempt('https://image.tmdb.org/t/p/original'+b['file_path'], title+' · arte de catálogo',f'TMDB · https://www.themoviedb.org/{kind}/{item["id"]}',group)
    except HTTPError as e:
        if e.code in (401,403): raise RuntimeError('Credencial TMDB no autorizada') from None
        print('  TMDB:',title,e.code)
    except Exception as e: print('  TMDB:',title,type(e).__name__)

def ghibli():
    # Official public still galleries, at most 3 per film; not a substitute for manga.
    films={'mononoke':'Princess Mononoke','nausicaa':'Nausicaä','laputa':'Castle in the Sky',
           'chihiro':'Spirited Away','howl':'Howl’s Moving Castle','porco':'Porco Rosso',
           'totoro':'My Neighbor Totoro','majo':'Kiki’s Delivery Service',
           'kaguyahime':'The Tale of the Princess Kaguya','kaze':'The Wind Rises',
           'onyourmark':'On Your Mark','marnie':'When Marnie Was There'}
    for slug,title in films.items():
        if len(records)>=TARGET: break
        group='Ghibli '+title
        if count(group)>=3: continue
        page='https://www.ghibli.jp/works/'+slug+'/'
        try:
            html=unescape(fetch(page,cap=4*1024*1024).decode('utf-8','replace'))
            links=list(dict.fromkeys(urljoin(page,m) for m in re.findall(r'(?:https://[^\s"<>]+)?/gallery/'+re.escape(slug)+r'\d+\.jpg',html,re.I)))
            # Select spaced frames, not three successive cuts.
            if links:
                stride=max(1,len(links)//8)
                for url in links[::stride]:
                    if count(group)>=3 or len(records)>=TARGET: break
                    if urlparse(url).hostname in ('www.ghibli.jp','ghibli.jp'):
                        attempt(url,title+' · fotograma oficial','Studio Ghibli · '+page,group)
        except Exception as e: print('  Ghibli:',title,type(e).__name__)

def shirow_gallery():
    # Original drawings from the exhibition press gallery, not the animated film.
    # Use the actual image URL present in each page; never synthesize an image path.
    from html.parser import HTMLParser
    class Extract(HTMLParser):
        def __init__(self): super().__init__(); self.links=[]
        def handle_starttag(self,tag,attrs):
            a=dict(attrs)
            for k in ('src','data-src','href','content'):
                u=a.get(k) or ''
                if 'storage.mantan-web.jp/' in u and '/20250228dog00m200025000c/' in u: self.links.append(u)
    for i in range(1,12):
        if len(records)>=TARGET: break
        page=f'https://en.mantan-web.jp/e_article/20250228dog00m200025000c/photopage/{i:03}.html'
        try:
            parser=Extract(); parser.feed(fetch(page,cap=4*1024*1024).decode('utf-8','replace'))
            for u in dict.fromkeys(parser.links):
                if attempt(urljoin(page,u),'Masamune Shirow · original de la exposición','MANTANWEB · '+page,'Shirow original'): break
        except Exception as e: print('  Shirow:',type(e).__name__)

def contact_sheet():
    for i in range(0,len(records),30):
        part=records[i:i+30]; sheet=Image.new('RGB',(1000,((len(part)+3)//4)*166),'#161820'); d=ImageDraw.Draw(sheet)
        for j,r in enumerate(part):
            x=j%4*250; y=j//4*166
            with Image.open(OUT/r['file']) as im: sheet.paste(ImageOps.contain(im,(244,137)),(x+3,y))
            label=(str(i+j+1)+'. '+r['title'])[:38].encode('latin1','replace').decode('latin1')
            d.text((x+3,y+140),label,fill='white')
        sheet.save(OUT/f'vista_{i//30+1:02}.jpg',quality=90)

def runadb(adb,*args,check=True):
    return subprocess.run([adb,'-s',TV,*args],check=check,capture_output=True,text=True,encoding='utf-8',errors='replace')

def deploy():
    sdk=Path(os.environ.get('LOCALAPPDATA',''))/'Android/Sdk/platform-tools/adb.exe'
    adb=shutil.which('adb') or (str(sdk) if sdk.exists() else None)
    if not adb:
        p=subprocess.run(['powershell.exe','-NoProfile','-Command','(Get-Process adb -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty Path)'],capture_output=True,text=True)
        adb=p.stdout.strip()
    if not adb: raise RuntimeError('ADB no encontrado')
    subprocess.run([adb,'connect',TV],check=True)
    if runadb(adb,'get-state').stdout.strip()!='device': raise RuntimeError('TV desconectada')
    package=runadb(adb,'shell','dumpsys','package','com.hackbravia.home').stdout
    ver=re.search(r'versionCode=(\d+)',package)
    if not ver or int(ver[1])<14: raise RuntimeError('Se requiere HackBravia v0.8.5 o superior')
    total=sum((OUT/r['file']).stat().st_size for r in records)
    disk=runadb(adb,'shell','df','-k','/sdcard').stdout
    print(disk); print(f'Colección: {total/1024/1024:.1f} MiB')
    lines=disk.strip().splitlines(); cols=lines[-1].split() if len(lines)>1 else []
    if len(cols)<5 or not cols[3].isdigit() or int(cols[3])*1024<total+64*1024*1024:
        raise RuntimeError('No se puede confirmar espacio libre suficiente (reserva 64 MiB)')
    # Keep any existing external catalog entries and images; no deletes.
    old=runadb(adb,'shell','cat',REMOTE+'/catalog.json',check=False)
    merged={r['file']:dict(file=r['file'],title=r['title'],approvedFullscreen=True) for r in records}
    if old.returncode==0 and old.stdout.strip():
        (OUT/'catalog-tv-anterior.json').write_text(old.stdout,encoding='utf-8')
        prior=json.loads(old.stdout)
        for r in prior:
            f=r.get('file',''); t=r.get('title','')
            if re.fullmatch(r'[A-Za-z0-9_.-]+\.(jpg|jpeg|png|webp)',f,re.I) and t and r.get('approvedFullscreen') and f not in merged:
                if len(merged)>=LIMIT: raise RuntimeError('El catálogo previo supera el límite combinado; no se ha modificado la TV')
                merged[f]=dict(file=f,title=t[:120],approvedFullscreen=True)
    small=json.dumps(list(merged.values()),ensure_ascii=False,separators=(',',':')).encode('utf-8')
    if len(small)>=65536: raise RuntimeError('Catálogo demasiado grande para el lector Android')
    if input('Pulsa S para copiar SOLO las imágenes a la TV (sin instalar APK): ').strip().upper()!='S': return
    runadb(adb,'shell','mkdir','-p',REMOTE)
    for r in records: runadb(adb,'push',str(OUT/r['file']),REMOTE+'/'+r['file'])
    temp=OUT/'catalog-android.json'; temp.write_bytes(small)
    runadb(adb,'push',str(temp),REMOTE+'/catalog.pending.json')
    runadb(adb,'shell','mv',REMOTE+'/catalog.pending.json',REMOTE+'/catalog.json')
    print('Colección copiada. HackBravia la leerá en su siguiente actualización de portadas. No se ha abierto HOME ni reiniciado la TV.')

def main():
    # Existing verified bundled pack, no code or accounts touched.
    for r in json.loads((BASE/'catalog.json').read_text(encoding='utf-8')):
        keep((BASE/r['file']).read_bytes(),r['title'],r['source'],r.get('url',''),r['file'],True)
    # Reuse completed downloads from earlier runs (not just URL candidates).
    # Prior catalog is separate from the per-image checkpoint overwritten above.
    for r in old_records:
        p=OUT/r['file']
        if p.is_file() and r['file'].startswith('hb100_'):
            try:
                blob=p.read_bytes()
                if digest(blob)!=r.get('sha256') or digest(blob) in hashes: continue
                with Image.open(io.BytesIO(blob)) as im:
                    w,h=im.size
                    if w*9!=h*16 or w<1280 or w>1920: continue
                    fp=fingerprint(im)
                if any(close(fp,f) for f in fingerprints): continue
                if len(records)>=TARGET: break
                records.append(r); fingerprints.append(fp); hashes.add(digest(blob)); urls.add(r.get('url','')); save_catalog()
            except (OSError,ValueError): continue
    # Add private scans/artwork supplied locally, without pretending adaptations are manga.
    local=ROOT/'manga-original-local'; local.mkdir(exist_ok=True)
    for p in sorted(local.iterdir()):
        if p.is_file() and p.suffix.lower() in ('.jpg','.jpeg','.png','.webp') and p.stat().st_size<=MAX_BYTES:
            keep(p.read_bytes(),p.stem.replace('_',' '),'Archivo privado aportado por el usuario',group='Manga original local')
    shirow_gallery()
    # Candidate URLs from v0.8.5; their source attribution is not independently guaranteed.
    for r in json.loads((ROOT/'portadas-candidatas.json').read_text(encoding='utf-8')):
        if r['id'].startswith(('shirow_','berserk_','hokuto_')):
            # Keep genuine-source manga candidates separate from anime adaptations.
            if r['id'] in ('berserk_eclipse',): continue
            attempt(r['url'],r['title']+' · por revisar',r['source']+' (atribución por revisar)')
    rows=[line.split('|') for line in (ROOT/'portadas-100-titulos.tsv').read_text(encoding='utf-8').splitlines() if line and not line.startswith('#')]
    token=os.environ.get('TMDB_TOKEN','').strip()
    if not token:
        print('TMDB permite consultar varias imágenes panorámicas por título. Es opcional; Enter usa las fuentes públicas.')
        token=getpass.getpass('Token de lectura o API key TMDB (no se guarda): ').strip()
    for kind,title,year,quota in rows:
        if len(records)>=TARGET: break
        quota=int(quota)
        if token:
            try: tmdb(kind,title,year,quota,token)
            except RuntimeError as e: print(e); token=''
        if kind=='TV' and len(records)<TARGET: maze(title,year,quota)
    for r in json.loads((ROOT/'portadas-candidatas.json').read_text(encoding='utf-8')):
        if len(records)>=TARGET: break
        if not r['id'].startswith(('shirow_','berserk_','hokuto_')):
            attempt(r['url'],r['title']+' · por revisar',r['source']+' (atribución por revisar)')
    if len(records)<TARGET: ghibli()
    save_catalog(); contact_sheet()
    print(f'Archivos únicos que superaron los filtros: {len(records)}/{TARGET}. Vistas previas en {OUT}')
    if len(records)<TARGET:
        print('No se han alcanzado 100. No se copiará nada a la TV. Puedes volver a ejecutar con TMDB o añadir ilustraciones locales.')
        return 1
    print('Revisa las hojas vista_*.jpg: las dimensiones se han comprobado, la estética y autoría requieren revisión visual.')
    deploy(); return 0

if __name__=='__main__':
    try:
        old_records=json.loads((OUT/'catalog.json').read_text(encoding='utf-8')) if (OUT/'catalog.json').exists() else []
        sys.exit(main())
    except (KeyboardInterrupt,EOFError): sys.exit(1)
    except Exception as e: print('Error:',e); sys.exit(1)
