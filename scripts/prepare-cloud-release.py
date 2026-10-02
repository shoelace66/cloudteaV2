"""Prepare a CloudBase upload containing the exact verified backend JAR."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import shutil
import subprocess

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--base-image', required=True, help='Existing verified CloudBase runtime image')
parser.add_argument('--output', default='.runtime/cloud-release')
args = parser.parse_args()
if not re.fullmatch(r'[A-Za-z0-9._/:@-]+', args.base_image):
    raise SystemExit('Invalid image reference')
jar = root / 'backend/target/cloudtea-backend-2.0.0-SNAPSHOT.jar'
if not jar.is_file():
    raise SystemExit('Run scripts/verify-release.ps1 before preparing the deployment')
out = (root / args.output).resolve()
out.mkdir(parents=True, exist_ok=True)
digest = hashlib.sha256(jar.read_bytes()).hexdigest()
revision = subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=root, text=True).strip()
shutil.copy2(jar, out / 'app.jar')
(out / 'Dockerfile').write_text(
    f'FROM {args.base_image}\n'
    f'LABEL org.opencontainers.image.revision="{revision}"\n'
    'WORKDIR /app\nCOPY app.jar /app/app.jar\n'
    f"RUN echo '{digest}  /app/app.jar' | sha256sum -c - && chown postgres:postgres /app/app.jar\n",
    encoding='utf-8')
manifest = {'sourceCommit': revision, 'baseImage': args.base_image, 'jarSha256': digest,
            'jarBytes': jar.stat().st_size, 'cloudContext': str(out),
            'method': 'Replace complete JAR; Docker build verifies SHA-256; retain runtime configuration'}
(out / 'artifact.json').write_text(json.dumps(manifest, indent=2) + '\n', encoding='utf-8')
print(json.dumps(manifest, indent=2))
