"""Read-only OAuth and local ADB delivery. No passwords, cookies or tokens from installed apps."""
import argparse, base64, ctypes, datetime as dt, hashlib, http.server, json, os, re, secrets, shutil, subprocess, tempfile, time, urllib.error, urllib.parse as u, urllib.request as req, webbrowser
from pathlib import Path

ROOT=Path(os.environ.get('LOCALAPPDATA', str(Path.home()))) / 'HackBravia' / 'accounts'
REDIRECT='http://127.0.0.1:8765/callback'
TV='192.168.1.2:5555'
PACKAGE='com.hackbravia.home'
class ApiError(Exception): pass

def api(url, token=None, data=None):
    headers={'Accept':'application/json','User-Agent':'HackBravia/0.8.3'}
    if token: headers['Authorization']='Bearer '+token
    body=u.urlencode(data).encode() if data is not None else None
    if body is not None: headers['Content-Type']='application/x-www-form-urlencoded'
    for attempt in range(2):
        try:
            with req.urlopen(req.Request(url, data=body,headers=headers),timeout=20) as r:
                payload=r.read(8_000_001)
                if len(payload)>8_000_000: raise ApiError('Respuesta demasiado grande')
                return json.loads(payload)
        except urllib.error.HTTPError as e:
            if e.code==429 and attempt==0:
                try: delay=int(e.headers.get('Retry-After','5'))
                except ValueError: delay=5
                if delay<=30: time.sleep(max(delay,1));continue
            host = u.urlparse(url).hostname
            hints = {
                400: 'Comprueba el cliente registrado y vuelve a vincular si el permiso ha caducado.',
                401: 'Vuelve a vincular la cuenta para renovar el acceso.',
                403: 'Comprueba la API activa, la cuenta de prueba y sus permisos.',
                429: 'Se alcanzó el límite de solicitudes; vuelve a actualizar más tarde.',
            }
            raise ApiError(f"{host}: HTTP {e.code}. {hints.get(e.code, '')}".rstrip()) from None
        except (urllib.error.URLError, TimeoutError):
            raise ApiError('No se pudo contactar con el servicio. Comprueba Internet e inténtalo otra vez.') from None
    raise ApiError('Limite de solicitudes')

def dpapi(data, decrypt=False):
    # Windows DPAPI binds secrets to the current Windows user; never sent to the TV.
    if os.name!='nt': raise RuntimeError('La sincronizacion de cuentas requiere Windows')
    class Blob(ctypes.Structure):
        _fields_=[('size',ctypes.c_ulong),('ptr',ctypes.POINTER(ctypes.c_ubyte))]
    buf=ctypes.create_string_buffer(data); source=Blob(len(data),ctypes.cast(buf,ctypes.POINTER(ctypes.c_ubyte))); out=Blob()
    fn=ctypes.windll.crypt32.CryptUnprotectData if decrypt else ctypes.windll.crypt32.CryptProtectData
    fn.argtypes=[ctypes.POINTER(Blob),ctypes.c_void_p,ctypes.c_void_p,ctypes.c_void_p,ctypes.c_void_p,ctypes.c_ulong,ctypes.POINTER(Blob)]
    fn.restype=ctypes.c_int
    if not fn(ctypes.byref(source),None,None,None,None,1,ctypes.byref(out)):raise RuntimeError('No se pudo acceder al almacen protegido de Windows')
    try:return ctypes.string_at(out.ptr,out.size)
    finally:
        ctypes.windll.kernel32.LocalFree.argtypes=[ctypes.c_void_p];ctypes.windll.kernel32.LocalFree(out.ptr)

def atomic_write(path,data):
    path.parent.mkdir(parents=True,exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=path.parent,delete=False) as handle:
        temp=Path(handle.name)
        try:
            handle.write(data)
            handle.close()
            os.replace(temp,path)
        finally:
            handle.close()
            temp.unlink(missing_ok=True)

def save(kind,data):
    atomic_write(ROOT/(kind+'.dpapi'),dpapi(json.dumps(data).encode()))
def load(kind):
    p=ROOT/(kind+'.dpapi');return json.loads(dpapi(p.read_bytes(),True)) if p.is_file() else None

def authorize(kind,cfg):
    state=secrets.token_urlsafe(32); verifier=secrets.token_urlsafe(64); challenge=base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).decode().rstrip('=')
    auth='https://accounts.google.com/o/oauth2/v2/auth' if kind=='youtube' else 'https://accounts.spotify.com/authorize'
    params={'client_id':cfg['client_id'],'response_type':'code','redirect_uri':REDIRECT,'scope':'https://www.googleapis.com/auth/youtube.readonly' if kind=='youtube' else 'user-follow-read','state':state,'code_challenge':challenge,'code_challenge_method':'S256'}
    if kind=='youtube':params.update(access_type='offline',prompt='consent select_account')
    result={}
    class Handler(http.server.BaseHTTPRequestHandler):
        def log_message(self,*a):pass
        def do_GET(self):
            parts=u.urlparse(self.path);q=u.parse_qs(parts.query)
            if parts.path!='/callback' or q.get('state',[None])[0]!=state or result:
                self.send_error(400);return
            result['code']=q.get('code',[None])[0];result['error']=q.get('error',[None])[0]
            self.send_response(200);self.send_header('Content-Type','text/plain; charset=utf-8');self.end_headers();self.wfile.write('Puedes volver a HackBravia en el PC.'.encode())
    with http.server.ThreadingHTTPServer(('127.0.0.1',0 if kind=='youtube' else 8765),Handler) as server:
        redirect=f'http://127.0.0.1:{server.server_port}/callback'
        params['redirect_uri']=redirect
        server.timeout=1
        if not webbrowser.open(auth+'?'+u.urlencode(params)):
            raise ApiError('Windows no abrió el navegador. Comprueba el navegador predeterminado.')
        print('Autoriza la cuenta en el navegador (no en la TV).', flush=True)
        end=time.monotonic()+300
        while not result and time.monotonic()<end:server.handle_request()
    if not result.get('code'):raise ApiError('Autorizacion cancelada o caducada')
    body={'grant_type':'authorization_code','code':result['code'],'redirect_uri':redirect,'client_id':cfg['client_id'],'code_verifier':verifier}
    if kind=='youtube':body['client_secret']=cfg['client_secret']
    reply=api(token_url(kind),data=body)
    if not reply.get('access_token') or not reply.get('refresh_token'):
        raise ApiError('La plataforma no concedió acceso renovable. Repite la vinculación.')
    cfg = {**cfg, **reply};save(kind,cfg);return cfg

def token_url(kind):return 'https://oauth2.googleapis.com/token' if kind=='youtube' else 'https://accounts.spotify.com/api/token'
def refresh(kind,cfg):
    if not cfg or not cfg.get('refresh_token'):raise ApiError('No hay una cuenta vinculada con permiso de renovacion')
    data={'grant_type':'refresh_token','client_id':cfg['client_id'],'refresh_token':cfg['refresh_token']}
    if kind=='youtube':data['client_secret']=cfg['client_secret']
    reply=api(token_url(kind),data=data)
    if not reply.get('access_token'): raise ApiError('No se pudo renovar el acceso. Repite la vinculación.')
    cfg = {**cfg, **reply};save(kind,cfg);return cfg

def google_feed(token):
    base='https://www.googleapis.com/youtube/v3/'
    def get(path,**args):return api(base+path+'?'+u.urlencode(args),token)
    ids=set();page=''
    while True:
        r=get('subscriptions',part='snippet',mine='true',maxResults=50,**({'pageToken':page} if page else {}))
        ids.update(x['snippet']['resourceId']['channelId'] for x in r.get('items',[]) if x.get('snippet',{}).get('resourceId',{}).get('channelId'))
        page=r.get('nextPageToken');
        if not page:break
    items=[];missing=0
    ids=sorted(ids)
    for i in range(0,len(ids),50):
        r=get('channels',part='contentDetails',id=','.join(ids[i:i+50]),maxResults=50)
        missing+=len(ids[i:i+50])-len(r.get('items',[]))
        for channel in r.get('items',[]):
            uploads=channel.get('contentDetails',{}).get('relatedPlaylists',{}).get('uploads')
            if not uploads:missing+=1;continue
            try:r2=get('playlistItems',part='snippet,contentDetails,status',playlistId=uploads,maxResults=10)
            except ApiError as e:
                if 'HTTP 404' in str(e):missing+=1;continue
                raise
            for v in r2.get('items',[]):
                sn=v.get('snippet',{});cd=v.get('contentDetails',{});vid=cd.get('videoId','');date=cd.get('videoPublishedAt','');title=sn.get('title','')
                if v.get('status',{}).get('privacyStatus','public') != 'public': continue
                if not date or not re.fullmatch(r'[A-Za-z0-9_-]{11}',vid) or not title or title in ('Private video','Deleted video'):continue
                thumb=sn.get('thumbnails',{});image=(thumb.get('high') or thumb.get('medium') or {}).get('url','')
                items.append(dict(id=vid,title=title,detail=sn.get('videoOwnerChannelTitle',sn.get('channelTitle',''))+' · '+date[:16].replace('T',' ')+ ' UTC',date=date,url='https://www.youtube.com/watch?v='+vid,image=image))
    return items,f'{len(ids)} canales consultados; {missing} no disponibles. Hasta 10 ultimos por canal.'

def spotify_feed(token):
    base='https://api.spotify.com/v1/'
    def get(path,**args):return api(base+path+'?'+u.urlencode(args),token)
    artists=[];after=None
    while True:
        result=get('me/following',type='artist',limit=50,**({'after':after} if after else {}))['artists'];artists.extend(result.get('items',[]))
        after=result.get('cursors',{}).get('after')
        if not result.get('next') or not after:break
    items=[];today=dt.date.today();cutoff=today-dt.timedelta(days=60)
    partial=0
    for artist in artists:
        # Bounded initial pages, no claim of an exhaustive personalized Spotify playlist.
        for offset in (0,10):
            r=get('artists/'+artist['id']+'/albums',include_groups='album,single',market='ES',limit=10,offset=offset)
            for album in r.get('items',[]):
                date=album.get('release_date','');ident=album.get('id','')
                if album.get('release_date_precision')!='day' or not re.fullmatch(r'[A-Za-z0-9]+',ident):continue
                try: day=dt.date.fromisoformat(date)
                except ValueError:continue
                if not cutoff<=day<=today:continue
                art=album.get('images',[]);names=', '.join(a['name'] for a in album.get('artists',[])) or artist['name']
                items.append(dict(id=ident,title=album['name'],detail=names+' · '+date,date=date,url='https://open.spotify.com/album/'+ident,image=art[0]['url'] if art else ''))
            if not r.get('next'):break
            if offset==10:partial+=1
    return items,f'{len(artists)} artistas seguidos; lanzamientos de 60 dias; {partial} con mas paginas.'

def adb_path():
    candidates=[Path(os.environ.get(k,''))/'platform-tools'/'adb.exe' for k in ('ANDROID_HOME','ANDROID_SDK_ROOT') if os.environ.get(k)]
    candidates.append(Path(os.environ.get('LOCALAPPDATA',''))/'Android'/'Sdk'/'platform-tools'/'adb.exe')
    return str(next((p for p in candidates if p.is_file()),shutil.which('adb') or 'adb'))
def snapshot(kind,items,status):
    # Explicit fields keep credentials out of the display payload even if the API changes.
    unique={}
    fields=('id','title','detail','date','url','image')
    for item in sorted(items,key=lambda i:i['date'],reverse=True):
        unique.setdefault(item['id'],{name:item[name] for name in fields if name in item})
    return dict(schema=1,service=kind,updated=dt.datetime.now().strftime('%Y-%m-%d %H:%M'),
                status=status,items=list(unique.values())[:100])

def deliver_snapshot(kind,feed,tv):
    raw=json.dumps(feed,ensure_ascii=False).encode()
    adb=adb_path();subprocess.run([adb,'connect',tv],check=True,timeout=15)
    temporary=f'files/feed-{kind}-{secrets.token_hex(8)}.tmp'
    final=f'files/feed-{kind}.json'
    command=f'run-as {PACKAGE} sh -c "mkdir -p files && cat > {temporary} && mv {temporary} {final}"'
    subprocess.run([adb,'-s',tv,'shell','-T',command],input=raw,check=True,timeout=25)
    print(f"{kind}: {len(feed['items'])} elementos enviados. {feed['status']}")

def deliver(kind,items,status,tv):
    deliver_snapshot(kind,snapshot(kind,items,status),tv)

def read_google_client(path):
    try:
        if path.stat().st_size>64_000: raise ValueError()
        installed=json.loads(path.read_text(encoding='utf-8-sig'))['installed']
        client_id=installed['client_id'].strip()
        client_secret=installed['client_secret'].strip()
    except (OSError,ValueError,TypeError,KeyError,AttributeError):
        raise ApiError('El archivo no es un cliente OAuth de escritorio de Google.') from None
    if not client_id.endswith('.apps.googleusercontent.com') or not client_secret:
        raise ApiError('El cliente OAuth de escritorio está incompleto.')
    return dict(client_id=client_id,client_secret=client_secret)

def client_configuration(kind,args,existing):
    if kind=='youtube':
        if args.google_client_json: return read_google_client(args.google_client_json)
        candidates=list((Path.home()/'Downloads').glob('client_secret_*.json'))
        if not existing and len(candidates)==1:
            return read_google_client(candidates[0])
    elif args.spotify_client_id:
        if not re.fullmatch(r'[0-9a-f]{32}',args.spotify_client_id): raise ApiError('Client ID de Spotify no válido.')
        return dict(client_id=args.spotify_client_id)
    if existing: return existing
    if kind=='youtube':
        path=input('Ruta del JSON de Google OAuth de escritorio: ').strip().strip('"')
        if not path: raise ApiError('Falta el cliente de Google. Se puede importar el JSON oficial desde el PC.')
        return read_google_client(Path(path))
    client_id=input('Client ID de Spotify: ').strip()
    if not re.fullmatch(r'[0-9a-f]{32}',client_id): raise ApiError('Falta un Client ID válido de Spotify.')
    return dict(client_id=client_id)

def main():
    parser=argparse.ArgumentParser()
    actions=parser.add_mutually_exclusive_group()
    actions.add_argument('--refresh',action='store_true')
    actions.add_argument('--link',action='store_true')
    actions.add_argument('--deliver',action='store_true')
    parser.add_argument('--service',choices=['youtube','spotify'])
    parser.add_argument('--tv',default=TV)
    parser.add_argument('--local-only',action='store_true',help='Guarda el resultado en el PC sin conectar por ADB')
    parser.add_argument('--google-client-json',type=Path)
    parser.add_argument('--spotify-client-id')
    args=parser.parse_args()
    action='refresh' if args.refresh else 'deliver' if args.deliver else 'link'
    if args.link and not args.service: parser.error('--link necesita --service')
    if args.deliver and args.local_only: parser.error('--deliver envía a la TV')
    kinds=[args.service] if args.service else ['youtube','spotify']
    if not (args.refresh or args.link or args.deliver or args.service):
        choice=input('1 Vincular YouTube | 2 Vincular Spotify | 3 Actualizar ambas | 4 Salir: ').strip()
        if choice not in ('1','2','3'):return
        if choice=='3': action='refresh'
        else: kinds=['youtube' if choice=='1' else 'spotify']
    failed=False
    for kind in kinds:
        destination=ROOT/f'feed-{kind}.json'
        try:
            if action=='deliver':
                feed=json.loads(destination.read_bytes())
                if feed.get('schema')!=1 or feed.get('service')!=kind: raise ApiError('El archivo local no corresponde a esta cuenta.')
            else:
                config=load(kind)
                if action=='refresh':
                    if not config:
                        if args.service: raise ApiError('Cuenta sin vincular. Ejecuta VINCULAR-CUENTAS.cmd primero.')
                        print(f'{kind}: cuenta sin vincular.');continue
                    config=refresh(kind,config)
                else:
                    config=authorize(kind,client_configuration(kind,args,config))
                items,status=(google_feed if kind=='youtube' else spotify_feed)(config['access_token'])
                feed=snapshot(kind,items,status)
                atomic_write(destination,json.dumps(feed,ensure_ascii=False).encode())
                print(f"{kind}: {len(feed['items'])} elementos consultados. {status}")
            if not args.local_only: deliver_snapshot(kind,feed,args.tv)
        except FileNotFoundError:
            failed=True;print(f'{kind}: falta la consulta local o ADB. Comprueba la vinculación y el SDK.')
        except (subprocess.CalledProcessError,subprocess.TimeoutExpired):
            failed=True;print(f'{kind}: ADB no pudo entregar los datos. Conservados en el PC para reintentar.')
        except ApiError as error:
            failed=True;print(f'{kind}: {error}')
        except (OSError,ValueError,KeyError,RuntimeError) as error:
            failed=True;print(f'{kind}: fallo local ({type(error).__name__}). Comprueba la configuración y vuelve a intentarlo.')
    if failed:raise SystemExit(1)

if __name__=='__main__':main()
