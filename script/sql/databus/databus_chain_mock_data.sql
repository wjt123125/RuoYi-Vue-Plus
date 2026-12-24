-- ----------------------------
-- 数据总线示例链路种子数据（开发期手工维护：mock-presets.ts 与生成脚本已删除；零 ALTER 约束，整文件可直接重复执行）
-- 执行顺序：先 databus_chain.sql（含 drop table 与建表/菜单）再跑本文件。带 is_template=1 的 10 条为精选模板库首批模板。
-- 全部为草稿状态（status=DRAFT）；发布走前端/接口 publish，后端实时生成 EL 推 Rule-DB。
-- id 段 1762000000000100001 起。
-- 本文件可重复执行：开头用与本文件插入完全相同的 id 清单 + chain_code 清单双键清场，
-- 不区分行是固定种子 id 还是 AI 自建时雪花 id 落库，同一套清单覆盖全部种子，无单独例外。
-- 只清 databus_chain 草稿本体；已发布链路留在 lf_chain 的旧规则不动，重新发布会覆盖。
-- ----------------------------
-- 归属：种子资源统一挂到测试账号 test 名下（create_by/create_dept 直接写入 INSERT，不使用事后 UPDATE）。
-- 例外：chain-ref / subChain_demo 两条级联测试料挂 admin（2026-10-24 施工：级联安装测试需「admin 卖家→test1 审核→test 买家」三方闭环，见 decisions §十四-2）。
set @db_seed_test_uid := (select user_id from sys_user where user_name = 'test' and del_flag = '0' limit 1);
set @db_seed_test_did := (select dept_id from sys_user where user_name = 'test' and del_flag = '0' limit 1);
set @db_seed_admin_uid := (select user_id from sys_user where user_name = 'admin' and del_flag = '0' limit 1);
set @db_seed_admin_did := (select dept_id from sys_user where user_name = 'admin' and del_flag = '0' limit 1);

delete from databus_chain
where id in
( 1762000000000100001, 1762000000000100002, 1762000000000100003, 1762000000000100004, 1762000000000100005,
  1762000000000100006, 1762000000000100007, 1762000000000100008, 1762000000000100009, 1762000000000100010,
  1762000000000100011, 1762000000000100012, 1762000000000100013, 1762000000000100014, 1762000000000100015,
  1762000000000100016, 1762000000000100017, 1762000000000100018, 1762000000000100019, 1762000000000100020,
  1762000000000100021, 1762000000000100022, 1762000000000100023, 1762000000000100024, 1762000000000100025,
  1762000000000100026, 1762000000000100027, 1762000000000100028, 1762000000000100029,
  1762000000000100030, 1762000000000100031, 1762000000000100032, 1762000000000100033,
  1762000000000100034, 1762000000000100035, 1762000000000100036, 1762000000000100037,
  1762000000000100038,
  1762000000000100901, 1762000000000100902, 1762000000000100903,
  1762000000000100904, 1762000000000100905 )
   or chain_code in
( 'script-if-booleanScript', 'http-anonymous-chain', 'bpm-flow', 'bpm-bo-update', 'bpm-bo-delete',
  'bpm-rds-methods', 'bpm-idcard-to-userid', 'bpm-idcard-all-miss', 'local-flag', 'serial-all',
  'then-empty', 'when-parallel', 'if-branch', 'if-empty-false', 'switch-cases',
  'for-count', 'while-loop', 'iterator-items', 'iterator-nested', 'catch-flow',
  'catch-empty', 'and-logic', 'or-logic', 'not-logic', 'chain-ref',
  'nested-complex', 'nested-catch-in-then', 'subChain_demo', 'catch-type-route', 'alert-test-send-mail',
  'alert-test-random-fail', 'review-sub-demo', 'review-main-demo', 'jdbc-query-rows', 'jdbc-query-modes',
  'jdbc-type-matrix', 'jdbc-execute-keys', 'jdbc-batch-write', 'jdbc-full-loop', 'round_limit_zz',
  'file-input-demo', 'label-sub-demo', 'label-main-demo' );

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, is_template, template_desc, template_sort, owner_type, create_dept, create_by)
values
  (1762000000000100001, 'script-if-booleanScript', '条件脚本与脚本（纯本地）', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"type":"IF","condition":{"id":"booleanScript1","type":"NodeBooleanComponent","properties":{"tag":"booleanScript1","data":"{\\"language\\":\\"groovy\\",\\"script\\":\\"def v = databusContext.read(\'$.vars.flag\'); return v == true\\"}"}},"children":[{"type":"THEN","children":[{"id":"script1","type":"NodeComponent","properties":{"tag":"script1","data":"{\\"language\\":\\"groovy\\",\\"script\\":\\"def name = databusContext.read(\'$.vars.name\'); databusContext.output(\'script1\', \'greeting\', \'hello \' + name)\\",\\"outputs\\":[{\\"name\\":\\"greeting\\",\\"type\\":\\"string\\",\\"description\\":\\"脚本节点产出\\"}]}"}}]},{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue1","data":"{\\"value\\":\\"已完成\\"}"}}]}]}', 'BASIC', '[{"path":"$.vars.flag","type":"boolean","defaultValue":true,"required":false},{"path":"$.vars.name","type":"text","defaultValue":"databus","required":false}]', '[{"name":"flag","type":"boolean","source":"INPUT","required":false,"defaultValue":true},{"name":"name","type":"string","source":"INPUT","required":false,"defaultValue":"databus"}]', sysdate(), 'Groovy 脚本读写数据空间与 IF 条件脚本（结构展示）', '1', 'Groovy 脚本样板：脚本节点读写数据空间、条件脚本控制 IF 分支，适合一行表达式放不下的逻辑。', 90, 'SYSTEM', null, null);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, variables, create_time, remark, is_template, template_desc, template_sort, owner_type, create_dept, create_by)
values
  (1762000000000100002, 'http-anonymous-chain', 'HTTP 免授权双请求（本地 RuoYi）', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"httpRequest","type":"NodeComponent","properties":{"tag":"httpRequest1","data":"{\\"method\\":\\"GET\\",\\"url\\":\\"http://localhost:8080/auth/code\\",\\"mappings\\":[{\\"field\\":\\"captchaEnabled\\",\\"path\\":\\"{{ $.vars.captchaEnabled }}\\"},{\\"field\\":\\"uuid\\",\\"path\\":\\"{{ $.vars.uuid }}\\",\\"required\\":false}]}"}},{"id":"httpRequest","type":"NodeComponent","properties":{"tag":"httpRequest2","data":"{\\"method\\":\\"GET\\",\\"url\\":\\"http://localhost:8080/\\",\\"headers\\":{\\"X-Demo\\":\\"databus\\"}}"}}]}', 'BASIC', '[{"name":"captchaEnabled","type":"string","source":"INPUT","required":false},{"name":"uuid","type":"string","source":"INPUT","required":false}]', sysdate(), '免授权免加密：JSON 抽取 + 纯文本响应', '1', '免登录、无外部依赖：连续两个本地 HTTP 请求，学习 JSON 字段抽取与响应映射的最小示例，导入即可试运行。', 10, 'SYSTEM', null, null);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, is_template, template_desc, template_sort, owner_type, create_dept, create_by)
values
  (1762000000000100003, 'bpm-flow', 'BPM 全链路（需 BPM 环境）', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"sessionCreate","type":"NodeComponent","properties":{"tag":"sessionCreate1","data":"{\\"connectionId\\":\\"bpm-default\\",\\"userName\\":\\"admin\\",\\"password\\":\\"{{ $.vars.password }}\\"}"}},{"id":"processStart","type":"NodeComponent","properties":{"tag":"processStart1","data":"{\\"connectionId\\":\\"bpm-default\\",\\"processDefId\\":\\"obj_61a4e68a43e043fa87f89530a503f9ae\\",\\"uid\\":\\"admin\\",\\"title\\":\\"申请-{{ $.vars.code }}\\"}"}},{"id":"boCreate","type":"NodeComponent","properties":{"tag":"boCreate1","data":"{\\"connectionId\\":\\"bpm-default\\",\\"method\\":\\"create\\",\\"bindId\\":\\"{{ $.nodes.processStart1.processInstanceId }}\\",\\"uid\\":\\"admin\\",\\"boList\\":[{\\"boName\\":\\"BO_EU_API_TEST_MAIN\\",\\"sourcePath\\":\\"{{ $.vars.boList }}\\"}]}"}},{"id":"fileUpload","type":"NodeComponent","properties":{"tag":"fileUpload1","data":"{\\"connectionId\\":\\"bpm-default\\",\\"sourcePath\\":\\"{{ $.vars.files }}\\",\\"boId\\":\\"{{ $.nodes.boCreate1.boResults[0].records[0].ID }}\\",\\"appId\\":\\"com.awspaas.user.apps.data.bus\\",\\"boName\\":\\"BO_EU_API_TEST_MAIN\\",\\"boItemName\\":\\"BO_FIELD_FILE\\",\\"processInstId\\":\\"{{ $.nodes.processStart1.processInstanceId }}\\"}"}},{"id":"fileDownload","type":"NodeComponent","properties":{"tag":"fileDownload1","data":"{\\"connectionId\\":\\"bpm-default\\",\\"boId\\":\\"{{ $.nodes.boCreate1.boResults[0].records[0].ID }}\\",\\"fieldName\\":\\"BO_FIELD_FILE\\"}"}},{"id":"taskComplete","type":"NodeComponent","properties":{"tag":"taskComplete1","data":"{\\"connectionId\\":\\"bpm-default\\",\\"processInstanceId\\":\\"{{ $.nodes.processStart1.processInstanceId }}\\",\\"uid\\":\\"admin\\",\\"failOnError\\":false}"}}]}', 'BASIC', '[{"path":"$.vars.password","type":"text","defaultValue":"changeme","required":true},{"path":"$.vars.code","type":"text","defaultValue":"D001","required":true},{"path":"$.vars.boList","type":"array","required":true,"defaultValue":[{"BO_FIELD_TEXT":"测试","BO_FIELD_USER":"张三","BO_FIELD_NUM":123456}]},{"path":"$.vars.files","type":"array","required":true,"defaultValue":[{"fileName":"hello.txt","fileContent":"aGVsbG8gZGF0YWJ1cw==","securityLevel":1}]}]', '[{"name":"password","type":"string","source":"INPUT","required":true,"defaultValue":"changeme"},{"name":"code","type":"string","source":"INPUT","required":true,"defaultValue":"D001"},{"name":"boList","type":"array","source":"INPUT","required":true,"defaultValue":[{"BO_FIELD_TEXT":"测试","BO_FIELD_USER":"张三","BO_FIELD_NUM":123456}]},{"name":"files","type":"array","source":"INPUT","required":true,"defaultValue":[{"fileName":"hello.txt","fileContent":"aGVsbG8gZGF0YWJ1cw==","securityLevel":1}]}]', sysdate(), '会话→启流程→建 BO→附件上传/读回→完任务', '1', '集成类样板（需 BPM 环境与 bpm-default 连接器）：会话→启流程→建 BO→附件上传/读回→完任务，BPM 全链路参考。', 100, 'SYSTEM', null, null);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100004, 'bpm-bo-update', 'BPM BO 查改验证（需 BPM 环境）', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"sessionCreate","type":"NodeComponent","properties":{"tag":"sessionCreate1","data":"{\\"connectionId\\":\\"bpm-default\\",\\"userName\\":\\"admin\\",\\"password\\":\\"{{ $.vars.password }}\\"}"}},{"id":"boQuery","type":"NodeComponent","properties":{"tag":"boQuery1","data":"{\\"connectionId\\":\\"bpm-default\\",\\"main\\":{\\"boName\\":\\"BO_EU_API_TEST_MAIN\\",\\"method\\":\\"list\\",\\"maxRecord\\":10,\\"conditionSourcePath\\":\\"{{ $.vars.conditions }}\\"}}"}},{"type":"IF","condition":{"id":"condition","type":"NodeBooleanComponent","properties":{"tag":"hasData1","data":"{\\"expression\\":\\"{{ $.nodes.boQuery1.records[0] }} != null\\"}"}},"children":[{"type":"THEN","children":[{"id":"dataPatch","type":"NodeComponent","properties":{"tag":"dataPatch1","data":"{\\"target\\":\\"$.nodes.boQuery1.records[*]\\",\\"patch\\":{\\"BO_FIELD_USER\\":\\"{{ $.vars.newUser }}\\"}}"}},{"id":"boUpdate","type":"NodeComponent","properties":{"tag":"boUpdate1","data":"{\\"connectionId\\":\\"bpm-default\\",\\"boList\\":[{\\"boName\\":\\"BO_EU_API_TEST_MAIN\\",\\"sourcePath\\":\\"{{ $.nodes.boQuery1.records }}\\"}]}"}},{"id":"boQuery","type":"NodeComponent","properties":{"tag":"boQuery2","data":"{\\"connectionId\\":\\"bpm-default\\",\\"main\\":{\\"boName\\":\\"BO_EU_API_TEST_MAIN\\",\\"method\\":\\"list\\",\\"maxRecord\\":10,\\"conditionSourcePath\\":\\"{{ $.vars.conditions }}\\"}}"}}]},{"id":"response","type":"NodeComponent","properties":{"tag":"response1","data":"{\\"result\\":false,\\"msg\\":\\"查询无数据，已跳过更新\\"}"}}]}]}', 'BASIC', '[{"path":"$.vars.password","type":"text","defaultValue":"changeme","required":true},{"path":"$.vars.conditions","type":"array","required":true,"defaultValue":[{"fieldName":"BO_FIELD_TEXT","operator":"=","paramValue":"测试"}]},{"path":"$.vars.newUser","type":"text","required":true,"defaultValue":"张三-已更新"}]', '[{"name":"password","type":"string","source":"INPUT","required":true,"defaultValue":"changeme"},{"name":"conditions","type":"array","source":"INPUT","required":true,"defaultValue":[{"fieldName":"BO_FIELD_TEXT","operator":"=","paramValue":"测试"}]},{"name":"newUser","type":"string","source":"INPUT","required":true,"defaultValue":"张三-已更新"}]', sysdate(), '按查询结果分流：有数据则改并验证，无则跳过', 'USER', @db_seed_test_did, @db_seed_test_uid);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100005, 'bpm-bo-delete', 'BPM BO 条件清理（需 BPM 环境）', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"sessionCreate","type":"NodeComponent","properties":{"tag":"sessionCreate1","data":"{\\"connectionId\\":\\"bpm-default\\",\\"userName\\":\\"admin\\",\\"password\\":\\"{{ $.vars.password }}\\"}"}},{"id":"boQuery","type":"NodeComponent","properties":{"tag":"boQuery1","data":"{\\"connectionId\\":\\"bpm-default\\",\\"main\\":{\\"boName\\":\\"BO_EU_API_TEST_MAIN\\",\\"method\\":\\"list\\",\\"maxRecord\\":50,\\"conditionSourcePath\\":\\"{{ $.vars.conditions }}\\"}}"}},{"id":"boDelete","type":"NodeComponent","properties":{"tag":"boDelete1","data":"{\\"connectionId\\":\\"bpm-default\\",\\"method\\":\\"remove\\",\\"boList\\":[{\\"boName\\":\\"BO_EU_API_TEST_MAIN\\",\\"sourcePath\\":\\"{{ $.nodes.boQuery1.records }}\\"}]}"}}]}', 'BASIC', '[{"path":"$.vars.password","type":"text","defaultValue":"changeme","required":true},{"path":"$.vars.conditions","type":"array","required":true,"defaultValue":[{"fieldName":"BO_FIELD_TEXT","operator":"=","paramValue":"测试"}]}]', '[{"name":"password","type":"string","source":"INPUT","required":true,"defaultValue":"changeme"},{"name":"conditions","type":"array","source":"INPUT","required":true,"defaultValue":[{"fieldName":"BO_FIELD_TEXT","operator":"=","paramValue":"测试"}]}]', sysdate(), '按条件查出记录并按 ID 批量删除', 'USER', @db_seed_test_did, @db_seed_test_uid);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100006, 'bpm-rds-methods', 'BPM SQL 八方法全覆盖（需 BPM 环境）', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"sessionCreate","type":"NodeComponent","properties":{"tag":"sessionCreate1","data":"{\\"connectionId\\":\\"bpm-default\\",\\"userName\\":\\"admin\\",\\"password\\":\\"{{ $.vars.password }}\\"}"}},{"id":"rdsExecute","type":"NodeComponent","properties":{"tag":"rdsExecute1","data":"{\\"connectionId\\":\\"bpm-default\\",\\"rdsId\\":\\"3ed8f0e7-d7fc-451c-b73c-301a6f22fcea\\",\\"method\\":\\"update\\",\\"sql\\":\\"drop table if exists DATABUS_RDS_TEST\\"}"}},{"id":"rdsExecute","type":"NodeComponent","properties":{"tag":"rdsExecute2","data":"{\\"connectionId\\":\\"bpm-default\\",\\"rdsId\\":\\"3ed8f0e7-d7fc-451c-b73c-301a6f22fcea\\",\\"method\\":\\"update\\",\\"sql\\":\\"create table DATABUS_RDS_TEST (ID varchar(32) not null primary key, NAME varchar(64), AGE int, SALARY decimal(10,2))\\"}"}},{"id":"rdsExecute","type":"NodeComponent","properties":{"tag":"rdsExecute3","data":"{\\"connectionId\\":\\"bpm-default\\",\\"rdsId\\":\\"3ed8f0e7-d7fc-451c-b73c-301a6f22fcea\\",\\"method\\":\\"batch\\",\\"sql\\":\\"insert into DATABUS_RDS_TEST (ID, NAME, AGE, SALARY) values (?, ?, ?, ?)\\",\\"args\\":[[\\"t1\\",\\"张三\\",30,8800.5],[\\"t2\\",\\"李四\\",25,7600],[\\"t3\\",\\"王五\\",41,12000.75]]}"}},{"id":"rdsExecute","type":"NodeComponent","properties":{"tag":"rdsExecute4","data":"{\\"connectionId\\":\\"bpm-default\\",\\"rdsId\\":\\"3ed8f0e7-d7fc-451c-b73c-301a6f22fcea\\",\\"method\\":\\"getString\\",\\"sql\\":\\"select NAME from DATABUS_RDS_TEST where ID = ?\\",\\"args\\":[\\"t1\\"]}"}},{"id":"rdsExecute","type":"NodeComponent","properties":{"tag":"rdsExecute5","data":"{\\"connectionId\\":\\"bpm-default\\",\\"rdsId\\":\\"3ed8f0e7-d7fc-451c-b73c-301a6f22fcea\\",\\"method\\":\\"getInt\\",\\"sql\\":\\"select AGE from DATABUS_RDS_TEST where ID = ?\\",\\"args\\":[\\"t2\\"]}"}},{"id":"rdsExecute","type":"NodeComponent","properties":{"tag":"rdsExecute6","data":"{\\"connectionId\\":\\"bpm-default\\",\\"rdsId\\":\\"3ed8f0e7-d7fc-451c-b73c-301a6f22fcea\\",\\"method\\":\\"getLong\\",\\"sql\\":\\"select count(*) from DATABUS_RDS_TEST\\"}"}},{"id":"rdsExecute","type":"NodeComponent","properties":{"tag":"rdsExecute7","data":"{\\"connectionId\\":\\"bpm-default\\",\\"rdsId\\":\\"3ed8f0e7-d7fc-451c-b73c-301a6f22fcea\\",\\"method\\":\\"getDouble\\",\\"sql\\":\\"select SALARY from DATABUS_RDS_TEST where ID = ?\\",\\"args\\":[\\"t3\\"]}"}},{"id":"rdsExecute","type":"NodeComponent","properties":{"tag":"rdsExecute8","data":"{\\"connectionId\\":\\"bpm-default\\",\\"rdsId\\":\\"3ed8f0e7-d7fc-451c-b73c-301a6f22fcea\\",\\"method\\":\\"getMap\\",\\"sql\\":\\"select ID, NAME, AGE, SALARY from DATABUS_RDS_TEST where ID = ?\\",\\"args\\":[\\"t1\\"]}"}},{"id":"rdsExecute","type":"NodeComponent","properties":{"tag":"rdsExecute9","data":"{\\"connectionId\\":\\"bpm-default\\",\\"rdsId\\":\\"3ed8f0e7-d7fc-451c-b73c-301a6f22fcea\\",\\"method\\":\\"getMaps\\",\\"sql\\":\\"select ID, NAME, AGE, SALARY from DATABUS_RDS_TEST order by ID\\"}"}},{"id":"rdsExecute","type":"NodeComponent","properties":{"tag":"rdsExecute10","data":"{\\"connectionId\\":\\"bpm-default\\",\\"rdsId\\":\\"3ed8f0e7-d7fc-451c-b73c-301a6f22fcea\\",\\"method\\":\\"update\\",\\"sql\\":\\"update DATABUS_RDS_TEST set NAME = ? where ID = ?\\",\\"args\\":[\\"张三-改\\",\\"t1\\"]}"}},{"id":"rdsExecute","type":"NodeComponent","properties":{"tag":"rdsExecute11","data":"{\\"connectionId\\":\\"bpm-default\\",\\"rdsId\\":\\"3ed8f0e7-d7fc-451c-b73c-301a6f22fcea\\",\\"method\\":\\"batch\\",\\"sql\\":[\\"update DATABUS_RDS_TEST set AGE = AGE + 1 where ID = \'t2\'\\",\\"delete from DATABUS_RDS_TEST where ID = \'t3\'\\"]}"}},{"id":"rdsExecute","type":"NodeComponent","properties":{"tag":"rdsExecute12","data":"{\\"connectionId\\":\\"bpm-default\\",\\"rdsId\\":\\"3ed8f0e7-d7fc-451c-b73c-301a6f22fcea\\",\\"method\\":\\"getMaps\\",\\"sql\\":\\"select ID, NAME, AGE, SALARY from DATABUS_RDS_TEST order by ID\\"}"}},{"id":"rdsExecute","type":"NodeComponent","properties":{"tag":"rdsExecute13","data":"{\\"connectionId\\":\\"bpm-default\\",\\"rdsId\\":\\"3ed8f0e7-d7fc-451c-b73c-301a6f22fcea\\",\\"method\\":\\"update\\",\\"sql\\":\\"drop table DATABUS_RDS_TEST\\"}"}}]}', 'BASIC', '[{"path":"$.vars.password","type":"text","defaultValue":"changeme","required":true}]', '[{"name":"password","type":"string","source":"INPUT","required":true,"defaultValue":"changeme"}]', sysdate(), '临时表自清理，覆盖查询写入与批量两种模式', 'USER', @db_seed_test_did, @db_seed_test_uid);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100007, 'bpm-idcard-to-userid', 'BPM 身份证换用户（需 BPM 环境）', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"sessionCreate","type":"NodeComponent","properties":{"tag":"sessionCreate1","data":"{\\"connectionId\\":\\"bpm-default\\",\\"userName\\":\\"admin\\",\\"password\\":\\"{{ $.vars.password }}\\"}"}},{"id":"idCardToUserId","type":"NodeComponent","properties":{"tag":"idCardToUserId1","data":"{\\"connectionId\\":\\"bpm-default\\",\\"fields\\":[{\\"path\\":\\"{{ $.vars.idCards }}\\",\\"separator\\":\\",\\"},{\\"path\\":\\"{{ $.vars.idCardsPartial }}\\",\\"separator\\":\\",\\"}]}"}}]}', 'BASIC', '[{"path":"$.vars.password","type":"text","defaultValue":"changeme","required":true},{"path":"$.vars.idCards","type":"text","required":true,"defaultValue":"522121199701255412"},{"path":"$.vars.idCardsPartial","type":"text","required":true,"defaultValue":"522121199701255412,34010119900202002X"}]', '[{"name":"password","type":"string","source":"INPUT","required":true,"defaultValue":"changeme"},{"name":"idCards","type":"string","source":"INPUT","required":true,"defaultValue":"522121199701255412"},{"name":"idCardsPartial","type":"string","source":"INPUT","required":true,"defaultValue":"522121199701255412,34010119900202002X"}]', sysdate(), '逗号分隔身份证号批量换 userId 原地写回', 'USER', @db_seed_test_did, @db_seed_test_uid);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100008, 'bpm-idcard-all-miss', 'BPM 身份证全未命中（需 BPM 环境）', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"sessionCreate","type":"NodeComponent","properties":{"tag":"sessionCreate1","data":"{\\"connectionId\\":\\"bpm-default\\",\\"userName\\":\\"admin\\",\\"password\\":\\"{{ $.vars.password }}\\"}"}},{"id":"idCardToUserId","type":"NodeComponent","properties":{"tag":"idCardToUserId1","data":"{\\"connectionId\\":\\"bpm-default\\",\\"fields\\":[{\\"path\\":\\"{{ $.vars.idCards }}\\",\\"separator\\":\\",\\"}]}"}}]}', 'BASIC', '[{"path":"$.vars.password","type":"text","defaultValue":"changeme","required":true},{"path":"$.vars.idCards","type":"text","required":true,"defaultValue":"34010119900202002X,999999999999999999"}]', '[{"name":"password","type":"string","source":"INPUT","required":true,"defaultValue":"changeme"},{"name":"idCards","type":"string","source":"INPUT","required":true,"defaultValue":"34010119900202002X,999999999999999999"}]', sysdate(), '全部身份证查无用户，节点预期抛错中断', 'USER', @db_seed_test_did, @db_seed_test_uid);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, is_template, template_desc, template_sort, owner_type, create_dept, create_by)
values
  (1762000000000100009, 'local-flag', '入参开关（纯本地，无外部依赖）', 1, 'DRAFT', null, null, '{"type":"IF","condition":{"id":"condition","type":"NodeBooleanComponent","properties":{"tag":"condition1","data":"{\\"expression\\":\\"{{ $.vars.flag }}\\"}"}},"children":[{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue1","data":"{\\"value\\":\\"flag 为真\\"}"}},{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue2","data":"{\\"value\\":\\"flag 为假\\"}"}}]}', 'BASIC', '[{"path":"$.vars.flag","type":"boolean","defaultValue":true,"required":false}]', '[{"name":"flag","type":"boolean","source":"INPUT","required":false,"defaultValue":true}]', sysdate(), '按入参 flag 真假写不同赋值', '1', '入参开关驱动链路：通过链路入参登记表传入开关值控制行为，适合先理解「入参登记 → 试运行预填 → 必填校验」。', 20, 'SYSTEM', null, null);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100010, 'serial-all', '串行 THEN', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"httpRequest","type":"NodeComponent","properties":{"tag":"httpRequest1","data":"{\\"method\\":\\"GET\\",\\"url\\":\\"http://localhost:8080/auth/code\\"}"}},{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue1","data":"{\\"value\\":\\"串行演示\\"}"}},{"id":"fieldMap","type":"NodeComponent","properties":{"tag":"fieldMap1","data":"{\\"mappings\\":[{\\"from\\":\\"{{ $.nodes.httpRequest1.response.code }}\\",\\"to\\":\\"code\\"}]}"}},{"id":"response","type":"NodeComponent","properties":{"tag":"response1","data":"{\\"result\\":true,\\"msg\\":\\"{{ $.nodes.httpRequest1.response.msg }}\\",\\"dataPath\\":\\"{{ $.nodes.fieldMap1.result }}\\"}"}}]}', 'BASIC', null, sysdate(), '请求→赋值→映射→响应四类真组件串联', 'USER', @db_seed_test_did, @db_seed_test_uid);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100011, 'then-empty', '空 THEN 占位', 1, 'DRAFT', null, null, '{"type":"THEN","children":[]}', 'BASIC', null, sysdate(), '空 children 验证占位节点与 start 连边（结构展示）', 'USER', @db_seed_test_did, @db_seed_test_uid);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, variables, create_time, remark, is_template, template_desc, template_sort, owner_type, create_dept, create_by)
values
  (1762000000000100012, 'when-parallel', '并行 WHEN', 1, 'DRAFT', null, null, '{"type":"WHEN","children":[{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue1","data":"{\\"value\\":\\"并行 A\\"}"}},{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue2","data":"{\\"value\\":\\"并行 B\\"}"}},{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue3","data":"{\\"value\\":\\"并行 C\\"}"}}]}', 'BASIC', null, sysdate(), '三路赋值并行，验证扇出扇入与 junction 多入边', '1', '并行执行样板：多路任务同时运行、结果各自写回数据空间，理解 WHEN 与并发数据隔离。', 40, 'SYSTEM', null, null);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, is_template, template_desc, template_sort, owner_type, create_dept, create_by)
values
  (1762000000000100013, 'if-branch', '条件 IF 双分支', 1, 'DRAFT', null, null, '{"type":"IF","condition":{"id":"condition","type":"NodeBooleanComponent","properties":{"tag":"condition1","data":"{\\"expression\\":\\"{{ $.vars.code }} == 200\\"}"}},"children":[{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue1","data":"{\\"value\\":\\"code 命中\\"}"}},{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue2","data":"{\\"value\\":\\"code 未命中\\"}"}}]}', 'BASIC', '[{"path":"$.vars.code","type":"number","defaultValue":200,"required":false}]', '[{"name":"code","type":"number","source":"INPUT","required":false,"defaultValue":200}]', sysdate(), '按入参 code 是否等于 200 走不同赋值', '1', '条件分支样板：按数据内容判断后走不同处理路径，IF/THEN/ELSE 基本范式。', 30, 'SYSTEM', null, null);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100014, 'if-empty-false', 'IF 空假分支', 1, 'DRAFT', null, null, '{"type":"IF","condition":{"id":"condition","type":"NodeBooleanComponent","properties":{"tag":"condition1","data":"{\\"expression\\":\\"{{ $.vars.flag }}\\"}"}},"children":[{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue1","data":"{\\"value\\":\\"真分支执行\\"}"}}]}', 'BASIC', '[{"path":"$.vars.flag","type":"boolean","defaultValue":true,"required":false}]', '[{"name":"flag","type":"boolean","source":"INPUT","required":false,"defaultValue":true}]', sysdate(), '只有真分支，假分支为占位节点', 'USER', @db_seed_test_did, @db_seed_test_uid);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, is_template, template_desc, template_sort, owner_type, create_dept, create_by)
values
  (1762000000000100015, 'switch-cases', 'SWITCH 按值选分支（纯本地）', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"type":"SWITCH","properties":{"outletLabels":["caseA","caseB"]},"condition":{"id":"switchRoute","type":"NodeSwitchComponent","properties":{"tag":"switchRoute1","data":"{\\"source\\":\\"{{ $.vars.code }}\\",\\"cases\\":[{\\"value\\":\\"A\\",\\"target\\":\\"caseA\\"},{\\"value\\":\\"B\\",\\"target\\":\\"caseB\\"}]}"}},"children":[{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue1","data":"{\\"value\\":\\"命中 A 分支\\"}"}},{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue2","data":"{\\"value\\":\\"命中 B 分支\\"}"}}]},{"id":"response","type":"NodeComponent","properties":{"tag":"response1","data":"{\\"result\\":true,\\"msg\\":\\"路由完成\\"}"}}]}', 'BASIC', '[{"path":"$.vars.code","type":"text","defaultValue":"A","required":false}]', '[{"name":"code","type":"string","source":"INPUT","required":false,"defaultValue":"A"}]', sysdate(), '按 code 值命中对应 case 分支', '1', '按值路由样板：根据字段值命中多个分支之一（SWITCH），未命中报错与候选清单行为可试。', 70, 'SYSTEM', null, null);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, variables, create_time, remark, is_template, template_desc, template_sort, owner_type, create_dept, create_by)
values
  (1762000000000100016, 'for-count', 'FOR 计数循环（纯本地）', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"type":"FOR","condition":{"id":"forLoop","type":"NodeForComponent","properties":{"tag":"forLoop1","data":"{\\"count\\":3}"}},"children":[{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue1","data":"{\\"value\\":\\"{{ $.nodes.forLoop1.index }}\\"}"}}]},{"id":"response","type":"NodeComponent","properties":{"tag":"response1","data":"{\\"result\\":true,\\"dataPath\\":\\"{{ $.nodes.setValue1.value }}\\"}"}}]}', 'BASIC', null, sysdate(), '循环 3 轮，$.nodes.<循环标识>.index 下标写入数据空间', '1', '计数循环样板：固定次数重复处理，学习 FOR 配置与循环序号 $.nodes.<循环标识>.index 的用法。', 50, 'SYSTEM', null, null);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100017, 'while-loop', 'WHILE 循环（零次执行安全示例）', 1, 'DRAFT', null, null, '{"type":"WHILE","condition":{"id":"condition","type":"NodeBooleanComponent","properties":{"tag":"condition1","data":"{\\"expression\\":\\"{{ $.vars.flag }}\\"}"}},"children":[{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue1","data":"{\\"value\\":\\"循环体执行\\"}"}}]}', 'BASIC', '[{"path":"$.vars.flag","type":"boolean","defaultValue":false,"required":false}]', '[{"name":"flag","type":"boolean","source":"INPUT","required":false,"defaultValue":false}]', sysdate(), '条件为假时循环体零次执行', 'USER', @db_seed_test_did, @db_seed_test_uid);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, is_template, template_desc, template_sort, owner_type, create_dept, create_by)
values
  (1762000000000100018, 'iterator-items', 'ITERATOR 迭代数组（纯本地）', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"type":"ITERATOR","condition":{"id":"iteratorLoop","type":"NodeIteratorComponent","properties":{"tag":"iteratorLoop1","data":"{\\"source\\":\\"{{ $.vars.items }}\\"}"}},"children":[{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue1","data":"{\\"value\\":\\"{{ $.nodes.iteratorLoop1.item.name }}\\"}"}}]},{"id":"response","type":"NodeComponent","properties":{"tag":"response1","data":"{\\"result\\":true,\\"dataPath\\":\\"{{ $.nodes.setValue1.value }}\\"}"}}]}', 'BASIC', '[{"path":"$.vars.items","type":"array","defaultValue":[{"name":"甲"},{"name":"乙"},{"name":"丙"}],"required":false}]', '[{"name":"items","type":"array","source":"INPUT","required":false,"defaultValue":[{"name":"甲"},{"name":"乙"},{"name":"丙"}]}]', sysdate(), '迭代数组，$.nodes.<循环标识>.item 取每项名称', '1', '数组迭代样板：对入参数组逐条处理，业务批处理最常用范式，含单层/嵌套扩展提示。', 60, 'SYSTEM', null, null);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100019, 'iterator-nested', 'ITERATOR 双层嵌套（纯本地）', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"type":"ITERATOR","condition":{"id":"iteratorLoop","type":"NodeIteratorComponent","properties":{"tag":"iteratorLoop1","data":"{\\"source\\":\\"{{ $.vars.groups }}\\"}"}},"children":[{"type":"ITERATOR","condition":{"id":"iteratorLoop","type":"NodeIteratorComponent","properties":{"tag":"iteratorLoop2","data":"{\\"source\\":\\"{{ $.nodes.iteratorLoop1.item.users }}\\"}"}},"children":[{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue1","data":"{\\"value\\":\\"{{ $.nodes.iteratorLoop2.item.name }}\\"}"}}]}]},{"id":"response","type":"NodeComponent","properties":{"tag":"response1","data":"{\\"result\\":true,\\"dataPath\\":\\"{{ $.nodes.setValue1.value }}\\"}"}}]}', 'BASIC', '[{"path":"$.vars.groups","type":"array","defaultValue":[{"users":[{"name":"甲一"},{"name":"甲二"}]},{"users":[{"name":"乙一"}]}],"required":false}]', '[{"name":"groups","type":"array","source":"INPUT","required":false,"defaultValue":[{"users":[{"name":"甲一"},{"name":"甲二"}]},{"users":[{"name":"乙一"}]}]}]', sysdate(), '双层迭代：按所属循环标识取外层/内层序号与元素', 'USER', @db_seed_test_did, @db_seed_test_uid);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, variables, create_time, remark, is_template, template_desc, template_sort, owner_type, create_dept, create_by)
values
  (1762000000000100020, 'catch-flow', 'CATCH 异常捕获（真触发异常分支）', 1, 'DRAFT', null, null, '{"type":"CATCH","children":[{"id":"httpRequest","type":"NodeComponent","properties":{"tag":"httpRequest1","data":"{\\"method\\":\\"GET\\",\\"url\\":\\"http://127.0.0.1:9999/no-such-service\\"}"}},{"id":"response","type":"NodeComponent","properties":{"tag":"response1","data":"{\\"result\\":false,\\"msg\\":\\"下游不可用，已兜底\\"}"}}]}', 'BASIC', null, sysdate(), '请求不存在端口触发异常，响应组件兜底', '1', '异常捕获样板：节点失败时转入异常分支兜底，保证链路不中断的容错范式（真实触发异常路径）。', 80, 'SYSTEM', null, null);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100021, 'catch-empty', 'CATCH 空异常槽', 1, 'DRAFT', null, null, '{"type":"CATCH","children":[{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue1","data":"{\\"value\\":\\"正常执行\\"}"}}]}', 'BASIC', null, sysdate(), '仅正常主体，异常槽为占位节点', 'USER', @db_seed_test_did, @db_seed_test_uid);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100022, 'and-logic', 'AND 与逻辑', 1, 'DRAFT', null, null, '{"type":"AND","children":[{"id":"condition","type":"NodeBooleanComponent","properties":{"tag":"condition1","data":"{\\"expression\\":\\"{{ $.vars.a }}\\"}"}},{"id":"condition","type":"NodeBooleanComponent","properties":{"tag":"condition2","data":"{\\"expression\\":\\"{{ $.vars.b }}\\"}"}}]}', 'BASIC', '[{"path":"$.vars.a","type":"boolean","defaultValue":true,"required":false},{"path":"$.vars.b","type":"boolean","defaultValue":true,"required":false}]', '[{"name":"a","type":"boolean","source":"INPUT","required":false,"defaultValue":true},{"name":"b","type":"boolean","source":"INPUT","required":false,"defaultValue":true}]', sysdate(), '两个布尔条件取与（结构展示）', 'USER', @db_seed_test_did, @db_seed_test_uid);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100023, 'or-logic', 'OR 或逻辑', 1, 'DRAFT', null, null, '{"type":"OR","children":[{"id":"condition","type":"NodeBooleanComponent","properties":{"tag":"condition1","data":"{\\"expression\\":\\"{{ $.vars.a }}\\"}"}},{"id":"condition","type":"NodeBooleanComponent","properties":{"tag":"condition2","data":"{\\"expression\\":\\"{{ $.vars.b }}\\"}"}}]}', 'BASIC', '[{"path":"$.vars.a","type":"boolean","defaultValue":false,"required":false},{"path":"$.vars.b","type":"boolean","defaultValue":true,"required":false}]', '[{"name":"a","type":"boolean","source":"INPUT","required":false,"defaultValue":false},{"name":"b","type":"boolean","source":"INPUT","required":false,"defaultValue":true}]', sysdate(), '两个布尔条件取或（结构展示）', 'USER', @db_seed_test_did, @db_seed_test_uid);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100024, 'not-logic', 'NOT 非逻辑', 1, 'DRAFT', null, null, '{"type":"NOT","children":[{"id":"condition","type":"NodeBooleanComponent","properties":{"tag":"condition1","data":"{\\"expression\\":\\"{{ $.vars.flag }}\\"}"}}]}', 'BASIC', '[{"path":"$.vars.flag","type":"boolean","defaultValue":false,"required":false}]', '[{"name":"flag","type":"boolean","source":"INPUT","required":false,"defaultValue":false}]', sysdate(), '对布尔条件取反（结构展示）', 'USER', @db_seed_test_did, @db_seed_test_uid);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100025, 'chain-ref', 'CHAIN 子流程引用', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"subChain_demo","type":"CHAIN"}]}', 'BASIC', null, sysdate(), '引用子链 subChain_demo（结构展示，生成 EL：THEN(subChain_demo);）', 'USER', @db_seed_admin_did, @db_seed_admin_uid);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100026, 'nested-complex', '嵌套综合', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue0","data":"{\\"value\\":\\"串行头\\"}"}},{"type":"IF","condition":{"id":"condition","type":"NodeBooleanComponent","properties":{"tag":"condition1","data":"{\\"expression\\":\\"{{ $.vars.flag }}\\"}"}},"children":[{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue1","data":"{\\"value\\":\\"IF 真\\"}"}},{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue2","data":"{\\"value\\":\\"IF 假\\"}"}}]},{"type":"WHEN","children":[{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue3","data":"{\\"value\\":\\"并行 A\\"}"}},{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue4","data":"{\\"value\\":\\"并行 B\\"}"}}]}]}', 'BASIC', '[{"path":"$.vars.flag","type":"boolean","defaultValue":true,"required":false}]', '[{"name":"flag","type":"boolean","source":"INPUT","required":false,"defaultValue":true}]', sysdate(), 'THEN(赋值, IF(flag 双分支), WHEN(并行两路))', 'USER', @db_seed_test_did, @db_seed_test_uid);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100027, 'nested-catch-in-then', 'THEN 内嵌 CATCH（正常路径）', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue1","data":"{\\"value\\":\\"串行头\\"}"}},{"type":"CATCH","children":[{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue2","data":"{\\"value\\":\\"try 主体\\"}"}},{"id":"response","type":"NodeComponent","properties":{"tag":"response1","data":"{\\"result\\":false,\\"msg\\":\\"进入异常处理\\"}"}}]},{"id":"response","type":"NodeComponent","properties":{"tag":"response2","data":"{\\"result\\":true,\\"msg\\":\\"主流程完成\\"}"}}]}', 'BASIC', null, sysdate(), 'THEN 内嵌 CATCH，异常槽不触发', 'USER', @db_seed_test_did, @db_seed_test_uid);

-- chain-ref 引用的子链本体（非模板普通链，供 CHAIN 节点下拉选择；纯本地无入参；属主 admin 见头部例外注释）
insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100028, 'subChain_demo', '子链示例（被 chain-ref 引用）', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue1","data":"{\\"value\\":\\"子链执行\\"}"}},{"id":"response","type":"NodeComponent","properties":{"tag":"response1","data":"{\\"result\\":true,\\"msg\\":\\"subChain_demo 已执行\\"}"}}]}', 'BASIC', null, sysdate(), '被 chain-ref 的 CHAIN 节点引用，验证子流程下拉与运行时 chainMap 解析', 'USER', @db_seed_admin_did, @db_seed_admin_uid);
insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100029, 'catch-type-route', 'CATCH 按异常类型路由（纯本地·组件版）', 1, 'DRAFT', null, null, '{"type":"CATCH","children":[{"id":"exceptionThrower","type":"NodeComponent","properties":{"tag":"exceptionThrower1","data":"{\\"exceptionClass\\":\\"{{ $.vars.exceptionClass }}\\",\\"message\\":\\"模拟异常：{{ $.vars.exceptionClass }}\\"}"}},{"type":"THEN","children":[{"id":"exceptionInspect","type":"NodeComponent","properties":{"tag":"exceptionInspect1","data":"{\\"routes\\":[{\\"type\\":\\"ARGUMENT\\",\\"className\\":\\"java.lang.IllegalArgumentException\\"},{\\"type\\":\\"NPE\\",\\"className\\":\\"java.lang.NullPointerException\\"},{\\"type\\":\\"STATE\\",\\"className\\":\\"java.lang.IllegalStateException\\"}],\\"matchCause\\":true,\\"defaultType\\":\\"OTHER\\"}"}},{"type":"SWITCH","properties":{"outletLabels":["argHandler","npeHandler","stateHandler","otherHandler"]},"condition":{"id":"switchRoute","type":"NodeSwitchComponent","properties":{"tag":"exSwitch1","data":"{\\"source\\":\\"{{ $.nodes.exceptionInspect1.type }}\\",\\"cases\\":[{\\"value\\":\\"ARGUMENT\\",\\"target\\":\\"argHandler\\"},{\\"value\\":\\"NPE\\",\\"target\\":\\"npeHandler\\"},{\\"value\\":\\"STATE\\",\\"target\\":\\"stateHandler\\"},{\\"value\\":\\"OTHER\\",\\"target\\":\\"otherHandler\\"}]}"}},"children":[{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue1","data":"{\\"value\\":\\"参数异常已兜底：{{ $.nodes.exceptionInspect1.message }}\\"}"}},{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue2","data":"{\\"value\\":\\"空指针已兜底：{{ $.nodes.exceptionInspect1.message }}\\"}"}},{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue3","data":"{\\"value\\":\\"状态冲突已兜底：{{ $.nodes.exceptionInspect1.message }}\\"}"}},{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue4","data":"{\\"value\\":\\"其他异常已兜底：{{ $.nodes.exceptionInspect1.className }}\\"}"}}]},{"id":"response","type":"NodeComponent","properties":{"tag":"response1","data":"{\\"result\\":false,\\"msg\\":\\"异常已按类型路由：{{ $.nodes.exceptionInspect1.type }}\\",\\"dataPath\\":\\"{{ $.nodes.setValue1.value }}\\"}"}}]}]}', 'BASIC', '[{"path":"$.vars.exceptionClass","type":"text","defaultValue":"java.lang.IllegalArgumentException","required":false}]', '[{"name":"exceptionClass","type":"string","source":"INPUT","required":false,"defaultValue":"java.lang.IllegalArgumentException"}]', sysdate(), '零脚本 CATCH 分流示范：入参 exceptionClass 传异常全限定类名，exceptionThrower 抛异常，DO 内 exceptionInspect 按有序 instanceof 识别（支持子类/cause 链），SWITCH 四路兜底。测法：java.lang.IllegalArgumentException→ARGUMENT，java.lang.NullPointerException→NPE，java.lang.IllegalStateException→STATE，java.lang.RuntimeException→OTHER', 'USER', @db_seed_test_did, @db_seed_test_uid);

-- ----------------------------
-- 告警/邮件通道自测链路（2026-10-12 增，阶段5 监控体系落地·验收②）
-- 两条都是草稿（status=DRAFT）：需在链路工作台点发布、推 Rule-DB 后才可正式执行。
-- 告警引擎只认 databus_execution 记录，而试运行不落库（DatabusExecutor.executeByEl 不挂牌），
-- 故验 B 必须走正式执行。
-- ----------------------------
-- A：链路上发信。使用 Java 脚本原子组件 sendMail（databus_component 一行，
-- script_lang=java、script_body 为完整类源码，见 databus_component_seed.sql 的 sendMail 行），
-- 节点 id 引用组件编码 sendMail；收件人取入参 $.vars.mailTo（缺省 wjt123125@qq.com）。
insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100901, 'alert-test-send-mail', '告警测试·发信（sendMail 组件）', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"sendMail","type":"NodeComponent","properties":{"tag":"sendMail1","data":"{\\"mailTo\\":\\"{{ $.vars.mailTo }}\\",\\"mailSubject\\":\\"【数据总线自测】告警邮件通道\\",\\"mailText\\":\\"本邮件由链路 alert-test-send-mail 发出，收到即证明数据总线侧邮件通道可用。\\"}"}}]}', 'BASIC', '[{"path":"$.vars.mailTo","type":"text","defaultValue":"wjt123125@qq.com","required":false}]', '[{"name":"mailTo","type":"string","source":"INPUT","required":false,"defaultValue":"wjt123125@qq.com"}]', sysdate(), '邮件通道自测：发布后执行（或画布试运行）本链路，sendMail 组件调平台邮件通道发信，收件人取入参 $.vars.mailTo，缺省 wjt123125@qq.com。组件源码随 databus_component_seed.sql 灌库。', 'USER', @db_seed_test_did, @db_seed_test_uid);

-- B：随机失败。randomFail 组件（源码见 databus_component_seed.sql 第 20 行）每次执行按 0.8 概率抛异常，
-- 大概率失败、偶尔成功：配「连错 3 次」告警规则后很容易凑齐触发序列，偶尔的成功又能验证自动恢复。
-- 本行由旧版 alert-test-always-fail 改名而来，旧 code 的清场已在文件头部统一处理。
insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100902, 'alert-test-random-fail', '告警测试·随机失败（randomFail）', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"randomFail","type":"NodeComponent","properties":{"tag":"randomFail1","data":"{\\"failRate\\":0.8}"}}]}', 'BASIC', '[]', null, sysdate(), '告警引擎自测：发布后连续手动执行，八成随机失败、两成成功；连错 3 次触发 FIRING 告警，偶发成功后自动恢复，可无限循环复测（规则见 databus_alert_seed.sql）。', 'USER', @db_seed_test_did, @db_seed_test_uid);

-- ----------------------------
-- 闭包联审测试链组（2026-10-24 闭包联审）：主链 review-main-demo --chain-ref--> 子链 review-sub-demo
-- --NodeComponent--> 组件 reviewEcho（组件行由 databus_component_seed.sql ③ 灌入，需先跑该文件）。
-- 三者都不随市场种子上架，验证「上架主链连带依赖补 PENDING 单 → 审核详情页就地逐个通过 → 主链通过」。
-- 归属 admin（同 chain-ref/subChain_demo 三方闭环口径：admin 上架 → test1 审核）。
-- 前置：databus_component_seed.sql 已执行（reviewEcho 组件行存在，否则终审 gate 报「依赖组件已不存在」）。
-- ----------------------------
insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100030, 'review-sub-demo', '联审测试·子链', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"reviewEcho","type":"NodeComponent","properties":{"tag":"reviewEcho1","data":"{\\"value\\":\\"联审子链执行\\"}"}}]}', 'BASIC', null, sysdate(), '被 review-main-demo 的 CHAIN 节点引用，验证连带上架与就地联审', 'USER', @db_seed_admin_did, @db_seed_admin_uid);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100031, 'review-main-demo', '联审测试·主链', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"review-sub-demo","type":"CHAIN"}]}', 'BASIC', null, sysdate(), 'chain-ref 引用 review-sub-demo：上架本链应连带子链与 reviewEcho 组件各补一张 PENDING 审核单', 'USER', @db_seed_admin_did, @db_seed_admin_uid);

-- ----------------------------
-- JDBC 连接器实测链组（正本 docs/databus-jdbc-connector-plan.md §十一 阶段 B 验证清单第 2-4 条）
-- 六条链覆盖 dbQuery / dbExecute / dbBatch 三个脚本组件，全部指向连接 jdbc-mysql-demo。
-- 前置三件（缺一即执行报错，报错内容本身就是诊断线索）：
--   1) script/sql/databus_jdbc_demo_mysql.sql 已执行（建库 + databus_demo 账号 + 三张靶表）；
--   2) databus_connection.sql 的 1762000000000020003 行已灌入（jdbc-mysql-demo，enabled=Y）；
--   3) jdbc-mysql 连接器已装载：dev 走 application-dev.yml 的 dev-plugin-dir（需先
--      mvn -pl databus-connectors/databus-connector-jdbc-mysql -am package -DskipTests
--      把驱动放进 target/lib），生产走物料市场上传 {artifact}-{version}.zip 包并启用。
-- 六条都是草稿（status=DRAFT），发布走前端/接口 publish。归属 test（同大多数种子链）。
-- 验收看执行记录的数据空间，不用另配 setValue：
--   dbQuery   → 按 resultMode 只有一组：rows → $.nodes.<tag>.rows/.rowCount/.columns；
--               first → $.nodes.<tag>.row/.rowCount/.columns；scalar → $.nodes.<tag>.value（没有 rowCount/columns）
--   dbExecute → $.nodes.<tag>.affectedRows / .generatedKeys
--   dbBatch   → $.nodes.<tag>.affectedRows（数组，长度==参数组数）/ .batchCount
-- ----------------------------
insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100032, 'jdbc-query-rows', 'JDBC·多行查询（? 占位 + 动态参数）', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"dbQuery","type":"NodeComponent","properties":{"tag":"db1","data":"{\\"connectionId\\":\\"jdbc-mysql-demo\\",\\"sql\\":\\"select user_id, user_name, dept_id, salary, status from jdbc_org_user where dept_id = ? and status = ?\\",\\"args\\":[\\"{{ $.vars.deptId }}\\",\\"{{ $.vars.status }}\\"],\\"resultMode\\":\\"rows\\",\\"maxRows\\":100}"}}]}', 'BASIC', '[{"path":"$.vars.deptId","type":"number","defaultValue":103,"required":true},{"path":"$.vars.status","type":"text","defaultValue":"0","required":false}]', '[{"name":"deptId","type":"number","source":"INPUT","required":true,"defaultValue":103},{"name":"status","type":"string","source":"INPUT","required":false,"defaultValue":"0"}]', sysdate(), 'JDBC 最小闭环：验插件装载→建池→参数绑定→结果映射。期望 $.nodes.db1.rowCount=2（103 部门两人），rows 里 salary 是字符串（decimalAsString 默认 true）、user_name 中文不乱码。改 deptId=999 应得 rowCount=0、rows 为空数组、columns 也为空数组（列名从首行派生，0 行拿不到）。', 'USER', @db_seed_test_did, @db_seed_test_uid);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100033, 'jdbc-query-modes', 'JDBC·首行与标量（resultMode 三档）', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"dbQuery","type":"NodeComponent","properties":{"tag":"db2","data":"{\\"connectionId\\":\\"jdbc-mysql-demo\\",\\"sql\\":\\"select user_id, user_name, salary from jdbc_org_user where dept_id = ? order by salary desc\\",\\"args\\":[\\"{{ $.vars.deptId }}\\"],\\"resultMode\\":\\"first\\"}"}},{"id":"dbQuery","type":"NodeComponent","properties":{"tag":"db3","data":"{\\"connectionId\\":\\"jdbc-mysql-demo\\",\\"sql\\":\\"select count(*) from jdbc_org_user where dept_id = ?\\",\\"args\\":[\\"{{ $.vars.deptId }}\\"],\\"resultMode\\":\\"scalar\\",\\"scalarType\\":\\"int\\"}"}}]}', 'BASIC', '[{"path":"$.vars.deptId","type":"number","defaultValue":105,"required":true}]', '[{"name":"deptId","type":"number","source":"INPUT","required":true,"defaultValue":105}]', sysdate(), '验 resultMode 另两档：$.nodes.db2.row 是单个对象（首行，salary 最高的 u003），且 first 档只产出 row/rowCount/columns——数据空间里不该再出现 $.nodes.db2.rows 或 $.nodes.db2.value；$.nodes.db3.value 是数字 2 而不是字符串（scalarType=int 生效），scalar 档只有 value，rowCount/columns 一个都不写。同一连接两个节点应复用同一个池（连接池 key = connectionId + config 指纹）。', 'USER', @db_seed_test_did, @db_seed_test_uid);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100034, 'jdbc-type-matrix', 'JDBC·类型矩阵全量比对', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"dbQuery","type":"NodeComponent","properties":{"tag":"dbm","data":"{\\"connectionId\\":\\"jdbc-mysql-demo\\",\\"sql\\":\\"select * from jdbc_type_matrix order by id\\",\\"resultMode\\":\\"rows\\"}"}}]}', 'BASIC', null, sysdate(), 'JdbcResultMapper §7.1 逐列比对料。四行各有看点：full 行验各类型转换与时间格式（c_datetime 必须是 2026-10-31 13:45:09，不带 T/Z）、c_binary/c_varbinary/c_blob 是 Base64、c_json 走 default 兜底成字符串；snowflake 行验 c_bigint=1762000000000100001 转成 String（超 2^53 不丢精度）；all-null 行验所有列都是 null 而非空串或 0；empty-string 行验空串与 NULL 不被混同。', 'USER', @db_seed_test_did, @db_seed_test_uid);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100035, 'jdbc-execute-keys', 'JDBC·写入并回填自增主键', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"dbExecute","type":"NodeComponent","properties":{"tag":"dbw","data":"{\\"connectionId\\":\\"jdbc-mysql-demo\\",\\"sql\\":\\"insert into jdbc_write_log (user_id, action, payload) values (?, ?, ?)\\",\\"args\\":[\\"{{ $.vars.userId }}\\",\\"{{ $.vars.action }}\\",\\"{{ $.vars.payload }}\\"],\\"returnGeneratedKeys\\":true}"}}]}', 'BASIC', '[{"path":"$.vars.userId","type":"text","defaultValue":"u001","required":true},{"path":"$.vars.action","type":"text","defaultValue":"manual-test","required":true},{"path":"$.vars.payload","type":"text","defaultValue":"由链路写入","required":false}]', '[{"name":"userId","type":"string","source":"INPUT","required":true,"defaultValue":"u001"},{"name":"action","type":"string","source":"INPUT","required":true,"defaultValue":"manual-test"},{"name":"payload","type":"string","source":"INPUT","required":false,"defaultValue":"由链路写入"}]', sysdate(), '验 dbExecute：$.nodes.dbw.affectedRows=1，$.nodes.dbw.generatedKeys 是长度 1 的数组（新自增 id）。事务只包本组件内——执行完即提交，可去靶库 select * from jdbc_write_log 复核；重复执行会一直追加行。执行日志里应有 stmtType=INSERT（语句类型审计，不记 SQL 原文）。', 'USER', @db_seed_test_did, @db_seed_test_uid);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100036, 'jdbc-batch-write', 'JDBC·批量写入（单语句 + 参数组）', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"dbBatch","type":"NodeComponent","properties":{"tag":"dbb","data":"{\\"connectionId\\":\\"jdbc-mysql-demo\\",\\"sql\\":\\"insert into jdbc_write_log (user_id, action, payload) values (?, ?, ?)\\",\\"argsList\\":[[\\"{{ $.vars.userId }}\\",\\"batch-1\\",\\"第一组：动态参数\\"],[\\"u002\\",\\"batch-2\\",\\"第二组：字面量\\"],[\\"u003\\",\\"batch-3\\",\\"第三组：字面量\\"]],\\"batchSize\\":2}"}}]}', 'BASIC', '[{"path":"$.vars.userId","type":"text","defaultValue":"u001","required":true}]', '[{"name":"userId","type":"string","source":"INPUT","required":true,"defaultValue":"u001"}]', sysdate(), '验 dbBatch 单语句模式：三组参数、batchSize=2 → $.nodes.dbb.batchCount=2，$.nodes.dbb.affectedRows 长度必须是 3（每组一个值，不是每批一个）。整体一个事务：把第二组的表名改成不存在的列可验全批回滚（三组都不落库）。', 'USER', @db_seed_test_did, @db_seed_test_uid);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100037, 'jdbc-full-loop', 'JDBC·查完再写（节点产出跨节点引用）', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"dbQuery","type":"NodeComponent","properties":{"tag":"dbq","data":"{\\"connectionId\\":\\"jdbc-mysql-demo\\",\\"sql\\":\\"select user_id, user_name from jdbc_org_user where dept_id = ? order by user_id\\",\\"args\\":[\\"{{ $.vars.deptId }}\\"],\\"resultMode\\":\\"rows\\"}"}},{"id":"dbExecute","type":"NodeComponent","properties":{"tag":"dblog","data":"{\\"connectionId\\":\\"jdbc-mysql-demo\\",\\"sql\\":\\"insert into jdbc_write_log (user_id, action, payload) values (?, ?, ?)\\",\\"args\\":[\\"{{ $.nodes.dbq.rows[0].user_id }}\\",\\"sync\\",\\"部门 {{ $.vars.deptId }} 共 {{ $.nodes.dbq.rowCount }} 人，首人 {{ $.nodes.dbq.rows[0].user_name }}\\"],\\"returnGeneratedKeys\\":true}"}}]}', 'BASIC', '[{"path":"$.vars.deptId","type":"number","defaultValue":108,"required":true}]', '[{"name":"deptId","type":"number","source":"INPUT","required":true,"defaultValue":108}]', sysdate(), '验数据空间跨节点传递：第二个节点的 args 用 JSONPath 取第一个节点的产出（$.nodes.dbq.rows[0].user_id / $.nodes.dbq.rowCount）。期望 $.nodes.dblog.affectedRows=1，靶库里新行的 user_id=u005、payload 里嵌了 rowCount=2 与「钱七」。这条也顺带验中文在参数绑定路径上不乱码（不只是结果映射路径）。', 'USER', @db_seed_test_did, @db_seed_test_uid);

-- ----------------------------
-- AI 自纠轮数上限实测链（正本 docs/databus-agent-runtime.md §6 写链路步骤第 5 点）
-- 只含一个 setValue 占位节点：根 THEN 不能为空，否则 EL 校验直接报 node/chain is not exist；
-- 节点本身无业务语义，用途就是给 AI 反复 databus_chain_draft_save 改名，不依赖连接器与组件前置。
-- 用法：把 databus.agent.max-rounds 调小（如 2），一条消息内让 AI 连续写三次 → 第三次必被拦；
--       断言本链停在第二次的名字、该 run 的 databus_agent_snapshot 只有 2 行。
-- 归属 test（实测用 test 账号登录工作台）。
-- ----------------------------
insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100038, 'round_limit_zz', '轮数测试链', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"setValue","type":"NodeComponent","properties":{"tag":"setValue1","data":"{\\"value\\":\\"init\\"}"}}]}', 'BASIC', null, sysdate(), 'AI 自纠轮数上限（databus.agent.max-rounds）实测专用：单 setValue 占位节点保证 EL 校验能过。实测时连续改名三次，第三次应返回「本次对话已用完 N 轮纠错，请先确认现有结果或新开会话」，且本链与快照均无第三次结果。', 'USER', @db_seed_test_did, @db_seed_test_uid);

-- 文件入参自测：声明单文件/多文件两个入参，用 fileInfo 组件把文件名、大小、类型等写到 $.nodes.result
insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100903, 'file-input-demo', '文件入参演示', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"fileInfo","type":"NodeComponent","properties":{"tag":"fileInfo1","data":"{\\"sourcePath\\":\\"{{ $.vars.file }}\\"}"}},{"id":"fileInfo","type":"NodeComponent","properties":{"tag":"fileInfo2","data":"{\\"sourcePath\\":\\"{{ $.vars.files }}\\"}"}}]}', 'BASIC', '[{"path":"$.vars.file","type":"file","required":true},{"path":"$.vars.files","type":"files","required":true}]', '[{"name":"file","type":"object","source":"INPUT","required":true},{"name":"files","type":"array","source":"INPUT","required":true}]', sysdate(), '文件入参自测：上传单个文件与多个文件，执行后在 $.nodes.result.file / $.nodes.result.files 查看文件名、大小、类型与是否拿到内容', 'USER', @db_seed_test_did, @db_seed_test_uid);

-- ----------------------------
-- 引用标签展示测试链组：主链 label-main-demo --CHAIN--> 子链 label-sub-demo
-- 用来验证参数框非编辑态标签：变量说明、节点产出说明、子链出参说明、整对象引用与子路径引用；
-- 把 map1 的 from 改成 {{ $.input.value }} 再失焦可验证「上一步」标签（保存时前端会拍平回节点路径）。
-- 归属 test（同大多数种子链）。
-- ----------------------------
insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100904, 'label-sub-demo', '标签测试·子链', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"setValue","type":"NodeComponent","properties":{"tag":"subVal1","data":"{\\"value\\":\\"{{ $.vars.subOrderNo }}\\"}"}},{"id":"response","type":"NodeComponent","properties":{"tag":"subResp1","data":"{\\"result\\":true,\\"msg\\":\\"子链完成\\",\\"dataPath\\":\\"{{ $.nodes.subVal1.value }}\\"}"}}]}', 'BASIC', '[{"path":"$.vars.subOrderNo","type":"text","defaultValue":"SUB-20261224-001","required":false}]', '[{"name":"subOrderNo","type":"string","source":"INPUT","required":false,"defaultValue":"SUB-20261224-001","description":"子链出参：订单号","output":true}]', sysdate(), '引用标签展示测试：子链出参带说明，供主链 CHAIN 节点引用', 'USER', @db_seed_test_did, @db_seed_test_uid);

insert into databus_chain
  (id, chain_code, chain_name, version, status, el_expression, canvas_data, cmp_property, log_level, input_params, variables, create_time, remark, owner_type, create_dept, create_by)
values
  (1762000000000100905, 'label-main-demo', '标签测试·主链（含子链）', 1, 'DRAFT', null, null, '{"type":"THEN","children":[{"id":"setValue","type":"NodeComponent","properties":{"tag":"setVal1","data":"{\\"value\\":\\"{{ $.vars.bizOrderNo }}\\"}"}},{"id":"fieldMap","type":"NodeComponent","properties":{"tag":"map1","data":"{\\"mappings\\":[{\\"from\\":\\"{{ $.nodes.setVal1.value }}\\",\\"to\\":\\"orderNo\\"}]}"}},{"id":"label-sub-demo","type":"CHAIN","properties":{"tag":"subRun1","data":"{\\"inputs\\":[{\\"name\\":\\"subOrderNo\\",\\"value\\":\\"{{ $.nodes.map1.result.orderNo }}\\"}],\\"outputs\\":[{\\"name\\":\\"subOrderNo\\",\\"type\\":\\"string\\",\\"description\\":\\"子链出参：订单号\\"}]}"}},{"id":"fieldMap","type":"NodeComponent","properties":{"tag":"map2","data":"{\\"mappings\\":[{\\"from\\":\\"{{ $.nodes.map1.result.orderNo }}\\",\\"to\\":\\"orderNo\\"},{\\"from\\":\\"{{ $.nodes.subRun1.subOrderNo }}\\",\\"to\\":\\"subOrderNo\\"},{\\"from\\":\\"{{ $.vars.bizOrderNo }}\\",\\"to\\":\\"bizOrderNo\\"}]}"}},{"id":"response","type":"NodeComponent","properties":{"tag":"resp1","data":"{\\"result\\":true,\\"msg\\":\\"标签测试完成\\",\\"dataPath\\":\\"{{ $.nodes.map2.result }}\\"}"}}]}', 'BASIC', '[{"path":"$.vars.bizOrderNo","type":"text","defaultValue":"ORD-20261224-001","required":false}]', '[{"name":"bizOrderNo","type":"string","source":"INPUT","required":false,"defaultValue":"ORD-20261224-001","description":"业务订单号"}]', sysdate(), '引用标签展示测试：变量引用/节点产出说明/CHAIN 出参/整对象与子路径引用', 'USER', @db_seed_test_did, @db_seed_test_uid);