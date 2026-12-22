package com.example.appointment.security;

import com.example.appointment.config.AppProperties;
import com.example.appointment.domain.Role;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * JWT 生成与解析。
 * <p>
 * 正式 token 的 subject 是用户主键，openid 作为自定义 claim 带上方便排查；
 * 身份选择票据 / 完善资料票据的 subject 是 openid，带 scope 区分，5 分钟有效。
 */
@Component
public class JwtService {

    private static final String TICKET_SCOPE_IDENTITY = "wx-identity";
    private static final String TICKET_SCOPE_PROFILE = "wx-profile";
    private static final long TICKET_MILLIS = 5 * 60 * 1000L;

    private final SecretKey key;
    private final Duration expire;

    public JwtService(AppProperties properties) {
        String secret = properties.getJwt().getSecret();
        if (secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("app.jwt.secret 长度至少 32 字节");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expire = Duration.ofHours(properties.getJwt().getExpireHours());
    }

    public String generate(Long userId, String openId, Role role) {
        Date now = new Date();
        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("openId", openId)
                .claim("role", role.name())
                .issuedAt(now)
                .expiration(new Date(now.getTime() + expire.toMillis()))
                .signWith(key)
                .compact();
    }

    public Long parseUserId(String token) {
        try {
            Claims claims = Jwts.parser().verifyWith(key).build()
                    .parseSignedClaims(token).getPayload();
            return Long.valueOf(claims.getSubject());
        } catch (JwtException | IllegalArgumentException ex) {
            return null;
        }
    }

    /** 一个 openid 对应多个身份时，签发 5 分钟有效的身份选择票据 */
    public String generateTicket(String openId, List<Long> ids) {
        Date now = new Date();
        return Jwts.builder()
                .subject(openId)
                .claim("scope", TICKET_SCOPE_IDENTITY)
                .claim("ids", ids)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + TICKET_MILLIS))
                .signWith(key)
                .compact();
    }

    /** openid 首次登录，签发 5 分钟有效的完善资料票据 */
    public String generateProfileTicket(String openId) {
        Date now = new Date();
        return Jwts.builder()
                .subject(openId)
                .claim("scope", TICKET_SCOPE_PROFILE)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + TICKET_MILLIS))
                .signWith(key)
                .compact();
    }

    /** 解析身份选择票据；过期、篡改或 scope 不对都返回 null */
    public WxTicket parseTicket(String token) {
        Claims claims = parseScoped(token, TICKET_SCOPE_IDENTITY);
        if (claims == null) {
            return null;
        }
        Object raw = claims.get("ids");
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            return null;
        }
        List<Long> ids = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Number number) {
                ids.add(number.longValue());
            }
        }
        return ids.isEmpty() ? null : new WxTicket(claims.getSubject(), ids);
    }

    /** 解析完善资料票据，返回 openid；无效返回 null */
    public String parseProfileTicket(String token) {
        Claims claims = parseScoped(token, TICKET_SCOPE_PROFILE);
        return claims == null ? null : claims.getSubject();
    }

    private Claims parseScoped(String token, String scope) {
        if (token == null || token.isBlank()) {
            return null;
        }
        try {
            Claims claims = Jwts.parser().verifyWith(key).build()
                    .parseSignedClaims(token).getPayload();
            return scope.equals(claims.get("scope", String.class)) ? claims : null;
        } catch (JwtException | IllegalArgumentException ex) {
            return null;
        }
    }
}