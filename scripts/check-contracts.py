from pathlib import Path
import json,re
import jsonschema,yaml
root=Path(__file__).resolve().parents[1]
schemas=list((root/'contracts/schemas').glob('*.json'))
for p in schemas:jsonschema.Draft202012Validator.check_schema(json.loads(p.read_text(encoding='utf-8')))
for p in (root/'contracts/openapi').glob('*.yaml'):
 d=yaml.safe_load(p.read_text(encoding='utf-8'));assert d['openapi'].startswith('3.');assert d['paths']
 for name,item in d['paths'].items():
  assert name.startswith('/')
  for method,operation in item.items():
   if method in ['get','post','put','delete','patch']:assert operation.get('responses'),f'{name} missing responses'
for folder in ['backend/src','merchant-web/src','wechat-miniprogram','scripts','deploy']:
 for p in (root/folder).rglob('*'):
  if not p.is_file() or p.suffix not in ['.java','.ts','.vue','.js','.cjs','.mjs','.yml','.yaml','.json','.env']:continue
  if 'private.config' in p.name:continue
  text=p.read_text(encoding='utf-8-sig')
  # Secret signatures only; never print a matching secret.
  for pattern in [r'\bsk-[A-Za-z0-9]{24,}',r'\bAKID[A-Za-z0-9]{28,}',r'gh[pousr]_[A-Za-z0-9]{30,}',r'-----BEGIN (?:RSA |EC )?PRIVATE KEY-----']:
   assert not re.search(pattern,text),f'Possible credential in {p.relative_to(root)}'
print(f'PASS: {len(schemas)} JSON schemas, OpenAPI structure and source credential scan')
