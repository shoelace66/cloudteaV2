UPDATE product SET description = CASE tea_type
  WHEN '红茶' THEN '蜜甜花香，适合清饮或作为温和的日常茶。'
  WHEN '乌龙茶' THEN '清香与兰花香突出，适合盖碗多次冲泡。'
  ELSE '陈香醇和，适合希望口感温润的饮茶者。' END,
  published_at = now() WHERE status='PUBLISHED';

INSERT INTO product_batch(id,tenant_id,product_id,batch_code,origin_claim,produced_on,status) VALUES
('41000000-0000-0000-0000-000000000001','10000000-0000-0000-0000-000000000001','40000000-0000-0000-0000-000000000001','DEMO-HC-01','包装声明：云南凤庆',current_date-90,'ACTIVE'),
('41000000-0000-0000-0000-000000000002','10000000-0000-0000-0000-000000000001','40000000-0000-0000-0000-000000000002','DEMO-WL-01','包装声明：福建安溪',current_date-60,'ACTIVE');

INSERT INTO price_history(tenant_id,sku_id,price_fen,changed_by) SELECT tenant_id,id,price_fen,'30000000-0000-0000-0000-000000000001' FROM sku;

INSERT INTO document(id,scope_id,title,visibility,product_id) VALUES
('71000000-0000-0000-0000-000000000001','70000000-0000-0000-0000-000000000001','云岭蜜香红茶商品与冲泡说明','CUSTOMER_PUBLIC','40000000-0000-0000-0000-000000000001'),
('71000000-0000-0000-0000-000000000002','70000000-0000-0000-0000-000000000001','清香高山乌龙商品与冲泡说明','CUSTOMER_PUBLIC','40000000-0000-0000-0000-000000000002');
INSERT INTO document_version(id,scope_id,document_id,version_no,status,source_sha256,reviewed_by,reviewed_at,embedding_model,preprocess_version,chunk_count,reviewed_facts,source_text) VALUES
('72000000-0000-0000-0000-000000000001','70000000-0000-0000-0000-000000000001','71000000-0000-0000-0000-000000000001',1,'PUBLISHED',repeat('1',64),'30000000-0000-0000-0000-000000000001',now(),'local-hash-1024','preprocess-v1',1,'{"flavor.sweet_aroma":true,"brew.temp_c":90,"brew.seconds":20,"brew.tea_grams":5,"brew.water_ml":110}','云岭蜜香红茶带有包装资料所述的蜜甜与花香。建议盖碗投茶5克，使用约90摄氏度水110毫升，首泡20秒，按口感逐泡延长。'),
('72000000-0000-0000-0000-000000000002','70000000-0000-0000-0000-000000000001','71000000-0000-0000-0000-000000000002',1,'PUBLISHED',repeat('2',64),'30000000-0000-0000-0000-000000000001',now(),'local-hash-1024','preprocess-v1',1,'{"flavor.orchid":true,"brew.temp_c":95,"brew.seconds":15,"brew.tea_grams":6,"brew.water_ml":110}','清香高山乌龙的已审核资料描述为清香与兰花香。建议盖碗投茶6克，使用约95摄氏度水110毫升，首泡15秒，按口感逐泡延长。');
INSERT INTO knowledge_chunk(id,scope_id,document_id,version_id,ordinal,content,heading_path,locator,content_hash,embedding) VALUES
('73000000-0000-0000-0000-000000000001','70000000-0000-0000-0000-000000000001','71000000-0000-0000-0000-000000000001','72000000-0000-0000-0000-000000000001',1,'云岭蜜香红茶带有包装资料所述的蜜甜与花香。建议盖碗投茶5克，使用约90摄氏度水110毫升，首泡20秒，按口感逐泡延长。','商品与冲泡说明','{"section":"正文"}',repeat('3',64),array_fill(0.03125::real,ARRAY[1024])::vector),
('73000000-0000-0000-0000-000000000002','70000000-0000-0000-0000-000000000001','71000000-0000-0000-0000-000000000002','72000000-0000-0000-0000-000000000002',1,'清香高山乌龙的已审核资料描述为清香与兰花香。建议盖碗投茶6克，使用约95摄氏度水110毫升，首泡15秒，按口感逐泡延长。','商品与冲泡说明','{"section":"正文"}',repeat('4',64),array_fill(0.03125::real,ARRAY[1024])::vector);
UPDATE document SET active_version_id='72000000-0000-0000-0000-000000000001' WHERE id='71000000-0000-0000-0000-000000000001';
UPDATE document SET active_version_id='72000000-0000-0000-0000-000000000002' WHERE id='71000000-0000-0000-0000-000000000002';

INSERT INTO store_scene_code(id,tenant_id,store_id,target_type,target_id) VALUES
('spring-demo','10000000-0000-0000-0000-000000000001','20000000-0000-0000-0000-000000000001','STORE','20000000-0000-0000-0000-000000000001');
