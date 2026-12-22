package com.example.appointment;

import com.example.appointment.domain.Role;
import com.example.appointment.domain.UserStatus;
import com.example.appointment.entity.User;
import com.example.appointment.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 计次卡：师傅充次数 -> 顾客预约 -> 完成时扣次数（可多项目）-> 流水可查；
 * 次数不足时整单失败、预约仍停在待服务。
 */
@SpringBootTest(properties = {
        // 单独一个内存库：本用例会建师傅，不能污染共用库里的「只有 1 个师傅」这类断言
        "spring.datasource.url=jdbc:h2:mem:quota-test;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class QuotaApiTest {

    private static final String ADMIN_OPEN_ID = "quota-test-admin";
    private static final String CUSTOMER_OPEN_ID = "quota-test-customer";
    private static final String WORKER_OPEN_ID = "quota-test-worker";
    private static final String CUSTOMER_PHONE = "13800001000";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Test
    void workerGrantsAndDeductsOnComplete() throws Exception {
        /* ---------- 1. 管理员 / 顾客 / 师傅 ---------- */
        User admin = new User();
        admin.setOpenId(ADMIN_OPEN_ID);
        admin.setRole(Role.ADMIN);
        admin.setStatus(UserStatus.ACTIVE);
        admin.setNickname("计次管理员");
        userRepository.save(admin);
        String adminToken = login(ADMIN_OPEN_ID);

        User customer = new User();
        customer.setOpenId(CUSTOMER_OPEN_ID);
        customer.setRole(Role.USER);
        customer.setStatus(UserStatus.ACTIVE);
        customer.setNickname("计次顾客");
        userRepository.save(customer);
        JsonNode customerLogin = ok(post("/api/auth/wx-login"), null, map("code", "mock-code", "openId", CUSTOMER_OPEN_ID));
        String customerToken = customerLogin.get("token").asText();
        long customerId = customerLogin.get("user").get("id").asLong();

        JsonNode workerCreate = ok(post("/api/admin/workers"), adminToken, map(
                "nickname", "计次师傅",
                "avatar", "https://example.com/quota-worker.png",
                "expertiseField", "推拿",
                "expertiseIntro", "计次测试"));
        long workerId = workerCreate.get("worker").get("id").asLong();
        String workerToken = ok(post("/api/auth/bind-worker"), null, map(
                "bindCode", workerCreate.get("bindCode").asText(),
                "code", "mock-code",
                "openId", WORKER_OPEN_ID)).get("token").asText();

        JsonNode itemA = ok(post("/api/admin/items"), adminToken, map("itemName", "全身推拿", "itemDesc", "60 分钟"));
        JsonNode itemB = ok(post("/api/admin/items"), adminToken, map("itemName", "肩颈放松", "itemDesc", "30 分钟"));
        long itemAId = itemA.get("id").asLong();
        long itemBId = itemB.get("id").asLong();

        /* ---------- 1.1 「其他」是通用项目，不能办计次卡 ---------- */
        long otherItemId = 0L;
        for (JsonNode node : ok(get("/api/admin/items"), adminToken, null)) {
            if ("其他".equals(node.get("itemName").asText())) {
                otherItemId = node.get("id").asLong();
            }
        }
        assertThat(otherItemId).isPositive();
        for (JsonNode node : ok(get("/api/worker/quotas/items"), workerToken, null)) {
            assertThat(node.get("itemName").asText()).isNotEqualTo("其他");
        }
        fail(post("/api/worker/quotas/grant"), workerToken, map(
                "userId", customerId, "itemId", otherItemId, "count", 1), 400);

        /* ---------- 2. 没充过值：余次列表是空的，不列一堆 0 ---------- */
        JsonNode quotas = ok(get("/api/worker/quotas/users/" + customerId), workerToken, null);
        assertThat(quotas.isEmpty()).isTrue();

        /* ---------- 3. 师傅充值：+5 次，写充值流水 ---------- */
        JsonNode granted = ok(post("/api/worker/quotas/grant"), workerToken, map(
                "userId", customerId,
                "itemId", itemAId,
                "count", 5,
                "remark", "办卡 5 次"));
        assertThat(granted.get("itemId").asLong()).isEqualTo(itemAId);
        assertThat(granted.get("remaining").asInt()).isEqualTo(5);
        /* 充过的项目才出现在列表里 */
        JsonNode afterGrant = ok(get("/api/worker/quotas/users/" + customerId), workerToken, null);
        assertThat(afterGrant.size()).isEqualTo(1);
        assertThat(afterGrant.get(0).get("itemId").asLong()).isEqualTo(itemAId);

        JsonNode logs = ok(get("/api/worker/quotas/logs?userId=" + customerId), workerToken, null);
        assertThat(logs.size()).isEqualTo(1);
        assertThat(logs.get(0).get("type").asText()).isEqualTo("grant");
        assertThat(logs.get(0).get("typeText").asText()).isEqualTo("充值");
        assertThat(logs.get(0).get("changeCount").asInt()).isEqualTo(5);
        assertThat(logs.get(0).get("remainingAfter").asInt()).isEqualTo(5);
        assertThat(logs.get(0).get("remark").asText()).isEqualTo("办卡 5 次");
        /* 单项目充值：主表记项目与余次，明细里也有一条，前端两种都能渲染 */
        assertThat(logs.get(0).get("items").size()).isEqualTo(1);
        assertThat(logs.get(0).get("items").get(0).get("itemName").asText()).isEqualTo("全身推拿");
        assertThat(logs.get(0).get("items").get(0).get("count").asInt()).isEqualTo(5);

        /* 充值当时没传凭据，事后在流水里补两张（一次可以补多张，往上加不覆盖） */
        JsonNode noProof = logs.get(0).get("proofs");
        assertThat(noProof == null || noProof.isNull() || noProof.isEmpty()).isTrue();
        long firstLogId = logs.get(0).get("id").asLong();
        JsonNode withProof = ok(post("/api/worker/quotas/logs/" + firstLogId + "/proof"), workerToken,
                map("proofs", List.of("/uploads/proof-a1.jpg", "/uploads/proof-a2.jpg")));
        assertThat(withProof.get("proofs").size()).isEqualTo(2);
        assertThat(withProof.get("proofs").get(1).asText()).isEqualTo("/uploads/proof-a2.jpg");
        assertThat(ok(get("/api/worker/quotas/logs?userId=" + customerId), workerToken, null)
                .get(0).get("proofs").get(0).asText()).isEqualTo("/uploads/proof-a1.jpg");

        /* 次数为 0 的充值请求直接拒绝 */
        fail(post("/api/worker/quotas/grant"), workerToken, map(
                "userId", customerId, "itemId", itemAId, "count", 0), 400);

        /* 顾客自己不能查别人的计次、也不能充值 */
        fail(get("/api/worker/quotas/users/" + customerId), customerToken, null, 403);

        /* ---------- 4. 顾客下单（待服务） ---------- */
        LocalDate bookDate = LocalDate.now().plusDays(1);
        JsonNode appointment = ok(post("/api/user/appointments"), customerToken, map(
                "workerId", workerId,
                "appointDate", bookDate.toString(),
                "appointTime", "09:00-10:00",
                "itemId", itemAId,
                "contactName", "计次顾客",
                "contactPhone", CUSTOMER_PHONE));
        long appointmentId = appointment.get("id").asLong();
        assertThat(appointment.get("status").asText()).isEqualTo("pending");

        /* ---------- 5. 扣次数：B 没充过 -> 整单失败，预约仍是待服务 ---------- */
        fail(post("/api/worker/appointments/" + appointmentId + "/complete"), workerToken, map(
                "deductions", List.of(
                        map("itemId", itemAId, "count", 2),
                        map("itemId", itemBId, "count", 1))), 400);
        assertThat(ok(get("/api/worker/appointments/" + appointmentId), workerToken, null)
                .get("status").asText()).isEqualTo("pending");
        assertThat(findQuota(ok(get("/api/worker/quotas/users/" + customerId), workerToken, null), itemAId))
                .isEqualTo(5);

        /* ---------- 6. 给 B 充 3 次，再一次性扣 A 2 次 + B 3 次，完成预约 ---------- */
        ok(post("/api/worker/quotas/grant"), workerToken, map(
                "userId", customerId, "itemId", itemBId, "count", 3, "remark", "体验 3 次",
                "proofs", List.of("/uploads/proof-b.jpg")));

        JsonNode completed = ok(post("/api/worker/appointments/" + appointmentId + "/complete"), workerToken, map(
                "deductions", List.of(
                        map("itemId", itemAId, "count", 2),
                        map("itemId", itemBId, "count", 3),
                        // 「其他」是预约时的占位项目，混进扣次明细里也不扣、不报次数不足
                        map("itemId", otherItemId, "count", 1)),
                "remark", "本次服务完成"));
        assertThat(completed.get("status").asText()).isEqualTo("completed");
        // 没传账单照片：状态仍是已完成（顾客侧文案不变），但 needBill=true 会挂进待处理单
        assertThat(completed.get("statusText").asText()).isEqualTo("已完成");
        assertThat(completed.get("needBill").asBoolean()).isTrue();
        assertThat(completed.has("billProof")).isFalse();
        assertThat(completed.get("completeTime").asText()).isNotBlank();

        JsonNode bills = ok(get("/api/worker/appointments/bills"), workerToken, null);
        assertThat(bills.size()).isEqualTo(1);
        assertThat(bills.get(0).get("id").asLong()).isEqualTo(appointmentId);

        /* 补账单照片：状态回「已完成」，待上传账单清空 */
        JsonNode billed = ok(post("/api/worker/appointments/" + appointmentId + "/bill"), workerToken,
                map("proof", "/uploads/bill-1.jpg,/uploads/bill-2.jpg"));
        assertThat(billed.get("statusText").asText()).isEqualTo("已完成");
        assertThat(billed.get("needBill").asBoolean()).isFalse();
        assertThat(billed.get("billProof").asText()).isEqualTo("/uploads/bill-1.jpg,/uploads/bill-2.jpg");
        assertThat(billed.get("billProofs").size()).isEqualTo(2);
        assertThat(ok(get("/api/worker/appointments/bills"), workerToken, null).size()).isZero();

        /* 只认本系统上传目录的路径 */
        fail(post("/api/worker/appointments/" + appointmentId + "/bill"), workerToken,
                map("proof", "https://evil.example.com/x.jpg"), 400);

        JsonNode after = ok(get("/api/worker/quotas/users/" + customerId), workerToken, null);
        assertThat(findQuota(after, itemAId)).isEqualTo(3);
        assertThat(findQuota(after, itemBId)).isZero();
        // 「其他」永远不出现在计次卡里
        assertThat(after.size()).isEqualTo(2);
        for (JsonNode node : after) {
            assertThat(node.get("itemName").asText()).isNotEqualTo("其他");
        }

        /* ---------- 7. 流水：两条充值 + 一条扣次（一次扣两个项目也只算一条） ---------- */
        JsonNode allLogs = ok(get("/api/worker/quotas/logs?userId=" + customerId), workerToken, null);
        assertThat(allLogs.size()).isEqualTo(3);
        JsonNode latest = allLogs.get(0);
        assertThat(latest.get("type").asText()).isEqualTo("deduct");
        // -2（A）+ -3（B）= 总 -5，主表不再记单个项目的余次，明细里一项一行
        assertThat(latest.get("changeCount").asInt()).isEqualTo(-5);
        // 全局 Jackson 去空，多项目流水这两列直接不出现
        assertThat(latest.has("itemId")).isFalse();
        assertThat(latest.has("remainingAfter")).isFalse();
        assertThat(latest.get("itemName").asText()).isEqualTo("2 个项目");
        assertThat(latest.get("appointmentId").asLong()).isEqualTo(appointmentId);
        assertThat(latest.get("remark").asText()).isEqualTo("本次服务完成");
        JsonNode deductDetails = latest.get("items");
        assertThat(deductDetails.size()).isEqualTo(2);
        assertThat(deductDetails.get(0).get("itemId").asLong()).isEqualTo(itemAId);
        assertThat(deductDetails.get(0).get("itemName").asText()).isEqualTo("全身推拿");
        assertThat(deductDetails.get(0).get("count").asInt()).isEqualTo(-2);
        assertThat(deductDetails.get(0).get("remainingAfter").asInt()).isEqualTo(3);
        assertThat(deductDetails.get(1).get("itemId").asLong()).isEqualTo(itemBId);
        assertThat(deductDetails.get(1).get("count").asInt()).isEqualTo(-3);
        assertThat(deductDetails.get(1).get("remainingAfter").asInt()).isZero();

        /* 直接带凭据充的那条，流水里能取回凭据 */
        JsonNode grantB = allLogs.get(1);
        assertThat(grantB.get("remark").asText()).isEqualTo("体验 3 次");
        assertThat(grantB.get("proofs").get(0).asText()).isEqualTo("/uploads/proof-b.jpg");
        assertThat(allLogs.get(2).get("itemId").asLong()).isEqualTo(itemAId);
        assertThat(allLogs.get(2).get("changeCount").asInt()).isEqualTo(5);

        /* 扣次流水不需要凭据，也不允许补 */
        fail(post("/api/worker/quotas/logs/" + latest.get("id").asLong() + "/proof"), workerToken,
                map("proofs", List.of("/uploads/x.jpg")), 400);

        /* ---------- 8. 已完成不能再扣一次 ---------- */
        fail(post("/api/worker/appointments/" + appointmentId + "/complete"), workerToken, map(
                "deductions", List.of(map("itemId", itemAId, "count", 1))), 400);
        assertThat(findQuota(ok(get("/api/worker/quotas/users/" + customerId), workerToken, null), itemAId))
                .isEqualTo(3);

        /* ---------- 9. 一次充多个项目：备注、凭据整单共用 ---------- */
        JsonNode batch = ok(post("/api/worker/quotas/grant-batch"), workerToken, map(
                "userId", customerId,
                "remark", "一次充两个",
                "proofs", List.of("/uploads/batch-1.jpg", "/uploads/batch-2.jpg"),
                "items", List.of(
                        map("itemId", itemAId, "count", 2),
                        map("itemId", itemBId, "count", 4))));
        assertThat(batch.size()).isEqualTo(2);
        JsonNode batchQuotas = ok(get("/api/worker/quotas/users/" + customerId), workerToken, null);
        assertThat(findQuota(batchQuotas, itemAId)).isEqualTo(5);
        assertThat(findQuota(batchQuotas, itemBId)).isEqualTo(4);
        JsonNode batchLogs = ok(get("/api/worker/quotas/logs?userId=" + customerId), workerToken, null);
        // 整单只落一条流水，凭据只存一份
        assertThat(batchLogs.size()).isEqualTo(4);
        JsonNode batchLog = batchLogs.get(0);
        assertThat(batchLog.get("remark").asText()).isEqualTo("一次充两个");
        assertThat(batchLog.get("type").asText()).isEqualTo("grant");
        assertThat(batchLog.get("changeCount").asInt()).isEqualTo(6);
        assertThat(batchLog.has("itemId")).isFalse();
        assertThat(batchLog.get("itemName").asText()).isEqualTo("2 个项目");
        assertThat(batchLog.get("proofs").size()).isEqualTo(2);
        assertThat(batchLog.get("proofs").get(1).asText()).isEqualTo("/uploads/batch-2.jpg");
        JsonNode batchDetails = batchLog.get("items");
        assertThat(batchDetails.size()).isEqualTo(2);
        assertThat(batchDetails.get(0).get("itemId").asLong()).isEqualTo(itemAId);
        assertThat(batchDetails.get(0).get("count").asInt()).isEqualTo(2);
        assertThat(batchDetails.get(0).get("remainingAfter").asInt()).isEqualTo(5);
        assertThat(batchDetails.get(1).get("itemId").asLong()).isEqualTo(itemBId);
        assertThat(batchDetails.get(1).get("count").asInt()).isEqualTo(4);
        assertThat(batchDetails.get(1).get("remainingAfter").asInt()).isEqualTo(4);

        /* 批量里夹一个「其他」：整单拒绝，前面的也不生效 */
        fail(post("/api/worker/quotas/grant-batch"), workerToken, map(
                "userId", customerId,
                "items", List.of(
                        map("itemId", itemAId, "count", 1),
                        map("itemId", otherItemId, "count", 1))), 400);
        assertThat(findQuota(ok(get("/api/worker/quotas/users/" + customerId), workerToken, null), itemAId))
                .isEqualTo(5);
    }

    /* ==================== 测试辅助 ==================== */

    private int findQuota(JsonNode quotas, long itemId) {
        for (JsonNode node : quotas) {
            if (node.get("itemId").asLong() == itemId) {
                return node.get("remaining").asInt();
            }
        }
        throw new AssertionError("没有找到项目 " + itemId + " 的余次：" + quotas);
    }

    private String login(String openId) throws Exception {
        return ok(post("/api/auth/wx-login"), null, map("code", "mock-code", "openId", openId))
                .get("token").asText();
    }

    private JsonNode ok(MockHttpServletRequestBuilder builder, String token, Object body) throws Exception {
        JsonNode node = perform(builder, token, body);
        assertThat(node.get("code").asInt()).as(node.toString()).isZero();
        return node.get("data");
    }

    private void fail(MockHttpServletRequestBuilder builder, String token, Object body, int expectedStatus) throws Exception {
        var result = mockMvc.perform(withBody(withToken(builder, token), body)).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(expectedStatus);
        String content = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(content).isNotBlank();
        assertThat(objectMapper.readTree(content).get("code").asInt()).isNotZero();
    }

    private JsonNode perform(MockHttpServletRequestBuilder builder, String token, Object body) throws Exception {
        String content = mockMvc.perform(withBody(withToken(builder, token), body)).andReturn()
                .getResponse().getContentAsString(StandardCharsets.UTF_8);
        return objectMapper.readTree(content);
    }

    private MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder builder, String token) {
        return token == null ? builder : builder.header("Authorization", "Bearer " + token);
    }

    private MockHttpServletRequestBuilder withBody(MockHttpServletRequestBuilder builder, Object body) throws Exception {
        if (body == null) {
            return builder;
        }
        return builder.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body));
    }

    private Map<String, Object> map(Object... pairs) {
        Map<String, Object> map = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put((String) pairs[i], pairs[i + 1]);
        }
        return map;
    }
}
