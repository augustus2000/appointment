package com.example.appointment.entity;

import com.example.appointment.domain.Role;
import com.example.appointment.domain.UserStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

/**
 * 用户表：统一存储 user / worker / admin 三类角色。
 * <p>
 * 唯一登录方式是微信 openid（wx.login → jscode2session），因此不再有账号、密码、手机号登录：
 * 「openid + 角色」唯一，同一个 openid 可以同时是顾客和师傅（两条记录）。
 * phone 退化为联系号码，可为空；顾客下单时自行填写联系电话。
 */
@Getter
@Setter
@Entity
@Table(name = "users",
        uniqueConstraints = @UniqueConstraint(name = "uk_users_open_id_role", columnNames = {"open_id", "role"}),
        indexes = {
                @Index(name = "idx_users_role", columnList = "role"),
                @Index(name = "idx_users_open_id", columnList = "open_id")
        })
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "user_id")
    private Long id;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "role", nullable = false, length = 16)
    private Role role = Role.USER;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status", nullable = false, length = 16)
    private UserStatus status = UserStatus.ACTIVE;

    /** 微信 openid，登录标识；后台预建的师傅 / 管理员在绑定前为空 */
    @Column(name = "open_id", length = 128)
    private String openId;

    @Column(name = "nickname", length = 64)
    private String nickname;

    @Column(name = "avatar", length = 500)
    private String avatar;

    /** 真实姓名，用于登记与核对 */
    @Column(name = "real_name", length = 32)
    private String realName;

    /** 微信返回的性别：0 未知、1 男、2 女 */
    @Column(name = "gender")
    private Integer gender;

    /** 擅长领域（师傅角色有效） */
    @Column(name = "expertise_field", length = 100)
    private String expertiseField;

    /** 擅长简介（师傅角色有效） */
    @Column(name = "expertise_intro", length = 500)
    private String expertiseIntro;

    /** 扫码绑定用的一次性绑定码（后台新建师傅时生成，绑定成功后清空） */
    @Column(name = "bind_token", length = 32)
    private String bindToken;

    /** 绑定码过期时间，默认生成后 30 分钟 */
    @Column(name = "bind_expire")
    private LocalDateTime bindExpire;

    /** 联系号码，可为空；不再是登录凭证 */
    @Column(name = "phone", length = 20)
    private String phone;

    @Column(name = "create_time")
    private LocalDateTime createTime;

    @Column(name = "update_time")
    private LocalDateTime updateTime;

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        createTime = now;
        updateTime = now;
    }

    @PreUpdate
    void onUpdate() {
        updateTime = LocalDateTime.now();
    }
}