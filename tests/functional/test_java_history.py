import hashlib
import json
import uuid
from pathlib import Path
from urllib.request import Request, urlopen
from urllib.error import HTTPError
from test_java_auth import login, JAVA_URL
from test_secure_delivery import request, decode

JOBS = {'A':'960aaf5e-24eb-4e3a-bd33-e2c8f5a0596c','B':'b8a13990-a061-47fe-944a-60869fb1ad29'}
REF = {'A':'04_gaussian.png','B':'06_ups.png'}
USERS = {}
RESULTS = []

def check(name, ok):
    RESULTS.append(bool(ok))
    print(f'HIS-{len(RESULTS):02d} {name}: {"PASS" if ok else "FAIL"}', flush=True)

def get(path, label=None):
    headers = {'Cache-Control':'no-cache'}
    if label: headers['Authorization'] = 'Bearer ' + USERS[label]['token']
    try:
        with urlopen(Request(JAVA_URL + path, headers=headers), timeout=60) as r:
            return r.status, r.read(), {k.lower():v for k,v in r.headers.items()}
    except HTTPError as e:
        return e.code, e.read(), {k.lower():v for k,v in e.headers.items()}

def data(r):
    try: return json.loads(r[1])
    except (ValueError, UnicodeError): return None

def detail(job): return '/api/v1/jobs/' + job

def result(job): return detail(job) + '/result'

def valid_png(r, owner):
    expected = (Path('/workspace/gpu-service/assets/output') / REF[owner]).read_bytes()
    return (r[0] == 200 and r[2].get('content-type','').startswith('image/png')
            and 'no-store' in r[2].get('cache-control','')
            and r[2].get('x-content-type-options') == 'nosniff'
            and r[2].get('content-length') == str(len(r[1]))
            and hashlib.sha256(r[1]).digest() == hashlib.sha256(expected).digest())

def main():
    for label in ('A','B'):
        status, user = login(label)
        check('Login '+label, status == 200 and user is not None)
        if not user: return
        USERS[label] = user
    check('Identidades distintas', USERS['A']['id'] != USERS['B']['id'])
    for label, other in [('A','B'),('B','A')]:
        r = get('/api/v1/history', label); rows = data(r)
        check('Historial propio '+label, r[0]==200 and isinstance(rows,list) and bool(rows) and all(x['user_id']==USERS[label]['id'] for x in rows) and any(x['id']==JOBS[label] for x in rows) and 'no-store' in r[2].get('cache-control',''))
        r = get(detail(JOBS[label]), label); row = data(r)
        check('Detalle propio '+label, r[0]==200 and isinstance(row,dict) and row.get('id')==JOBS[label] and row.get('user_id')==USERS[label]['id'] and row.get('status')=='SUCCESS' and row.get('result_url')==result(JOBS[label]) and row.get('kernel_ms',-1)>=0 and 'no-store' in r[2].get('cache-control',''))
        check('Detalle ajeno '+label, get(detail(JOBS[other]),label)[0]==404)
        check('PNG propio '+label, valid_png(get(result(JOBS[label]),label),label))
        check('PNG privado ajeno '+label, get(result(JOBS[other]),label)[0]==404)
    for query in ('limit=0','limit=101','offset=-1','limit=abc'):
        check('Paginacion invalida '+query,get('/api/v1/history?'+query,'A')[0]==400)
    r=get('/api/v1/history?limit=1&offset=0','A')
    check('Pagina limitada',r[0]==200 and isinstance(data(r),list) and len(data(r))==1)
    r=get('/api/v1/history?limit=1&offset=100000','A')
    check('Pagina vacia',r[0]==200 and data(r)==[])
    check('UUID invalido',get(detail('invalid'),'A')[0]==400)
    missing=str(uuid.uuid4())
    check('Detalle inexistente',get(detail(missing),'A')[0]==404)
    check('Resultado inexistente',get(result(missing),'A')[0]==404)
    for path in ('/api/v1/history',detail(JOBS['A']),result(JOBS['A'])):
        check('Sin token '+path,get(path)[0]==401)
    # No modificar publicaciones preexistentes. Caption unica para limpieza segura.
    token=USERS['A']['token']; job=JOBS['A']; caption='HISTORY_TEST_'+str(uuid.uuid4())
    status, raw, _=request('GET','/rest/v1/posts?select=id&job_id=eq.'+job,token=token)
    clean=status==200 and decode(raw)==[]
    check('Sin publicacion previa',clean)
    if not clean: return
    path='/rest/v1/posts?job_id=eq.'+job+'&user_id=eq.'+USERS['A']['id']+'&caption=eq.'+caption
    try:
        status,raw,_=request('POST','/rest/v1/posts',token=token,payload={'user_id':USERS['A']['id'],'job_id':job,'caption':caption},extra_headers={'Prefer':'return=representation'})
        check('Publicacion temporal',status==201)
        check('B descarga publicacion A',valid_png(get(result(job),'B'),'A'))
        check('Detalle sigue privado',get(detail(job),'B')[0]==404)
    finally:
        status,raw,_=request('DELETE',path,token=token,extra_headers={'Prefer':'return=representation'})
        check('Eliminar publicacion temporal',status in (200,204))
        status,raw,_=request('GET','/rest/v1/posts?select=id&job_id=eq.'+job,token=token)
        check('Publicacion eliminada',status==200 and decode(raw)==[])
    check('Revocacion inmediata B',get(result(job),'B')[0]==404)
    check('A conserva acceso',valid_png(get(result(job),'A'),'A'))

if __name__=='__main__':
    try: main()
    except Exception as e:
        print('ERROR:',type(e).__name__)
        RESULTS.append(False)
    print(f'TOTAL: {sum(RESULTS)}/{len(RESULTS)} PASS')
    raise SystemExit(0 if len(RESULTS)==33 and all(RESULTS) else 1)
