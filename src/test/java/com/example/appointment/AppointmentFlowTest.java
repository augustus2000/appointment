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
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * 端到端冒烟测试：微信 openid 登录（首次完善资料）-> 管理员建师傅/项目 -> 师傅设置不可约时段 -> 用户预约
 * -> 师傅处理 -> 代客预约 -> 多身份选择。
 * <p>
 * mock 模式（app.wx.mock-enabled=true）下用请求体里的 openId 模拟微信返回的 openid；
 * 管理员不再靠启动配置创建，测试里直接往库里写一条 ADMIN 记录。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AppointmentFlowTest {

    private static final String ADMIN_OPEN_ID = "test-openid-admin";
    private static final String CUSTOMER_OPEN_ID = "openid-customer-001";
    private static final String WORKER_OPEN_ID = "openid-worker-001";
    private static final String CUSTOMER_PHONE = "13800000001";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Test
    void fullFlow() throws Exception {
        /* ---------- 1. 首次登录：openid 不存在 → 要求完善资料 ---------- */
        JsonNode first = ok(post("/api/auth/wx-login"), null, map("code", "mock-code", "openId", CUSTOMER_OPEN_ID));
        assertThat(first.get("needProfile").asBoolean()).isTrue();
        assertThat(first.hasNonNull("token")).isFalse();
        String profileTicket = first.get("profileTicket").asText();
        assertThat(profileTicket).isNotBlank();

        /* 资料不完整不允许创建 */
        fail(post("/api/auth/wx-profile"), null, map("ticket", profileTicket, "nickname", ""), 400);

        /* 完善资料：昵称 / 头像 / 性别 / 可选手机号 */
        JsonNode registered = ok(post("/api/auth/wx-profile"), null, map(
                "ticket", profileTicket,
                "nickname", "张三",
                "avatar", "https://example.com/avatar.png",
                "gender", 1,
                "phone", CUSTOMER_PHONE));
        String userToken = registered.get("token").asText();
        long userId = registered.get("user").get("id").asLong();
        assertThat(registered.get("user").get("role").asText()).isEqualTo("user");
        assertThat(registered.get("user").has("openId")).isFalse();
        assertThat(registered.get("user").get("gender").asInt()).isEqualTo(1);
        assertThat(registered.get("user").has("account")).isFalse();

        /* 同一 openid 再次登录：直接发 token，不重复建号 */
        JsonNode again = ok(post("/api/auth/wx-login"), null, map("code", "mock-code", "openId", CUSTOMER_OPEN_ID));
        assertThat(again.get("user").get("id").asLong()).isEqualTo(userId);
        assertThat(again.get("user").has("openId")).isFalse();

        /* 账号密码登录通道已彻底移除 */
        expectStatus(post("/api/auth/login"), null, map("account", "admin", "password", "Admin@123456"), 404);

        /* 票据伪造 / 过期一律拒绝 */
        fail(post("/api/auth/wx-profile"), null, map("ticket", "not-a-ticket", "nickname", "李四"), 400);

        /* ---------- 2. 管理员用 openid 登录 ---------- */
        User admin = new User();
        admin.setOpenId(ADMIN_OPEN_ID);
        admin.setRole(Role.ADMIN);
        admin.setStatus(UserStatus.ACTIVE);
        admin.setNickname("测试管理员");
        userRepository.save(admin);
        String adminToken = ok(post("/api/auth/wx-login"), null, map("code", "mock-code", "openId", ADMIN_OPEN_ID))
                .get("token").asText();
        assertThat(ok(get("/api/me"), adminToken, null).get("role").asText()).isEqualTo("admin");

        /* ---------- 3. 管理员新建师傅：先落「待绑定」，生成一次性绑定码 ---------- */
        JsonNode workerCreate = ok(post("/api/admin/workers"), adminToken, map(
                "nickname", "李师傅",
                "avatar", "https://example.com/avatar.png",
                "phone", "13900000001",
                "expertiseField", "空调清洗",
                "expertiseIntro", "十年空调清洗经验"));
        JsonNode worker = workerCreate.get("worker");
        long workerId = worker.get("id").asLong();
        assertThat(worker.get("status").asText()).isEqualTo("pending");
        assertThat(worker.hasNonNull("openId")).isFalse();
        assertThat(worker.has("account")).isFalse();
        String bindCode = workerCreate.get("bindCode").asText();
        assertThat(bindCode).hasSize(8);
        assertThat(workerCreate.get("bindExpireAt").asText()).isNotBlank();

        /* 无效绑定码直接拒绝 */
        fail(post("/api/auth/bind-worker"), null,
                map("bindCode", "ZZZZZZZZ", "code", "mock-code", "openId", WORKER_OPEN_ID), 400);

        /* 师傅用自己的微信扫码绑定：openid 写到这条记录，状态转 active */
        JsonNode bound = ok(post("/api/auth/bind-worker"), null,
                map("bindCode", bindCode, "code", "mock-code", "openId", WORKER_OPEN_ID));
        assertThat(bound.get("user").get("role").asText()).isEqualTo("worker");
        assertThat(bound.get("user").has("openId")).isFalse();
        String workerToken = bound.get("token").asText();

        /* 绑定码一次性：同一个码不能再被扫一次 */
        fail(post("/api/auth/bind-worker"), null,
                map("bindCode", bindCode, "code", "mock-code", "openId", WORKER_OPEN_ID), 400);

        /* 师傅手机号只是联系号码，可以留空 */
        JsonNode workerNoPhoneCreate = ok(post("/api/admin/workers"), adminToken, map(
                "nickname", "赵师傅",
                "avatar", "https://example.com/avatar3.png",
                "expertiseField", "保洁",
                "expertiseIntro", "两年保洁经验"));
        JsonNode workerNoPhone = workerNoPhoneCreate.get("worker");
        assertThat(workerNoPhone.hasNonNull("phone")).isFalse();
        ok(post("/api/auth/bind-worker"), null, map(
                "bindCode", workerNoPhoneCreate.get("bindCode").asText(),
                "code", "mock-code",
                "openId", "openid-worker-no-phone"));
        ok(patch("/api/admin/workers/" + workerNoPhone.get("id").asLong() + "/status"), adminToken,
                map("status", "banned"));

        /* 同一个微信不能绑定第二条师傅记录 */
        JsonNode anotherCreate = ok(post("/api/admin/workers"), adminToken, map(
                "nickname", "重复师傅",
                "avatar", "https://example.com/avatar4.png",
                "expertiseField", "保洁",
                "expertiseIntro", "重复 openid"));
        fail(post("/api/auth/bind-worker"), null, map(
                "bindCode", anotherCreate.get("bindCode").asText(),
                "code", "mock-code",
                "openId", WORKER_OPEN_ID), 400);

        /* ---------- 4. 管理员创建服务项目 ---------- */
        JsonNode item = ok(post("/api/admin/items"), adminToken,
                map("itemName", "挂机空调清洗", "itemDesc", "含滤网、蒸发器清洗"));
        long itemId = item.get("id").asLong();

        /* ---------- 5. 师傅设置自己的不可约时段（按天 + 时段多选） ---------- */
        LocalDate bookDate = LocalDate.now().plusDays(1);
        LocalDate blockedDate = LocalDate.now().plusDays(3);
        JsonNode blockSaved = ok(put("/api/worker/block-slots"), workerToken,
                map("date", blockedDate.toString(), "slots", java.util.List.of("09:00-09:30", "10:00-10:30")));
        assertThat(blockSaved.get("slots").size()).isEqualTo(2);
        /* 不可约设置不再限制两周，可以提前封任意未来日期 */
        ok(put("/api/worker/block-slots"), workerToken,
                map("date", LocalDate.now().plusDays(40).toString(), "slots", java.util.List.of("09:00-09:30")));
        ok(put("/api/worker/block-slots"), workerToken,
                map("date", LocalDate.now().plusDays(40).toString(), "slots", java.util.List.of()));
        /* 非法时段拒绝 */
        fail(put("/api/worker/block-slots"), workerToken,
                map("date", blockedDate.toString(), "slots", java.util.List.of("21:00-22:00")), 400);

        /* ---------- 6. 用户查询可预约资源 ---------- */
        JsonNode calendar = ok(get("/api/user/calendar"), userToken, null);
        assertThat(calendar.get("maxDate").asText()).isEqualTo(bookDate.plusDays(12).toString());
        JsonNode blockedSlots = ok(get("/api/user/slots?workerId=" + workerId + "&date=" + blockedDate), userToken, null);
        assertThat(blockedSlots.size()).isEqualTo(22);
        assertThat(blockedSlots.toString()).contains("\"09:00-09:30\"").contains("师傅不可约");
        JsonNode freeSlots = ok(get("/api/user/slots?workerId=" + workerId + "&date=" + bookDate), userToken, null);
        assertThat(freeSlots.toString()).contains("\"09:00-09:30\"").contains("\"available\":true");
        JsonNode workers = ok(get("/api/user/workers"), userToken, null);
        assertThat(workers.size()).isEqualTo(1);
        JsonNode items = ok(get("/api/user/items"), userToken, null);
        long builtinItemId = 0;
        for (JsonNode node : items) {
            if ("其他".equals(node.get("itemName").asText())) {
                builtinItemId = node.get("id").asLong();
            }
        }
        assertThat(builtinItemId).isPositive();

        /* ---------- 7. 用户提交预约（联系电话由用户填写） ---------- */
        JsonNode appointment = ok(post("/api/user/appointments"), userToken, map(
                "workerId", workerId,
                "appointDate", bookDate.toString(),
                "appointTime", "09:00-09:30",
                "itemId", itemId,
                "contactName", "张三",
                "contactPhone", CUSTOMER_PHONE,
                "remark", "家里有老人，请走慢一点"));
        long appointmentId = appointment.get("id").asLong();
        assertThat(appointment.get("status").asText()).isEqualTo("pending");
        assertThat(appointment.get("workerName").asText()).isEqualTo("李师傅");

        assertThat(ok(get("/api/user/appointments"), userToken, null).get("total").asLong()).isEqualTo(1);

        /* ---------- 7.1 同一师傅同一时段不能重复预约 ---------- */
        fail(post("/api/user/appointments"), userToken, map(
                "workerId", workerId,
                "appointDate", bookDate.toString(),
                "appointTime", "09:00-09:30",
                "contactName", "张三",
                "contactPhone", CUSTOMER_PHONE), 400);

        /* ---------- 7.2 非核心时段（08 前、17 起）落在「待服务 · 待审核」子状态 ---------- */
        JsonNode reviewAppointment = ok(post("/api/user/appointments"), userToken, map(
                "workerId", workerId,
                "appointDate", bookDate.toString(),
                "appointTime", "19:30-20:00",
                "itemId", itemId,
                "contactName", "张三",
                "contactPhone", CUSTOMER_PHONE));
        long reviewId = reviewAppointment.get("id").asLong();
        // 状态只有四个，「待审核」是待服务的子状态
        assertThat(reviewAppointment.get("status").asText()).isEqualTo("pending");
        assertThat(reviewAppointment.get("statusText").asText()).isEqualTo("待服务");
        assertThat(reviewAppointment.get("needReview").asBoolean()).isTrue();
        JsonNode afterReview = ok(get("/api/user/slots?workerId=" + workerId + "&date=" + bookDate), userToken, null);
        assertThat(afterReview.toString()).contains("\"slot\":\"19:30-20:00\"").contains("已被预约");

        /* ---------- 7.3 待服务（含待审核）占用的时段不能再设成不可约 ---------- */
        fail(put("/api/worker/block-slots"), workerToken,
                map("date", bookDate.toString(), "slots", java.util.List.of("09:00-09:30")), 400);
        JsonNode bookDay = ok(get("/api/worker/block-slots/day?date=" + bookDate), workerToken, null);
        assertThat(bookDay.get("booked").toString()).contains("09:00-09:30").contains("19:30-20:00");

        /* ---------- 8. 师傅设为不可约的时段拦截 ---------- */
        fail(post("/api/user/appointments"), userToken, map(
                "workerId", workerId,
                "appointDate", blockedDate.toString(),
                "appointTime", "09:00-09:30",
                "contactName", "张三",
                "contactPhone", CUSTOMER_PHONE), 400);

        /* ---------- 8.1 超过两周的日期拦在服务端 ---------- */
        fail(post("/api/user/appointments"), userToken, map(
                "workerId", workerId,
                "appointDate", LocalDate.now().plusDays(20).toString(),
                "appointTime", "09:00-09:30",
                "contactName", "张三",
                "contactPhone", CUSTOMER_PHONE), 400);

        /* ---------- 9. 「其他」项目必须填备注 ---------- */
        fail(post("/api/user/appointments"), userToken, map(
                "workerId", workerId,
                "appointDate", bookDate.toString(),
                "appointTime", "10:00-10:30",
                "itemId", builtinItemId,
                "contactName", "张三",
                "contactPhone", CUSTOMER_PHONE), 400);

        /* ---------- 10. 师傅扫码后登录：openid 同时有顾客与师傅两个身份，需要选身份 ---------- */
        JsonNode workerMulti = ok(post("/api/auth/wx-login"), null, map("code", "mock-code", "openId", WORKER_OPEN_ID));
        assertThat(workerMulti.get("identities").size()).isEqualTo(2);
        JsonNode workerChosen = ok(post("/api/auth/wx-choose"), null, map(
                "ticket", workerMulti.get("ticket").asText(), "userId", workerId));
        assertThat(workerChosen.get("user").get("role").asText()).isEqualTo("worker");
        workerToken = workerChosen.get("token").asText();

        JsonNode workerList = ok(get("/api/worker/appointments?date=" + bookDate), workerToken, null);
        assertThat(workerList.get("total").asLong()).isEqualTo(2);

        /* 待审核（need_review）的预约只能通过或驳回，不能直接标完成 */
        fail(patch("/api/worker/appointments/" + reviewId + "/status"), workerToken,
                map("status", "completed"), 400);
        /* 驳回必须给理由，且驳回后是独立的「已驳回」状态 */
        fail(patch("/api/worker/appointments/" + reviewId + "/status"), workerToken,
                map("status", "rejected"), 400);

        JsonNode reviewPassed = ok(patch("/api/worker/appointments/" + reviewId + "/status"), workerToken,
                map("status", "pending"));
        assertThat(reviewPassed.get("statusText").asText()).isEqualTo("待服务");
        assertThat(reviewPassed.get("needReview").asBoolean()).isFalse();
        assertThat(reviewPassed.get("reviewTime").asText()).isNotBlank();

        JsonNode completed = ok(patch("/api/worker/appointments/" + appointmentId + "/status"), workerToken,
                map("status", "completed"));
        assertThat(completed.get("statusText").asText()).isEqualTo("已完成");
        assertThat(completed.get("completeTime").asText()).isNotBlank();

        /* ---------- 11. 已完成的预约用户不能自行取消 ---------- */
        fail(post("/api/user/appointments/" + appointmentId + "/cancel"), userToken, null, 400);

        /* ---------- 12. 师傅代客预约 ---------- */
        JsonNode proxy = ok(post("/api/worker/appointments"), workerToken, map(
                "customerId", userId,
                "appointDate", LocalDate.now().plusDays(2).toString(),
                "appointTime", "14:00-14:30",
                "itemId", builtinItemId,
                "itemRemark", "中央空调深度拆洗",
                "remark", "顾客电话沟通"));
        assertThat(proxy.get("userId").asLong()).isEqualTo(userId);
        assertThat(proxy.get("workerId").asLong()).isEqualTo(workerId);

        /* 师傅取消待服务预约也必须给理由，取消与驳回分开 */
        long proxyId = proxy.get("id").asLong();
        fail(patch("/api/worker/appointments/" + proxyId + "/status"), workerToken,
                map("status", "cancelled"), 400);
        JsonNode cancelled = ok(patch("/api/worker/appointments/" + proxyId + "/status"), workerToken,
                map("status", "cancelled", "rejectReason", "临时有事"));
        assertThat(cancelled.get("statusText").asText()).isEqualTo("已取消");
        assertThat(cancelled.get("cancelReason").asText()).isEqualTo("临时有事");
        assertThat(cancelled.get("cancelTime").asText()).isNotBlank();

        /* ---------- 13. 管理员全量查询 ---------- */
        JsonNode adminList = ok(get("/api/admin/appointments"), adminToken, null);
        assertThat(adminList.get("total").asLong()).isEqualTo(3);

        /* ---------- 14. 管理员调整预约状态 ---------- */
        JsonNode updated = ok(put("/api/admin/appointments/" + appointmentId), adminToken,
                map("status", "completed"));
        assertThat(updated.get("status").asText()).isEqualTo("completed");

        /* ---------- 15. 封禁后用户无法继续操作 ---------- */
        ok(patch("/api/admin/users/" + userId + "/status"), adminToken, map("status", "banned"));
        fail(get("/api/user/appointments"), userToken, null, 403);
        ok(patch("/api/admin/users/" + userId + "/status"), adminToken, map("status", "active"));

        /* ---------- 16. 手机号只是联系号码，个人资料里可以自己改 ---------- */
        JsonNode profile = ok(put("/api/me"), userToken, map(
                "nickname", "张三",
                "realName", "张小明",
                "phone", "13811112222",
                "gender", 2));
        assertThat(profile.get("phone").asText()).isEqualTo("13811112222");
        assertThat(profile.get("gender").asInt()).isEqualTo(2);
        assertThat(profile.get("realName").asText()).isEqualTo("张小明");

        /* 手机号可以清空：传空字符串表示删除，不是忽略 */
        JsonNode clearedPhone = ok(put("/api/me"), userToken, map(
                "nickname", "张三",
                "phone", ""));
        assertThat(clearedPhone.hasNonNull("phone")).isFalse();

        /* 改手机号不影响登录：openid 仍是登录标识 */
        assertThat(ok(post("/api/auth/wx-login"), null, map("code", "mock-code", "openId", CUSTOMER_OPEN_ID))
                .get("user").get("id").asLong()).isEqualTo(userId);

        /* ---------- 17. 师傅资料必填校验 ---------- */
        fail(put("/api/me"), workerToken, map("nickname", "李师傅", "expertiseField", "空调清洗"), 400);

        /* ---------- 18. 停用的项目不可被预约 ---------- */
        ok(patch("/api/admin/items/" + itemId + "/status"), adminToken, map("status", "disabled"));
        fail(post("/api/user/appointments"), userToken, map(
                "workerId", workerId,
                "appointDate", bookDate.toString(),
                "appointTime", "11:00-11:30",
                "itemId", itemId,
                "contactName", "张三",
                "contactPhone", CUSTOMER_PHONE), 400);

        /* ---------- 19. 内置「其他」不可删除 ---------- */
        fail(delete("/api/admin/items/" + builtinItemId), adminToken, null, 400);

        /* ---------- 20. 同一 openid 多身份：先返回身份列表，选择后再发 token ---------- */
        JsonNode worker2Create = ok(post("/api/admin/workers"), adminToken, map(
                "nickname", "王师傅",
                "avatar", "https://example.com/avatar2.png",
                "expertiseField", "保洁",
                "expertiseIntro", "三年保洁经验"));
        long worker2Id = worker2Create.get("worker").get("id").asLong();
        ok(post("/api/auth/bind-worker"), null, map(
                "bindCode", worker2Create.get("bindCode").asText(),
                "code", "mock-code",
                "openId", CUSTOMER_OPEN_ID));

        JsonNode multi = ok(post("/api/auth/wx-login"), null, map("code", "mock-code", "openId", CUSTOMER_OPEN_ID));
        assertThat(multi.hasNonNull("token")).isFalse();
        String ticket = multi.get("ticket").asText();
        assertThat(ticket).isNotBlank();
        assertThat(multi.get("identities").size()).isEqualTo(2);
        assertThat(multi.get("identities").toString()).contains("顾客").contains("师傅");

        JsonNode chosen = ok(post("/api/auth/wx-choose"), null, map("ticket", ticket, "userId", worker2Id));
        assertThat(chosen.get("user").get("role").asText()).isEqualTo("worker");
        assertThat(chosen.get("token").asText()).isNotBlank();

        /* 票据白名单外的 id 不能登录 */
        fail(post("/api/auth/wx-choose"), null, map("ticket", ticket, "userId", 999999), 403);

        /* 伪造 / 过期的票据一律拒绝 */
        fail(post("/api/auth/wx-choose"), null, map("ticket", "not-a-ticket", "userId", worker2Id), 400);

        /* ---------- 21. 已删除的密码 / 手机号登录接口不再存在 ---------- */
        expectStatus(post("/api/me/password"), userToken, map("oldPassword", "123456", "newPassword", "newpass123"), 404);
        expectStatus(post("/api/auth/wx-phone-login"), null, map("code", "mock-code", "phone", CUSTOMER_PHONE), 404);
    }

    /* ==================== 测试辅助 ==================== */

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

    private void expectStatus(MockHttpServletRequestBuilder builder, String token, Object body, int expectedStatus) throws Exception {
        var result = mockMvc.perform(withBody(withToken(builder, token), body)).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(expectedStatus);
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