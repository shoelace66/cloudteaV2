from pathlib import Path
import json,datetime,xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1]
suites=[]
for p in (root/'backend/target/surefire-reports').glob('TEST-*.xml'):
 d=ET.parse(p).getroot()
 suites.append({'name':d.attrib['name'],'tests':int(d.attrib['tests']),'failures':int(d.attrib['failures']),'errors':int(d.attrib['errors']),'skipped':int(d.attrib['skipped']),'seconds':float(d.attrib['time']),
 'cases':[{'name':c.attrib['name'],'status':'FAIL' if c.find('failure')is not None or c.find('error')is not None else 'SKIPPED' if c.find('skipped')is not None else 'PASS'} for c in d.findall('testcase')]})
out=root/'docs/evidence/backend-tests.json';out.parent.mkdir(exist_ok=True,parents=True)
report={'recordedAt':datetime.datetime.now(datetime.timezone.utc).isoformat(),'totals':{k:sum(x[k]for x in suites)for k in ['tests','failures','errors','skipped']},'database':'Real PostgreSQL 17 + pgvector Testcontainers','paidProviders':'SDK response stubs only; no live Tencent/model calls','suites':suites}
out.write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n',encoding='utf-8');print(report['totals'])
