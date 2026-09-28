"""Package tracked source plus the exact locally built runtime; never include Git history/secrets."""
import hashlib, json, subprocess, zipfile
from datetime import datetime, timezone
from pathlib import Path

ROOT=Path(__file__).resolve().parents[1]
commit=subprocess.check_output(['git','rev-parse','HEAD'],cwd=ROOT,text=True).strip()
tracked=subprocess.check_output(['git','ls-files','-z'],cwd=ROOT).decode('utf-8').split('\0')
files={name:ROOT/name for name in tracked if name and (ROOT/name).is_file()}
# Include this feature's new source files before a commit, without sweeping private/unrelated workspace folders.
new_files=subprocess.check_output(['git','ls-files','--others','--exclude-standard','-z'],cwd=ROOT).decode('utf-8').split('\0')
prefixes=('backend/src/','backend/fonts/','merchant-web/src/workflows/','merchant-web/tests/','wechat-miniprogram/components/promotion-banner/','wechat-miniprogram/pages/promotion/',
          'wechat-miniprogram/utils/marketing.js','contracts/merchant-workflow.md','contracts/schemas/merchant-marketing-copy.v1.json','docs/merchant-workflow',
          'docs/evidence/merchant-workflow/','scripts/merchant-workflow-e2e.cjs','scripts/marketing.test.cjs','deploy/merchant-workflow.local.env.example',
          'merchant-web/src/InventoryWorkspace.vue','docs/release-closure/','docs/evidence/release-closure/',
          'contracts/release-closure.md','scripts/release-closure-')
files.update({name:ROOT/name for name in new_files if name and name.startswith(prefixes) and (ROOT/name).is_file() and not name.endswith('.log')})
jar=ROOT/'backend/target/cloudtea-backend-2.0.0-SNAPSHOT.jar'
if not jar.exists(): jar=ROOT/'runtime/cloudtea-backend.jar'
if not jar.exists(): raise SystemExit('Build the backend first.')
files['runtime/cloudtea-backend.jar']=jar
for surface in ('merchant-web','admin-web'):
    dist=ROOT/surface/'dist'
    if not (dist/'index.html').exists(): raise SystemExit(f'Build {surface} first.')
    files.update({p.relative_to(ROOT).as_posix():p for p in dist.rglob('*') if p.is_file()})
# The reviewed export is part of verification evidence and is ignored by Git's generic ZIP rule.
social=ROOT/'docs/evidence/merchant-workflow/moments-materials.zip'
if social.exists(): files[social.relative_to(ROOT).as_posix()]=social
dirty=bool(subprocess.check_output(['git','status','--porcelain'],cwd=ROOT))
manifest={'version':'2.0.0-release-closure-in-progress','releaseGate':'G1_NOT_COMPLETE','gitBaseCommit':commit,'includesUncommittedWorkspaceChanges':dirty,
          'packagedAt':datetime.now(timezone.utc).isoformat(),'files':{name:hashlib.sha256(p.read_bytes()).hexdigest() for name,p in sorted(files.items())}}
out=ROOT/'releases';out.mkdir(exist_ok=True)
archive=out/'CloudTeaV2-release-closure-in-progress-20260928.zip'
with zipfile.ZipFile(archive,'w',zipfile.ZIP_DEFLATED,compresslevel=6) as z:
    for name,p in sorted(files.items()): z.write(p,'cloudteaV2/'+name)
    z.writestr('cloudteaV2/BUILD-MANIFEST.json',json.dumps(manifest,ensure_ascii=False,indent=2)+'\n')
with zipfile.ZipFile(archive) as z:
    assert z.testzip() is None
    for name,expected in manifest['files'].items(): assert hashlib.sha256(z.read('cloudteaV2/'+name)).hexdigest()==expected,name
digest=hashlib.sha256(archive.read_bytes()).hexdigest()
archive.with_suffix('.zip.sha256').write_text(f'{digest}  {archive.name}\n',encoding='utf-8')
print(json.dumps({'archive':str(archive),'bytes':archive.stat().st_size,'sha256':digest,'files':len(files),'commit':commit},indent=2))
