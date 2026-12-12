-- ----------------------------
-- 数据总线开放接口：应用 + 密钥种子（联调/自测直接可用）
--
-- 前置：databus_open_api.sql 已执行（三张表）。
-- 作用：省掉在「开放应用」tab 手工建应用、再签发令牌这一步，库里直接有可用身份：
--   应用：app_code = demo-erp（示例·ERP 同步），四个 scope 全开、不限链路、不限 IP、限流 600/分钟
--   密钥：key id = 1764000000000000002，长期有效
--   令牌：dbk_1764000000000000002_demo-seed-secret
--
-- 用法（后端地址按环境替换）：
--   curl -H "Authorization: Bearer dbk_1764000000000000002_demo-seed-secret" \
--        "http://127.0.0.1:8080/databus/open/executions/1"
--
-- 安全：这是明文写在仓库里的固定密钥，只能用于开发/联调；上生产前在本文件对应的库里
--       执行 delete，或在「开放应用 → 密钥」里吊销，改为按应用逐个签发。
--
-- 幂等：固定 id 先删后插，可重复执行；只覆盖这两行，不动手工建的应用与密钥。
-- ID 段：1764000000000000001（应用）/ 1764000000000000002（密钥），业务数据段，与菜单 id 段无关。
-- 算法：库里只存 secret 的 SHA-256（下方 6430931...），与 DatabusOpenAuthService 的校验口径一致；
--       令牌形态 dbk_<keyId>_<secret>，换 secret 时必须同步改 secret_hash 与令牌。
-- ----------------------------
set names utf8mb4;

delete from databus_open_key where id = 1764000000000000002;
delete from databus_open_app where id = 1764000000000000001;

insert into databus_open_app
  (id, app_code, app_name, tenant_id, allowed_chains, scopes, rate_limit, ip_allowlist,
   auth_type, status, remark, create_time, update_time, del_flag)
values
  (1764000000000000001, 'demo-erp', '示例·ERP 同步', null, null, 'upload,run,query,download', 600, null,
   'API_KEY', '0',
   '种子应用：联调用，四个 scope 全开、不限链路与 IP；生产请删除或收紧',
   sysdate(), sysdate(), '0');

insert into databus_open_key
  (id, app_id, key_prefix, secret_hash, status, expires_at, remark, create_time, update_time, del_flag)
values
  (1764000000000000002, 1764000000000000001, 'dbk_1764000000000000002',
   '64309311013827b3914807bcb9f5695fca9c4a9aba4de00c288985d569b6854a',
   '0', null, '种子密钥：明文 demo-seed-secret（仅本文件可见）', sysdate(), sysdate(), '0');
