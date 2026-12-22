package com.example.appointment.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;

/**
 * 旧表结构自动清理（v0.4 → v0.5 → v0.6 → v0.7 → v0.8），只处理 users 表，仅 MySQL，幂等。
 * <p>
 * v0.5：删 account / password_hash / must_change_pwd（旧的 NOT NULL 列会让新实体插入直接失败，
 * 典型报错 {@code Field 'account' doesn't have a default value}）。
 * v0.6：登录标识从 phone 改为 openid —— 新增 open_id 列、删掉 uk_users_phone_role、phone 改为可空。
 * v0.7：个人资料增加 真实姓名 real_name。
 * v0.8：师傅改为扫码绑定 —— 新增 bind_token / bind_expire，没 openid 的师傅行置为 PENDING。
 * <p>
 * ddl-auto=update 只会加列不会删列/改约束，所以这些动作必须显式做。
 * 想手工处理时直接执行 db/migration-v0.5.sql ~ db/migration-v0.12.sql。
 */
@Slf4j
@Component
@Order(0)
@RequiredArgsConstructor
public class LegacySchemaMigrator implements ApplicationRunner {

    private static final List<String> LEGACY_COLUMNS = List.of("account", "password_hash", "must_change_pwd");

    private final DataSource dataSource;
    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(ApplicationArguments args) {
        String product;
        String schema;
        try (Connection connection = dataSource.getConnection()) {
            product = connection.getMetaData().getDatabaseProductName();
            schema = connection.getCatalog();
        } catch (Exception e) {
            log.warn("读取数据库元信息失败，跳过表结构迁移：{}", e.getMessage());
            return;
        }
        if (product == null || !product.toLowerCase().contains("mysql")) {
            // H2（单元测试）等内存库由 ddl-auto 全新建表，不存在历史结构
            return;
        }
        List<String> failures = new ArrayList<>();
        cleanupLegacyColumns(schema, failures);
        migrateToOpenId(schema, failures);
        migrateProfileFields(schema, failures);
        migrateBindFields(schema, failures);
        migrateAppointmentStatusCheck(schema, failures);
        migrateAppointmentUserIdNullable(schema, failures);
        migrateServiceItemPrice(schema, failures);
        migrateAppointmentBillAmount(schema, failures);
        if (!failures.isEmpty()) {
            throw new IllegalStateException("表结构自动迁移未完成，请手工执行 db/migration-v0.5.sql ~ db/migration-v0.12.sql。"
                    + String.join("；", failures));
        }
    }

    /* ==================== v0.5：清理账号密码列 ==================== */

    private void cleanupLegacyColumns(String schema, List<String> failures) {
        List<String> present = jdbcTemplate.queryForList(
                "select lower(column_name) from information_schema.columns where table_schema = ? and table_name = 'users'",
                String.class, schema);
        List<String> legacy = new ArrayList<>();
        for (String column : LEGACY_COLUMNS) {
            if (present.contains(column)) {
                legacy.add(column);
            }
        }
        if (legacy.isEmpty()) {
            return;
        }
        log.warn("检测到 v0.4 旧字段 {}，开始清理 users 表结构", legacy);

        if (legacy.contains("account")) {
            // 老数据里 account 往往就是手机号，先补到 phone，避免丢联系号码
            try {
                int copied = jdbcTemplate.update(
                        "update users set phone = account where (phone is null or phone = '') and account regexp '^1[0-9]{10}$'");
                if (copied > 0) {
                    log.info("已把 {} 条旧 account 迁移到 phone", copied);
                }
            } catch (Exception e) {
                log.warn("account → phone 迁移跳过：{}", e.getMessage());
            }
        }

        for (String column : legacy) {
            dropIndexesOn(failures, schema, column);
            try {
                jdbcTemplate.execute("alter table users drop column `" + column + "`");
                log.info("已删除旧字段 users.{}", column);
            } catch (Exception e) {
                failures.add("删除字段 " + column + " 失败：" + e.getMessage());
            }
        }
    }

    /* ==================== v0.6：登录标识改为 openid ==================== */

    private void migrateToOpenId(String schema, List<String> failures) {
        List<String> columns = jdbcTemplate.queryForList(
                "select lower(column_name) from information_schema.columns where table_schema = ? and table_name = 'users'",
                String.class, schema);
        if (columns.isEmpty()) {
            // 表还没建出来，交给 ddl-auto
            return;
        }

        if (!columns.contains("open_id")) {
            try {
                jdbcTemplate.execute("alter table users add column open_id varchar(128) null after status");
                log.info("已新增 open_id 字段");
            } catch (Exception e) {
                failures.add("新增 open_id 字段失败：" + e.getMessage());
            }
        }
        if (!columns.contains("gender")) {
            try {
                jdbcTemplate.execute("alter table users add column gender int null");
                log.info("已新增 gender 字段");
            } catch (Exception e) {
                failures.add("新增 gender 字段失败：" + e.getMessage());
            }
        }

        // 手机号不再是登录标识：去掉 (phone, role) 唯一约束并允许为空
        try {
            if (indexExists(schema, "uk_users_phone_role")) {
                jdbcTemplate.execute("alter table users drop index uk_users_phone_role");
                log.info("已删除旧唯一索引 uk_users_phone_role");
            }
            jdbcTemplate.execute("alter table users modify phone varchar(20) null");
        } catch (Exception e) {
            failures.add("调整 phone 约束失败：" + e.getMessage());
        }

        try {
            if (!indexExists(schema, "uk_users_open_id_role")) {
                jdbcTemplate.execute("alter table users add unique key uk_users_open_id_role (open_id, role)");
                log.info("已创建唯一索引 uk_users_open_id_role(open_id, role)");
            }
        } catch (Exception e) {
            failures.add("创建唯一索引 uk_users_open_id_role 失败（可能存在重复 openid+角色）：" + e.getMessage());
        }
    }

    /* ==================== v0.7：个人资料补充字段 ==================== */

    private void migrateProfileFields(String schema, List<String> failures) {
        List<String> columns = jdbcTemplate.queryForList(
                "select lower(column_name) from information_schema.columns where table_schema = ? and table_name = 'users'",
                String.class, schema);
        if (columns.isEmpty()) {
            return;
        }
        if (!columns.contains("real_name")) {
            try {
                jdbcTemplate.execute("alter table users add column real_name varchar(32) null after avatar");
                log.info("已新增 real_name 字段");
            } catch (Exception e) {
                failures.add("新增 real_name 字段失败：" + e.getMessage());
            }
        }
    }

    /* ==================== v0.8：师傅扫码绑定字段 ==================== */

    private void migrateBindFields(String schema, List<String> failures) {
        List<String> columns = jdbcTemplate.queryForList(
                "select lower(column_name) from information_schema.columns where table_schema = ? and table_name = 'users'",
                String.class, schema);
        if (columns.isEmpty()) {
            return;
        }
        if (!columns.contains("bind_token")) {
            try {
                jdbcTemplate.execute("alter table users add column bind_token varchar(32) null after phone");
                log.info("已新增 bind_token 字段");
            } catch (Exception e) {
                failures.add("新增 bind_token 字段失败：" + e.getMessage());
            }
        }
        if (!columns.contains("bind_expire")) {
            try {
                jdbcTemplate.execute("alter table users add column bind_expire datetime null after bind_token");
                log.info("已新增 bind_expire 字段");
            } catch (Exception e) {
                failures.add("新增 bind_expire 字段失败：" + e.getMessage());
            }
        }
        migrateStatusCheck(schema, failures);
        try {
            // 老数据里没有 openid 的师傅行视为待绑定，避免他们出现在可预约列表
            int updated = jdbcTemplate.update(
                    "update users set status = 'PENDING' where role = 'WORKER' and open_id is null and status = 'ACTIVE'");
            if (updated > 0) {
                log.info("已有 {} 条未绑定 openid 的师傅记录标记为 PENDING", updated);
            }
        } catch (Exception e) {
            log.warn("把未绑定师傅标记为 PENDING 失败（可忽略）：{}", e.getMessage());
        }
    }

    /**
     * ddl-auto 早期建表时 Hibernate 给 users.status 生成了 check 约束，只允许 ACTIVE/BANNED；
     * 新增 PENDING 后这条约束会把「新建师傅」直接挡在数据库层，这里把它换成三值版本。
     */
    private void migrateStatusCheck(String schema, List<String> failures) {
        // v0.19：REVIEW → PENDING + need_review=1（「待审核」变成待服务的子状态）
        try {
            int flagged = jdbcTemplate.update("update appointments set need_review = 1 where status = 'REVIEW'");
            int mergedReview = jdbcTemplate.update("update appointments set status = 'PENDING' where status = 'REVIEW'");
            if (mergedReview > 0) {
                log.info("已把 {} 条待审核预约归并到 PENDING（待服务）并标记 need_review（其中 {} 条补标）",
                        mergedReview, flagged);
            }
        } catch (Exception e) {
            failures.add("归并 REVIEW 预约失败：" + e.getMessage());
        }

        List<String> clauses = jdbcTemplate.queryForList(
                "select check_clause from information_schema.check_constraints "
                        + "where constraint_schema = ? and constraint_name = 'users_chk_2'",
                String.class, schema);
        if (clauses.isEmpty()) {
            return;
        }
        if (clauses.get(0) != null && clauses.get(0).contains("PENDING")) {
            return;
        }
        try {
            jdbcTemplate.execute("alter table users drop check users_chk_2");
            jdbcTemplate.execute("alter table users add constraint users_chk_2 "
                    + "check (status in ('ACTIVE','BANNED','PENDING'))");
            log.info("已把 users.status 的检查约束更新为 ACTIVE/BANNED/PENDING");
        } catch (Exception e) {
            failures.add("更新 users.status 检查约束失败：" + e.getMessage());
        }
    }

    /**
     * v0.10 曾把「待审核」做成独立状态 REVIEW；v0.19 起状态统一成四个，
     * 待审核降级为 PENDING 的子状态（need_review=1）。这里把历史 REVIEW 归并掉，
     * 并把 status 的检查约束收敛到四值。
     */
    private void migrateAppointmentStatusCheck(String schema, List<String> failures) {
        // v0.12：去掉「已确认」中间态，历史 CONFIRMED 一律归并为 PENDING（待服务）
        try {
            int merged = jdbcTemplate.update("update appointments set status = 'PENDING' where status = 'CONFIRMED'");
            if (merged > 0) {
                log.info("已把 {} 条 CONFIRMED 预约归并到 PENDING（待服务）", merged);
            }
        } catch (Exception e) {
            failures.add("归并 CONFIRMED 预约失败：" + e.getMessage());
            return;
        }

        // v0.19：REVIEW → PENDING + need_review=1（「待审核」变成待服务的子状态）
        try {
            int flagged = jdbcTemplate.update("update appointments set need_review = 1 where status = 'REVIEW'");
            int mergedReview = jdbcTemplate.update("update appointments set status = 'PENDING' where status = 'REVIEW'");
            if (mergedReview > 0) {
                log.info("已把 {} 条待审核预约归并到 PENDING（待服务）并标记 need_review（其中 {} 条补标）",
                        mergedReview, flagged);
            }
        } catch (Exception e) {
            failures.add("归并 REVIEW 预约失败：" + e.getMessage());
        }

        List<String> clauses = jdbcTemplate.queryForList(
                "select check_clause from information_schema.check_constraints "
                        + "where constraint_schema = ? and constraint_name = 'appointments_chk_1'",
                String.class, schema);
        String clause = clauses.isEmpty() ? null : clauses.get(0);
        boolean upToDate = clause != null && clause.contains("PENDING")
                && clause.contains("COMPLETED") && clause.contains("REJECTED")
                && clause.contains("CANCELLED")
                && !clause.contains("CONFIRMED") && !clause.contains("REVIEW");
        if (!upToDate) {
            try {
                if (clause != null) {
                    jdbcTemplate.execute("alter table appointments drop check appointments_chk_1");
                }
                jdbcTemplate.execute("alter table appointments add constraint appointments_chk_1 "
                        + "check (status in ('PENDING','COMPLETED','REJECTED','CANCELLED'))");
                log.info("已把 appointments.status 的检查约束更新为 PENDING/COMPLETED/REJECTED/CANCELLED");
            } catch (Exception e) {
                failures.add("更新 appointments.status 检查约束失败：" + e.getMessage());
                return;
            }
        }

        // v0.13：以前「驳回」直接写成 CANCELLED，现按是否有驳回理由拆回 REJECTED
        try {
            int split = jdbcTemplate.update("update appointments set status = 'REJECTED' "
                    + "where status = 'CANCELLED' and reject_reason is not null");
            if (split > 0) {
                log.info("已把 {} 条带驳回理由的已取消预约改为已驳回", split);
            }
        } catch (Exception e) {
            failures.add("拆分已驳回/已取消失败：" + e.getMessage());
        }
    }

    /**
     * v0.15：代客单/现金单要记金额 —— appointments.bill_amount。
     */
    private void migrateAppointmentBillAmount(String schema, List<String> failures) {
        List<String> exists = jdbcTemplate.queryForList(
                "select column_name from information_schema.columns "
                        + "where table_schema = ? and table_name = 'appointments' and column_name = 'bill_amount'",
                String.class, schema);
        if (!exists.isEmpty()) {
            return;
        }
        try {
            jdbcTemplate.execute("alter table appointments add column bill_amount decimal(10,2) null "
                    + "comment '现金收费单合计金额（元）；扣次单为空'");
            log.info("已给 appointments 加账单金额列 bill_amount");
        } catch (Exception e) {
            failures.add("给 appointments 加 bill_amount 失败：" + e.getMessage());
        }
    }

    /**
     * v0.14：服务项目加「原价」——账单上显示项目价值，代客预约（无账号）按它出合计总价。
     */
    private void migrateServiceItemPrice(String schema, List<String> failures) {
        List<String> exists = jdbcTemplate.queryForList(
                "select column_name from information_schema.columns "
                        + "where table_schema = ? and table_name = 'service_items' and column_name = 'price'",
                String.class, schema);
        if (!exists.isEmpty()) {
            return;
        }
        try {
            jdbcTemplate.execute("alter table service_items add column price decimal(10,2) null "
                    + "comment '原价（元）：账单展示用' after item_desc");
            log.info("已给 service_items 加原价列 price");
        } catch (Exception e) {
            failures.add("给 service_items 加 price 失败：" + e.getMessage());
        }
    }

    /**
     * v0.11：代客预约支持新客 —— appointments.user_id 允许为空（不关联账号）。
     */
    private void migrateAppointmentUserIdNullable(String schema, List<String> failures) {
        List<String> nullable = jdbcTemplate.queryForList(
                "select is_nullable from information_schema.columns "
                        + "where table_schema = ? and table_name = 'appointments' and column_name = 'user_id'",
                String.class, schema);
        if (nullable.isEmpty() || "YES".equalsIgnoreCase(nullable.get(0))) {
            return;
        }
        try {
            jdbcTemplate.execute("alter table appointments modify column user_id bigint null "
                    + "comment '预约用户ID；代客预约的新客为空'");
            log.info("已把 appointments.user_id 改为可空，支持代客预约新客");
        } catch (Exception e) {
            failures.add("放开 appointments.user_id 非空约束失败：" + e.getMessage());
        }
    }

    private boolean indexExists(String schema, String index) {
        List<String> names = jdbcTemplate.queryForList(
                "select distinct index_name from information_schema.statistics "
                        + "where table_schema = ? and table_name = 'users' and index_name = ?",
                String.class, schema, index);
        return !names.isEmpty();
    }

    private void dropIndexesOn(List<String> failures, String schema, String column) {
        List<String> indexes = jdbcTemplate.queryForList(
                "select distinct index_name from information_schema.statistics "
                        + "where table_schema = ? and table_name = 'users' and column_name = ? and index_name <> 'PRIMARY'",
                String.class, schema, column);
        for (String index : indexes) {
            try {
                jdbcTemplate.execute("alter table users drop index `" + index + "`");
                log.info("已删除旧索引 {}({})", index, column);
            } catch (Exception e) {
                failures.add("删除索引 " + index + " 失败：" + e.getMessage());
            }
        }
    }
}