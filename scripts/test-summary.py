from pathlib import Path
import argparse,json,datetime,xml.etree.ElementTree as ET
parser=argparse.ArgumentParser()
parser.add_argument('--database', default='Real PostgreSQL + pgvector; external JDBC or Testcontainers according to test configuration')
parser.add_argument('--output', default='docs/evidence/backend-tests.json')
args=parser.parse_args()
root=Path(__file__).resolve().parents[1]
suites=[]
for p in (root/'backend/target/surefire-reports').glob('TEST-*.xml'):
 d=ET.parse(p).getroot()
 suites.append({'name':d.attrib['name'],'tests':int(d.attrib['tests']),'failures':int(d.attrib['failures']),'errors':int(d.attrib['errors']),'skipped':int(d.attrib['skipped']),'seconds':float(d.attrib['time']),
 'cases':[{'name':c.attrib['name'],'status':'FAIL' if c.find('failure')is not None or c.find('error')is not None else 'SKIPPED' if c.find('skipped')is not None else 'PASS'} for c in d.findall('testcase')]})
if not suites: raise SystemExit('No test reports found; run the backend tests first.')
out=root/args.output;out.parent.mkdir(exist_ok=True,parents=True)
report={'recordedAt':datetime.datetime.now(datetime.timezone.utc).isoformat(),'totals':{k:sum(x[k]for x in suites)for k in ['tests','failures','errors','skipped']},'database':args.database,'paidProviders':'Mock model responses and local HTTP protocol fixtures; no live Tencent/model calls','suites':suites}
out.write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n',encoding='utf-8');print(report['totals'])
