"""Package the contest miniapp, companion API and validation evidence with hashes."""
import hashlib
import json
import subprocess
import zipfile
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TREES = ('wechat-miniprogram', 'backend/src', 'backend/.mvn', 'backend/fonts',
         'docs/validation/contest-ui-20261002')
SINGLES = ('project.config.json', 'backend/pom.xml', 'backend/mvnw', 'backend/mvnw.cmd',
           'scripts/check-miniprogram.cjs', 'scripts/customer-agent.test.cjs',
           'scripts/customer-surface.test.cjs', 'scripts/miniprogram-commerce.test.cjs',
           'scripts/miniprogram-request.test.cjs', 'scripts/marketing.test.cjs',
           'scripts/release-closure-scope.test.cjs', 'scripts/contest-ui.test.cjs',
           'scripts/prepare-contest-ui-assets.py', 'scripts/package-contest-ui.py')

def allowed(path):
    name = path.relative_to(ROOT).as_posix()
    return not (any(part in ('node_modules', '__pycache__', 'target', '.runtime', '.git') for part in path.parts)
                or path.name.startswith('.env') or path.name == 'project.private.config.json'
                or path.suffix in ('.log', '.zip', '.7z')
                or name.startswith(('wechat-miniprogram/pages/staff/', 'wechat-miniprogram/pages/staff-join/')))

files = {}
for folder in TREES:
    for file in (ROOT / folder).rglob('*'):
        if file.is_file() and allowed(file): files[file.relative_to(ROOT).as_posix()] = file
for name in SINGLES:
    file = ROOT / name
    if not file.is_file(): raise SystemExit(f'Missing source: {name}')
    files[name] = file
jar = ROOT / 'backend/target/cloudtea-backend-2.0.0-SNAPSHOT.jar'
if not jar.is_file(): raise SystemExit('Build the companion backend JAR first.')
files['runtime/cloudtea-backend-2.0.0-SNAPSHOT.jar'] = jar
manifest = {
    'name': 'CloudTeaV2 contest miniapp + companion backend',
    'packagedAt': datetime.now(timezone.utc).isoformat(),
    'gitBaseCommit': subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=ROOT, text=True).strip(),
    'includesWorkspaceChanges': True,
    'backendDeployedInThisTask': False,
    'physicalDeviceVerified': False,
    'files': {name: hashlib.sha256(file.read_bytes()).hexdigest() for name, file in sorted(files.items())}
}
out = ROOT / 'releases'
out.mkdir(exist_ok=True)
archive = out / 'CloudTeaV2-contest-ui-20261002.zip'
with zipfile.ZipFile(archive, 'w', zipfile.ZIP_DEFLATED, compresslevel=6) as package:
    for name, file in sorted(files.items()): package.write(file, 'cloudteaV2/' + name)
    package.writestr('cloudteaV2/BUILD-MANIFEST.json', json.dumps(manifest, ensure_ascii=False, indent=2) + '\n')
with zipfile.ZipFile(archive) as package:
    assert package.testzip() is None
    for name, digest in manifest['files'].items():
        assert hashlib.sha256(package.read('cloudteaV2/' + name)).hexdigest() == digest, name
digest = hashlib.sha256(archive.read_bytes()).hexdigest()
archive.with_suffix('.zip.sha256').write_text(f'{digest}  {archive.name}\n', encoding='utf-8')
print(json.dumps({'archive': str(archive), 'files': len(files), 'bytes': archive.stat().st_size, 'sha256': digest}, ensure_ascii=False, indent=2))
