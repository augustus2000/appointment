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
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 首页内容（公众号文章 / 视频号视频）：管理员增删改查 + 顾客端只看到启用的。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ArticleApiTest {

    private static final String ADMIN_OPEN_ID = "article-test-admin";
    private static final String USER_OPEN_ID = "article-test-user";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Test
    void adminManagesArticles() throws Exception {
        String adminToken = loginOf(ADMIN_OPEN_ID, Role.ADMIN, "内容管理员");
        String userToken = loginOf(USER_OPEN_ID, Role.USER, "测试顾客");

        /* 1. 管理员加一篇公众号文章 */
        JsonNode mp = ok(post("/api/admin/articles"), adminToken, map(
                "type", "mp",
                "title", "推拿到店的 10 个小细节",
                "url", "https://mp.weixin.qq.com/s/abcdefg"));
        assertThat(mp.get("type").asText()).isEqualTo("mp");
        assertThat(mp.get("typeText").asText()).isEqualTo("公众号");
        assertThat(mp.get("enabled").asBoolean()).isTrue();
        long mpId = mp.get("id").asLong();

        /* 2. 再加一条视频号 */
        JsonNode channels = ok(post("/api/admin/articles"), adminToken, map(
                "type", "channels",
                "title", "师傅手法演示",
                "finderId", "sphAbCdEf123",
                "feedId", "1425789012345678"));
        assertThat(channels.get("type").asText()).isEqualTo("channels");
        assertThat(channels.get("finderId").asText()).isEqualTo("sphAbCdEf123");
        long channelsId = channels.get("id").asLong();

        /* 3. 公众号不给链接、视频号缺 feedId，都要被拦 */
        fail(post("/api/admin/articles"), adminToken, map("type", "mp", "title", "没链接"), 400);
        fail(post("/api/admin/articles"), adminToken,
                map("type", "channels", "title", "缺 feedId", "finderId", "sphXXX"), 400);

        /* 4. 顾客端只看到启用的，按新加的在前 */
        JsonNode userList = ok(get("/api/user/articles"), userToken, null);
        assertThat(userList.size()).isEqualTo(2);

        /* 5. 停用公众号文章后，顾客端只剩视频号 */
        ok(patch("/api/admin/articles/" + mpId + "/status"), adminToken, map("status", "disabled"));
        userList = ok(get("/api/user/articles"), userToken, null);
        assertThat(userList.size()).isEqualTo(1);
        assertThat(userList.get(0).get("id").asLong()).isEqualTo(channelsId);

        /* 6. 管理员端仍能看到两条，并且能看到停用状态 */
        JsonNode adminList = ok(get("/api/admin/articles"), adminToken, null);
        assertThat(adminList.size()).isEqualTo(2);

        /* 7. 删除 */
        ok(delete("/api/admin/articles/" + mpId), adminToken, null);
        assertThat(ok(get("/api/admin/articles"), adminToken, null).size()).isEqualTo(1);

        /* 8. 顾客调管理员接口要被拒 */
        fail(get("/api/admin/articles"), userToken, null, 403);
    }

    /* ==================== 测试辅助 ==================== */

    private String loginOf(String openId, Role role, String nickname) throws Exception {
        User user = new User();
        user.setOpenId(openId);
        user.setRole(role);
        user.setStatus(UserStatus.ACTIVE);
        user.setNickname(nickname);
        userRepository.save(user);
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
