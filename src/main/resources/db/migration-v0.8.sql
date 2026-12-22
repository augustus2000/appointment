-- v0.8：师傅改为「后台建记录 + 微信扫码绑定」
-- 新建师傅时 open_id 为空、status=PENDING，并生成一次性绑定码；师傅扫码后回填 open_id。
alter table users
    modify column status varchar(16) not null default 'ACTIVE' comment 'ACTIVE/BANNED/PENDING（待绑定）';

alter table users
    add column bind_token varchar(32) null comment '师傅绑定用一次性绑定码' after phone,
    add column bind_expire datetime null comment '绑定码过期时间' after bind_token;

-- 老数据：没有 open_id 的师傅行视为待绑定
update users set status = 'PENDING' where role = 'WORKER' and open_id is null and status = 'ACTIVE';

-- ddl-auto 早期建表时 Hibernate 生成的 check 约束只允许 ACTIVE/BANNED，新增 PENDING 前必须先换掉
alter table users drop check users_chk_2;
alter table users add constraint users_chk_2 check (status in ('ACTIVE','BANNED','PENDING'));
