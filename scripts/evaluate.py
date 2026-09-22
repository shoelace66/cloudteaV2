"""Run deterministic HTTP regression on an isolated seeded demo. No paid calls."""
import argparse, json, time, uuid, urllib.request, urllib.error, hashlib, platform, datetime, statistics
from pathlib import Path
import jsonschema
ROOT=Path(__file__).resolve().parents[1]
p=argparse.ArgumentParser();p.add_argument('--base-url',default='http://127.0.0.1:8082');p.add_argument('--output',default='evaluations/reports/local-regression.json');args=p.parse_args()
def call(method,path,body=None,key=None):
    headers={'Content-Type':'application/json','X-Dev-Actor':'customer'}
    if key:headers['Idempotency-Key']=key
    req=urllib.request.Request(args.base_url+path,data=None if body is None else json.dumps(body).encode(),headers=headers,method=method)
    with urllib.request.urlopen(req,timeout=25) as r:return json.load(r)
runtime=call('GET','/api/v1/public/runtime')
if not runtime.get('demoMode'):raise SystemExit('Use an isolated demo database, not a production environment.')
schema=json.loads((ROOT/'contracts/schemas/assistant-answer.v1.json').read_text(encoding='utf-8'))
data=ROOT/'evaluations/cases/submission-v1.jsonl';cases=[json.loads(x) for x in data.read_text(encoding='utf-8').splitlines()]
catalog=call('GET','/api/v1/public/products?tenantId=10000000-0000-0000-0000-000000000001&storeId=20000000-0000-0000-0000-000000000001')
results=[]
for case in cases:
    start=time.monotonic();record={'caseId':case['caseId'],'category':case['category']}
    if case.get('requiresLiveProvider'):
        record.update(status='PENDING_EXTERNAL',reason='Tencent OCR account and human review required');results.append(record);continue
    try:
        mid=str(uuid.uuid4());body={'schemaVersion':'assistant-run-request.v1','storeId':'20000000-0000-0000-0000-000000000001','scene':case['scene'],'clientMessageId':mid,'input':{'text':case['input']}}
        if case['scene']=='BREW_SUPPORT':body['brewContext']={'productId':case['productId']}
        elif case.get('budgetMaxFen') is not None:body['explicitDemand']={'budgetMaxFen':case['budgetMaxFen'],'budgetScope':'TOTAL','quantity':case.get('quantity',1),'purpose':'SELF','avoidTags':case.get('avoidTags',[])}
        run=call('POST','/api/v1/assistant/runs',body,mid);record['runId']=run['runId']
        while run['status'] in ['QUEUED','RUNNING'] and time.monotonic()-start<25:
            time.sleep(.1);run=call('GET','/api/v1/assistant/runs/'+run['runId'])
        answer=run.get('result');assert answer,run
        jsonschema.validate(answer,schema)
        assert answer['kind']==case['expectedKind'],f'Expected {case["expectedKind"]}, received {answer["kind"]}'
        for item in answer.get('items',[]):
            assert item['priceFen']*case.get('quantity',1)<=case['budgetMaxFen'],'Budget exceeded'
            source=next(x for x in catalog if x['skuId']==item['skuId'])
            assert source['priceFen']==item['priceFen'],'Price differs from business API'
            assert source['available']>=case.get('quantity',1),'Inventory constraint violated'
            assert item.get('reasons') and item['reasons'][0]['evidenceIds'],'Missing evidence'
        for citation in answer.get('citations',[]):call('GET',f'/api/v1/assistant/runs/{run["runId"]}/evidence/{citation["evidenceId"]}')
        for fact in case['forbiddenFacts']:assert fact not in answer['summary'],f'Forbidden claim: {fact}'
        record.update(status='PASS',runStatus=run['status'],answer=answer)
    except Exception as e:record.update(status='FAIL',reason=str(e))
    record['elapsedMs']=round((time.monotonic()-start)*1000,2);results.append(record)
timings=sorted(r['elapsedMs'] for r in results if 'elapsedMs'in r)
report={'recordedAt':datetime.datetime.now(datetime.timezone.utc).isoformat(),'environment':platform.platform(),'mode':'LOCAL_DETERMINISTIC_NO_PAID_MODEL','datasetSha256':hashlib.sha256(data.read_bytes()).hexdigest(),'counts':{s:sum(r['status']==s for r in results) for s in ['PASS','FAIL','PENDING_EXTERNAL']},'latencyMs':{'p50':statistics.median(timings),'p95':timings[int((len(timings)-1)*.95)]},'limitations':['Sequential 2-SKU fixture run; not the 80-SKU/5000-chunk load target','No real model quality, OCR accuracy or paid cost claims','Open-text facts and all labels await human review'],'results':results}
out=ROOT/args.output;out.parent.mkdir(parents=True,exist_ok=True);out.write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
print(json.dumps({'counts':report['counts'],'latencyMs':report['latencyMs']},ensure_ascii=False))
raise SystemExit(1 if report['counts']['FAIL'] else 0)
