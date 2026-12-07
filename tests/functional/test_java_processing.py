"""UPSGlam: pruebas HTTP reales. Ejecutar solo en entorno de pruebas aislado."""
import hashlib
import json
import math
import sys
import time
import uuid
from pathlib import Path
from urllib.request import Request, urlopen
from urllib.error import HTTPError
from datetime import datetime, timezone
from test_java_auth import login, JAVA_URL
from test_secure_delivery import request, decode, download, denied

ROOT = Path('/workspace')
ASSETS = ROOT / 'gpu-service/assets'
FILTERS = dict(zip(('mean','sharpen','laplacian','gaussian','sepia','ups'),
                   ('01_mean.png','02_sharpen.png','03_laplacian.png','04_gaussian.png','05_sepia.png','06_ups.png')))
RESULTS = []
CREATED = []
BASELINE = {}

def sha(data):
    return hashlib.sha256(data).hexdigest()

def check(n, description, passed, **detail):
    result = dict(test=f'PROC-{n:02}', description=description, result='PASS' if passed else 'FAIL', detail=detail)
    RESULTS.append(result)
    print(json.dumps(result, ensure_ascii=False), flush=True)
    return bool(passed)

def require(condition, message):
    if not condition:
        raise RuntimeError(message)

def rows(table, query='', user=None):
    status, raw, _ = request('GET', '/rest/v1/'+table+'?select=*'+query,
                             admin=user is None, token=None if user is None else user['token'])
    data = decode(raw)
    require(status == 200 and isinstance(data,list), 'Consulta de tabla fallida: '+table)
    return data

def post_image(token, fields, image=None, mime='image/jpeg', filename='original.jpg'):
    boundary = uuid.uuid4().hex
    chunks = []
    if image is not None:
        chunks += [f'--{boundary}\r\nContent-Disposition: form-data; name="image"; filename="{filename}"\r\nContent-Type: {mime}\r\n\r\n'.encode(), image, b'\r\n']
    for name, value in fields:
        chunks += [f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"\r\n\r\n{value}\r\n'.encode()]
    chunks.append(f'--{boundary}--\r\n'.encode())
    headers = {'Content-Type': 'multipart/form-data; boundary='+boundary, 'Accept':'application/json'}
    if token is not None:
        headers['Authorization'] = 'Bearer '+token
    start = time.perf_counter()
    req = Request(JAVA_URL+'/api/v1/process', data=b''.join(chunks), headers=headers, method='POST')
    try:
        with urlopen(req, timeout=240) as r:
            status, raw, hdr = r.status, r.read(), r.headers
    except HTTPError as e:
        status, raw, hdr = e.code, e.read(), e.headers
    return status, decode(raw), hdr, (time.perf_counter()-start)*1000

def remember(body, user):
    if not isinstance(body,dict) or not body.get('job_id'):
        return
    jid = str(uuid.UUID(body['job_id']))
    if jid not in BASELINE.get('processing_jobs',set()) and (jid,user['id']) not in CREATED:
        CREATED.append((jid,user['id']))
        print('JOB_TRACKED', jid, user['id'], flush=True)

def success(user, filt, original):
    status, body, headers, elapsed = post_image(user['token'], [('filter',filt)], original)
    remember(body,user)
    valid = (status==200 and isinstance(body,dict) and body.get('status')=='SUCCESS'
             and body.get('user_id')==user['id'] and body.get('filter')==filt
             and bool(body.get('image_id')) and bool(body.get('job_id'))
             and body.get('result_url')==f"/api/v1/jobs/{body.get('job_id')}/result"
             and 'no-store' in headers.get('Cache-Control','').lower()
             and not {'image_base64','output_path','storage_path'}.intersection(body))
    print('HTTP',filt,status,'elapsed_ms',round(elapsed,3), 'code',body.get('code') if isinstance(body,dict) else None)
    return valid, body

def metric_valid(b):
    m=b['metrics']
    return (b['gpu_name']=='NVIDIA GeForce RTX 3070' and m['filter']==b['filter'] and m['status']=='SUCCESS'
            and (m['width'],m['height'])==(415,739) and m['block']==[16,16,1] and m['grid']==[26,47,1]
            and m['total_threads']==312832 and all(math.isfinite(m[k]) and m[k]>=0 for k in ('kernel_ms','processing_ms'))
            and m['processing_ms']+.001>=m['kernel_ms']
            and (b['filter']!='ups' or (m['logo_width'],m['logo_height'],m['offset_x'],m['offset_y'])==(103,31,304,700) and abs(m['opacity']-.85)<1e-6))

def verify_db(b, original):
    uid,jid,iid=b['user_id'],b['job_id'],b['image_id']
    jobs=rows('processing_jobs','&id=eq.'+jid+'&user_id=eq.'+uid)
    images=rows('images','&id=eq.'+iid+'&user_id=eq.'+uid)
    if len(jobs)!=1 or len(images)!=1:
        print('DB_ROW_COUNT',jid,len(jobs),len(images),flush=True)
        return False
    j,i=jobs[0],images[0]; m=b['metrics']
    differences=[]
    def compare(field, actual, expected, numeric=False):
        if numeric:
            ok=(isinstance(actual,(int,float)) and isinstance(expected,(int,float))
                and math.isfinite(actual) and math.isfinite(expected)
                and math.isclose(actual,expected,rel_tol=1e-12,abs_tol=1e-9))
        else:
            ok=actual==expected
        if not ok:
            differences.append(dict(field=field,actual=actual,expected=expected))
        elif numeric and actual!=expected:
            print('DB_FLOAT_ROUNDING',field,actual,expected,flush=True)
    for key,expected in dict(status='SUCCESS',image_id=iid,filter=b['filter'],gpu_name=b['gpu_name'],
            output_sha256=b['output_sha256'],output_bytes=b['output_bytes'],
            output_path=f'{uid}/{jid}/result.png',error_code=None,error_message=None).items():
        compare('job.'+key,j.get(key),expected)
    for key in ('started_at','finished_at'):
        compare('job.'+key,bool(j.get(key)),True)
    for key in ('width','height','total_threads','kernel_ms','processing_ms'):
        compare('job.'+key,j.get(key),m[key],key in ('kernel_ms','processing_ms'))
    for key in ('block','grid'):
        compare('job.'+key,[j.get(key+'_'+x) for x in 'xyz'],m[key])
    for key,expected in dict(sha256=sha(original),size_bytes=len(original),content_type='image/jpeg',
            width=415,height=739,storage_path=f'{uid}/{iid}/original.jpg').items():
        compare('image.'+key,i.get(key),expected)
    print('DB_CHECK',json.dumps(dict(job_id=jid,filter=b['filter'],differences=differences),ensure_ascii=False),flush=True)
    return not differences

def verify_storage(b, original):
    uid,jid,iid=b['user_id'],b['job_id'],b['image_id']
    expected=(ASSETS/'output'/FILTERS[b['filter']]).read_bytes()
    a=download('originals',f'{uid}/{iid}/original.jpg',admin=True,bypass=True)
    r=download('processed',f'{uid}/{jid}/result.png',admin=True,bypass=True)
    return (a['status']==200 and a['sha256']==sha(original) and a['bytes']==len(original)
            and r['status']==200 and r['sha256']==sha(expected)==b['output_sha256']
            and r['bytes']==len(expected)==b['output_bytes'])

def cleanup():
    ok=True
    for jid,uid in CREATED:
        try:
            jobs=rows('processing_jobs','&id=eq.'+jid+'&user_id=eq.'+uid)
            if not jobs: continue
            require(len(jobs)==1,'Trabajo ambiguo')
            j=jobs[0]; iid=j['image_id']
            require(j['status'] in ('SUCCESS','FAILED','REJECTED'),'Trabajo no terminal; conservar para revision')
            require(not rows('posts','&job_id=eq.'+jid),'Trabajo publicado; conservar')
            image_rows=rows('images','&id=eq.'+iid+'&user_id=eq.'+uid) if iid else []
            if iid:
                require(iid not in BASELINE['images'] and len(image_rows)==1,'Imagen no identificada como nueva')
                require(len(rows('processing_jobs','&image_id=eq.'+iid))==1,'Imagen compartida; conservar')
            paths=[]
            if j['output_path']:
                require(j['output_path']==f'{uid}/{jid}/result.png','Ruta inesperada')
                paths.append(('processed',j['output_path']))
            if image_rows:
                p=image_rows[0]['storage_path']; require(p==f'{uid}/{iid}/original.jpg','Ruta original inesperada')
                paths.append(('originals',p))
            for bucket,path in paths:
                status,_,_=request('DELETE',f'/storage/v1/object/{bucket}/{path}',admin=True)
                require(status in (200,204),'Eliminacion Storage no confirmada')
            status,_,_=request('DELETE',f'/rest/v1/processing_jobs?id=eq.{jid}&user_id=eq.{uid}',admin=True)
            require(status in (200,204),'Eliminacion trabajo fallida')
            if iid:
                status,_,_=request('DELETE',f'/rest/v1/images?id=eq.{iid}&user_id=eq.{uid}',admin=True)
                require(status in (200,204),'Eliminacion imagen fallida')
            for bucket,path in paths:
                require(denied(download(bucket,path,admin=True,bypass=True)),'Objeto no confirmado como eliminado')
        except Exception as e:
            ok=False; print('CLEANUP_ERROR',jid,type(e).__name__,flush=True)
    try:
        ok=ok and all({r['id'] for r in rows(t)}==ids for t,ids in BASELINE.items())
    except Exception:
        ok=False
    return ok

def main():
    print('UPSGlam - Procesamiento HTTP real',datetime.now(timezone.utc).isoformat())
    started=False
    try:
        original=(ASSETS/'input/original.jpg').read_bytes()
        for name in FILTERS.values(): require((ASSETS/'output'/name).is_file(),'Referencia ausente')
        sa,a=login('A'); sb,b=login('B')
        check(1,'Login A',sa==200 and a is not None,http=sa)
        check(2,'Login B',sb==200 and b is not None and a is not None and a['id']!=b['id'],http=sb)
        require(a and b and a['id']!=b['id'],'Identidades invalidas')
        for t in ('images','processing_jobs','posts','comments'):
            BASELINE[t]={r['id'] for r in rows(t)}
        started=True
        good=[]
        for n,f in enumerate(FILTERS,3):
            valid,body=success(a if n%2 else b,f,original)
            check(n,'Filtro '+f,valid)
            if valid: good.append(body)
        invalid=[
            (9,None,[('filter','gaussian')],original,'image/jpeg',401,None),
            (10,'token-invalido',[('filter','gaussian')],original,'image/jpeg',401,None),
            (11,a['token'],[('filter','invalid')],original,'image/jpeg',422,'INVALID_FILTER'),
            (12,a['token'],[('filter','gaussian')],b'','image/jpeg',400,'EMPTY_IMAGE'),
            (13,a['token'],[('filter','gaussian')],b'GIF89a'+b'\x00'*30,'image/gif',415,'UNSUPPORTED_FORMAT'),
            (14,a['token'],[('filter','gaussian')],original[:100],'image/jpeg',422,'INVALID_IMAGE'),
            (15,a['token'],[],original,'image/jpeg',400,'MISSING_FIELD'),
            (16,a['token'],[('filter','ups'),('opacity','1.5')],original,'image/jpeg',422,'INVALID_OPACITY'),
            (17,a['token'],[('filter','mean'),('opacity','0.5')],original,'image/jpeg',400,'INVALID_PARAMETERS'),
            (18,a['token'],[('filter','mean'),('user_id',b['id'])],original,'image/jpeg',400,'UNKNOWN_FIELD'),
            (19,a['token'],[('filter','mean'),('filter','ups')],original,'image/jpeg',400,'DUPLICATE_FIELD')]
        for n,token,fields,img,mime,expected,code in invalid:
            status,body,_,_=post_image(token,fields,img,mime)
            if token==a['token']: remember(body,a)
            actual=body.get('code') if isinstance(body,dict) else None
            check(n,'Solicitud negativa',status==expected and (code is None or actual==code),http=status,expected=expected,code=actual)
        check(20,'Metricas CUDA',len(good)==6 and all(metric_valid(x) for x in good),metrics=[x['metrics'] for x in good])
        db_checks=[verify_db(x,original) for x in good]
        check(21,'Persistencia PostgreSQL',len(good)==6 and all(db_checks),checks=db_checks)
        check(22,'Integridad Storage y SHA256',len(good)==6 and all(verify_storage(x,original) for x in good))
        isolation=len(good)==6
        for x in good:
            owner,other=(a,b) if x['user_id']==a['id'] else (b,a)
            q='&id=eq.'+x['job_id']; p=f"{x['user_id']}/{x['job_id']}/result.png"
            isolation &= (len(rows('processing_jobs',q,owner))==1 and rows('processing_jobs',q,other)==[]
                          and denied(download('processed',p,token=other['token'],bypass=True))
                          and denied(download('processed',p,token=owner['token'],bypass=True)))
        check(23,'Aislamiento RLS y Storage',isolation)
        valid,body=success(b,'gaussian',original)
        recovery=dict(http_response=valid,metrics=False,database=False,storage=False)
        if valid:
            recovery.update(metrics=metric_valid(body),database=verify_db(body,original),storage=verify_storage(body,original))
        check(24,'Recuperacion tras entradas invalidas',all(recovery.values()),**recovery)
    except Exception as e:
        print('ERROR',type(e).__name__,flush=True)
    finally:
        check(25,'Limpieza y preservacion de registros previos',started and cleanup())
    passed=sum(x['result']=='PASS' for x in RESULTS)
    valid=passed==25 and len(RESULTS)==25
    print('Pruebas esperadas: 25\nPruebas ejecutadas:',len(RESULTS),'\nPruebas aprobadas:',passed,'\nPruebas fallidas:',len(RESULTS)-passed,'\nPruebas pendientes:',25-len(RESULTS),'\nValidacion:',valid)
    return 0 if valid else 1

if __name__=='__main__':
    sys.exit(main())
