"""Package tracked source plus the exact locally built runtime; never include Git history/secrets."""
import hashlib, json, subprocess, zipfile
from pathlib import Path

ROOT=Path(__file__).resolve().parents[1]
commit=subprocess.check_output(['git','rev-parse','HEAD'],cwd=ROOT,text=True).strip()
tracked=subprocess.check_output(['git','ls-files','-z'],cwd=ROOT).decode('utf-8').split('\0')
files={name:ROOT/name for name in tracked if name and (ROOT/name).is_file()}
jar=ROOT/'runtime/cloudtea-backend.jar'
if not jar.exists(): jar=ROOT/'backend/target/cloudtea-backend-2.0.0-SNAPSHOT.jar'
if not jar.exists(): raise SystemExit('Build the backend first.')
files['runtime/cloudtea-backend.jar']=jar
dist=ROOT/'merchant-web/dist'
if not (dist/'index.html').exists(): raise SystemExit('Build merchant-web first.')
files.update({p.relative_to(ROOT).as_posix():p for p in dist.rglob('*') if p.is_file()})
manifest={'version':'2.0.0','gitCommit':commit,'files':{name:hashlib.sha256(p.read_bytes()).hexdigest() for name,p in sorted(files.items())}}
out=ROOT/'releases';out.mkdir(exist_ok=True)
archive=out/'CloudTeaV2-2.0.0-submission.zip'
with zipfile.ZipFile(archive,'w',zipfile.ZIP_DEFLATED,compresslevel=6) as z:
    for name,p in sorted(files.items()): z.write(p,'cloudteaV2/'+name)
    z.writestr('cloudteaV2/BUILD-MANIFEST.json',json.dumps(manifest,ensure_ascii=False,indent=2)+'\n')
with zipfile.ZipFile(archive) as z:
    assert z.testzip() is None
    for name,expected in manifest['files'].items(): assert hashlib.sha256(z.read('cloudteaV2/'+name)).hexdigest()==expected,name
digest=hashlib.sha256(archive.read_bytes()).hexdigest()
archive.with_suffix('.zip.sha256').write_text(f'{digest}  {archive.name}\n',encoding='utf-8')
print(json.dumps({'archive':str(archive),'bytes':archive.stat().st_size,'sha256':digest,'files':len(files),'commit':commit},indent=2))
