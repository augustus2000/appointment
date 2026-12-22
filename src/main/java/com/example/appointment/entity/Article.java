package com.example.appointment.entity;

import com.example.appointment.domain.ArticleType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

/**
 * 首页要展示的公众号文章 / 视频号视频。
 * 一条记录只存其中一种：MP 存 url，CHANNELS 存 finderId + feedId。
 */
@Getter
@Setter
@Entity
@Table(name = "articles")
public class Article {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "article_id")
    private Long id;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "article_type", nullable = false, length = 16)
    private ArticleType type;

    @Column(name = "title", nullable = false, length = 128)
    private String title;

    /** 公众号文章链接，仅 MP 类型使用 */
    @Column(name = "url", length = 1024)
    private String url;

    /** 视频号 ID（sph 开头），仅 CHANNELS 类型使用 */
    @Column(name = "finder_id", length = 128)
    private String finderId;

    /** 视频 feedId，仅 CHANNELS 类型使用 */
    @Column(name = "feed_id", length = 128)
    private String feedId;

    @Column(name = "enabled", nullable = false)
    private boolean enabled = true;

    @Column(name = "create_time")
    private LocalDateTime createTime;

    @PrePersist
    void onCreate() {
        createTime = LocalDateTime.now();
    }
}
