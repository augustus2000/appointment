package com.example.appointment.service;

import com.example.appointment.common.BizException;
import com.example.appointment.config.AppProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * 微信开放接口：只负责小程序登录换 openid。
 * <p>
 * 生成小程序码的接口（getwxacodeunlimit）在个人主体未认证时会被微信以
 * 85069 / personal entity not verified 拒绝，已从本项目移除。
 * <p>
 * 流程：小程序 wx.login() 拿 code → 后端调 /sns/jscode2session 换 openid + session_key。
 * 这一步个人主体也能调通，不需要企业认证，也不需要手机号快速验证能力。
 * 注意 code 只能用一次，5 分钟内有效。
 * <p>
 * 为什么先读成 String 再自己解析 JSON：微信接口（以及中间可能存在的网关、代理）有时把
 * Content-Type 写成 text/plain，RestClient 按 Map 反序列化时会因为找不到匹配的消息转换器
 * 直接抛 UnknownContentTypeException。先按文本收下再交给 Jackson，就跟响应头无关了。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WeChatService {

    private static final String SESSION_URL = "https://api.weixin.qq.com/sns/jscode2session";
    private static final String TOKEN_URL = "https://api.weixin.qq.com/cgi-bin/token";
    private static final String SCHEME_URL = "https://api.weixin.qq.com/wxa/generatescheme";
    private static final String UNLIMITED_URL = "https://api.weixin.qq.com/wxa/getwxacodeunlimit";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final AppProperties appProperties;
    private final RestClient restClient = RestClient.create();

    /** access_token 缓存（微信 7200 秒有效，提前 5 分钟过期） */
    private volatile String cachedToken;
    private volatile long tokenExpireAt;

    /**
     * 用小程序回传的 code 换 openid。
     * mock 模式下直接返回请求里的 openId（为空用配置的 mock-open-id），不请求微信。
     */
    public String resolveOpenId(String code, String requestOpenId) {
        AppProperties.Wx wx = appProperties.getWx();
        if (wx.isMockEnabled()) {
            String openId = StringUtils.hasText(requestOpenId) ? requestOpenId.trim() : wx.getMockOpenId();
            log.warn("微信登录处于 mock 模式，openid 取 {}（生产环境请关闭 app.wx.mock-enabled）", openId);
            return openId;
        }
        if (!StringUtils.hasText(code)) {
            throw new BizException("未获取到微信登录凭证，请重新登录");
        }
        if (!StringUtils.hasText(wx.getAppId()) || !StringUtils.hasText(wx.getAppSecret())) {
            throw new BizException(500, "服务端未配置小程序 AppID/AppSecret，无法完成微信登录");
        }
        JsonNode response = requestSession(code, wx.getAppId(), wx.getAppSecret());

        JsonNode errcodeNode = response.get("errcode");
        if (errcodeNode != null && !errcodeNode.isNull() && errcodeNode.asInt(0) != 0) {
            int errcode = errcodeNode.asInt();
            String errmsg = response.path("errmsg").asText("");
            log.warn("微信 jscode2session 返回错误: errcode={}, errmsg={}", errcode, errmsg);
            throw new BizException(switch (errcode) {
                case 40029 -> "微信登录凭证无效，请重新登录";
                case 40163 -> "微信登录凭证已被使用，请重新登录";
                case 45011 -> "登录过于频繁，请稍后再试";
                case 40226 -> "该微信号被微信标记为高风险，暂时无法登录";
                case 40013 -> "小程序 AppID 配置错误，请检查 WX_APP_ID";
                case 40125 -> "小程序 AppSecret 配置错误，请检查 WX_APP_SECRET";
                default -> "微信登录失败（" + errcode + "）：" + errmsg;
            });
        }

        JsonNode openIdNode = response.get("openid");
        if (openIdNode == null || openIdNode.isNull() || !StringUtils.hasText(openIdNode.asText())) {
            log.warn("微信 jscode2session 未返回 openid，响应={}", response);
            throw new BizException("微信未返回 openid，请重新登录");
        }
        log.debug("微信登录成功，unionid={}", response.path("unionid").asText(""));
        return openIdNode.asText();
    }


    /* ==================== 小程序码（微信扫一扫直达） ==================== */

    /**
     * 生成小程序码（getwxacodeunlimit）：微信「扫一扫」直接打开小程序指定页面，scene 带绑定码。
     * 个人主体未认证时微信返回 85412 / personal entity not verified。
     */
    public byte[] miniProgramQrCode(String scene, String page) {
        AppProperties.Wx wx = appProperties.getWx();
        if (wx.isMockEnabled()) {
            throw new BizException(400, "本地 mock 模式不生成小程序码，请用「转发给师傅」");
        }
        if (!StringUtils.hasText(wx.getAppId()) || !StringUtils.hasText(wx.getAppSecret())) {
            throw new BizException(400, "服务端未配置 AppID / AppSecret，无法生成小程序码");
        }
        String token = accessToken(wx);
        Map<String, Object> payload = new HashMap<>();
        payload.put("scene", scene);
        if (StringUtils.hasText(page)) {
            payload.put("page", page);
        }
        payload.put("check_path", false);
        payload.put("env_version", "release");
        payload.put("width", 430);

        byte[] body;
        try {
            body = restClient.post()
                    .uri(UNLIMITED_URL + "?access_token=" + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .body(byte[].class);
        } catch (RestClientException e) {
            log.warn("请求微信 getwxacodeunlimit 异常: {}", e.toString());
            throw new BizException(500, "连不上微信服务器，暂时生成不了小程序码");
        }
        if (body == null || body.length == 0) {
            throw new BizException(500, "微信返回的小程序码为空，请稍后重试");
        }
        if (body[0] == '{') {
            String text = new String(body, StandardCharsets.UTF_8);
            log.warn("微信 getwxacodeunlimit 返回错误: {}", shortText(text));
            int errcode = 0;
            String errmsg = "";
            try {
                JsonNode node = MAPPER.readTree(text);
                errcode = node.path("errcode").asInt(0);
                errmsg = node.path("errmsg").asText("");
            } catch (Exception ignored) {
                // 解析失败只给兜底文案
            }
            if (errcode == 85412) {
                throw new BizException(400, "当前小程序是个人主体且未认证，微信不允许生成小程序码（85412），先点「转发给师傅」发邀请卡片");
            }
            throw new BizException(400, "小程序码生成失败（" + errcode + "）：" + errmsg);
        }
        return body;
    }

    /* ==================== 可直达小程序的 URL Scheme ==================== */

    /**
     * 生成 URL Scheme（weixin://dl/business/?t=xxx）：微信「扫一扫」扫到它可以直接打开小程序页面，
     * 这就是「微信原生扫一扫 → 直达小程序」唯一可行的通道（小程序码同理，但同样被主体认证限制）。
     * <p>
     * 个人主体未认证时微信返回 85407 no scheme permission，调用方改用转发卡片。
     */
    public String urlScheme(String path, String query) throws BizException {
        AppProperties.Wx wx = appProperties.getWx();
        if (wx.isMockEnabled()) {
            throw new BizException(400, "本地 mock 模式不生成直达二维码");
        }
        if (!StringUtils.hasText(wx.getAppId()) || !StringUtils.hasText(wx.getAppSecret())) {
            throw new BizException(400, "服务端未配置 AppID / AppSecret");
        }
        String token = accessToken(wx);
        Map<String, Object> jump = new HashMap<>();
        jump.put("path", path);
        jump.put("query", query);
        Map<String, Object> payload = new HashMap<>();
        payload.put("jump_wxa", jump);
        payload.put("is_expire", true);
        payload.put("expire_type", 1);
        payload.put("expire_interval", 30);

        String body;
        try {
            body = restClient.post()
                    .uri(SCHEME_URL + "?access_token=" + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientException e) {
            log.warn("请求微信 generatescheme 异常: {}", e.toString());
            throw new BizException(500, "连不上微信服务器，暂时生成不了二维码");
        }
        JsonNode node;
        try {
            node = MAPPER.readTree(body == null ? "{}" : body);
        } catch (Exception e) {
            throw new BizException(500, "微信返回内容无法解析");
        }
        int errcode = node.path("errcode").asInt(0);
        String openlink = node.path("openlink").asText("");
        if (errcode != 0 || !StringUtils.hasText(openlink)) {
            String errmsg = node.path("errmsg").asText("");
            log.warn("generatescheme 失败: errcode={}, errmsg={}", errcode, errmsg);
            if (errcode == 85407) {
                throw new BizException(400, "小程序还没完成微信认证，微信不允许生成「扫码直达」链接（85407 no scheme permission）");
            }
            throw new BizException(400, "生成扫码直达链接失败（" + errcode + "）：" + errmsg);
        }
        return openlink;
    }

    /** 取 access_token，带内存缓存 */
    private String accessToken(AppProperties.Wx wx) {
        long now = System.currentTimeMillis();
        if (StringUtils.hasText(cachedToken) && now < tokenExpireAt) {
            return cachedToken;
        }
        URI uri = UriComponentsBuilder.fromHttpUrl(TOKEN_URL)
                .queryParam("grant_type", "client_credential")
                .queryParam("appid", wx.getAppId())
                .queryParam("secret", wx.getAppSecret())
                .build()
                .encode()
                .toUri();
        String body;
        try {
            body = restClient.get().uri(uri).retrieve().body(String.class);
        } catch (RestClientException e) {
            log.warn("获取微信 access_token 异常: {}", e.toString());
            throw new BizException(500, "连不上微信服务器，暂时生成不了二维码");
        }
        try {
            JsonNode node = MAPPER.readTree(body == null ? "{}" : body);
            String token = node.path("access_token").asText("");
            if (!StringUtils.hasText(token)) {
                throw new BizException(400, "微信 access_token 获取失败：" + node.path("errmsg").asText("未知原因"));
            }
            cachedToken = token;
            tokenExpireAt = now + Math.max((node.path("expires_in").asLong(7200) - 300) * 1000, 60_000);
            return token;
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(500, "微信 access_token 响应无法解析");
        }
    }

    private JsonNode requestSession(String code, String appId, String appSecret) {
        URI uri = UriComponentsBuilder.fromHttpUrl(SESSION_URL)
                .queryParam("appid", appId)
                .queryParam("secret", appSecret)
                .queryParam("js_code", code)
                .queryParam("grant_type", "authorization_code")
                .build()
                .encode()
                .toUri();

        String body;
        try {
            // 关键：按 String 收响应，不让消息转换器去判断 Content-Type
            body = restClient.get().uri(uri).retrieve().body(String.class);
        } catch (RestClientResponseException e) {
            String errorBody = shortText(e.getResponseBodyAsString(StandardCharsets.UTF_8));
            log.warn("请求微信 jscode2session 失败: status={}, body={}", e.getStatusCode().value(), errorBody);
            if (e.getStatusCode().value() == 412) {
                throw new BizException("微信登录前置条件不满足：请确认 AppID 属于当前小程序，且没有在开发者工具用测试号调用");
            }
            throw new BizException(500, "微信服务暂时不可用，请稍后再试");
        } catch (RestClientException e) {
            log.warn("请求微信 jscode2session 网络异常: {}", e.toString());
            throw new BizException(500, "无法连接微信服务器，请检查服务器网络后重试");
        }

        if (!StringUtils.hasText(body)) {
            throw new BizException(500, "微信服务返回为空，请稍后再试");
        }
        String text = body.trim();
        if (!text.startsWith("{")) {
            // 不是 JSON，多半是网关/代理/运营商返回的错误页，原文打进日志方便定位
            log.warn("微信返回内容不是 JSON: {}", shortText(text));
            throw new BizException(500, "微信返回内容异常，请稍后再试");
        }
        try {
            JsonNode node = MAPPER.readTree(text);
            if (node == null || !node.isObject()) {
                log.warn("微信返回内容不是 JSON 对象: {}", shortText(text));
                throw new BizException(500, "微信返回内容无法解析，请稍后再试");
            }
            return node;
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.warn("微信返回内容无法解析为 JSON: {}, 原因={}", shortText(text), e.toString());
            throw new BizException(500, "微信返回内容无法解析，请稍后再试");
        }
    }

    private String shortText(String text) {
        if (text == null) {
            return "";
        }
        String trimmed = text.trim();
        return trimmed.length() > 300 ? trimmed.substring(0, 300) + "..." : trimmed;
    }
}