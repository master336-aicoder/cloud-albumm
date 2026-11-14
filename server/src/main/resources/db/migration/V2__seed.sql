-- =============================================================
-- CloudAlbum seed (V2)
-- 账号口令：admin / CloudAlbum@2026，family / Family@2026
-- 口令为 Argon2id 哈希（m=64MiB,t=3,p=4），由构建期 HashGen 生成后固化。
-- =============================================================

INSERT INTO app_user (username, password_hash, display_name, role, timezone) VALUES
 ('admin',  '$argon2id$v=19$m=65536,t=3,p=4$vtBeouIVDUoCvK2ypN11AQ$Ksn59zFEzIuA6MW5ac4dlEyYMryteBaGqVaJYOOmiXw',  '管理员',   'OWNER',  'Asia/Shanghai'),
 ('family', '$argon2id$v=19$m=65536,t=3,p=4$11S4ZnROkLOtNL1TPtXdGg$LijDL3YB6GgQ/LFmpBBUI7fViYh5LcSwCHLq/0raTfg', '家人只读', 'VIEWER', 'Asia/Shanghai');

INSERT INTO family_group (name, owner_id) VALUES ('我的家庭', 1);
INSERT INTO membership (group_id, user_id, role) VALUES (1, 1, 'OWNER'), (1, 2, 'VIEWER');

INSERT INTO storage_backend (name, protocol, config_json, root_path, read_only, status) VALUES
 ('演示图库', 'local', '{}', './data/sample-photos', FALSE, 'UNKNOWN'),
 ('模拟网盘', 'mock',  '{}', '/',                     TRUE,  'ONLINE');

INSERT INTO library (name, owner_id, group_id, description) VALUES ('家庭相册', 1, 1, '默认媒体库');
INSERT INTO library_backend (library_id, backend_id) VALUES (1, 1), (1, 2);

INSERT INTO tag (library_id, name, created_by) VALUES (1,'旅行',1), (1,'孩子',1), (1,'工作',1);
INSERT INTO album (library_id, owner_id, name, description) VALUES (1,1,'2026 春节','全家福与年夜饭');
INSERT INTO person (library_id, name, cluster_key, face_count) VALUES (1,'未命名人物 1','ph-0001',0);

INSERT INTO sys_config (config_key, config_value) VALUES
 ('app.instance.name', 'CloudAlbum'),
 ('share.default.ttl.days', '7'),
 ('thumb.sizes', 's:320,m:800,l:1600');