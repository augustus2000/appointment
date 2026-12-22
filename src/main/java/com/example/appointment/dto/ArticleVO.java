package com.example.appointment.dto;

import com.example.appointment.entity.Article;

import java.time.format.DateTimeFormatter;

/**
 * 首页内容返回体：type 给前端判断怎么打开，typeText 直接展示。
 */
public record ArticleVO(
        Long id,
        String type,
        String typeText,
        String title,
        String url,
        String finderId,
        String feedId,
        boolean enabled,
        String createTime
) {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    public static ArticleVO from(Article article) {
        return new ArticleVO(
                article.getId(),
                article.getType() == null ? "" : article.getType().name().toLowerCase(),
                article.getType() == null ? "" : article.getType().label(),
                article.getTitle(),
                article.getUrl(),
                article.getFinderId(),
                article.getFeedId(),
                article.isEnabled(),
                article.getCreateTime() == null ? "" : article.getCreateTime().format(FMT)
        );
    }
}
