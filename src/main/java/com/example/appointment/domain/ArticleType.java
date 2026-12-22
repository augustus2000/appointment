package com.example.appointment.domain;

/**
 * 首页内容类型：MP 公众号文章 / CHANNELS 视频号视频。
 * 这是临时测试功能，后续可能整体下掉。
 */
public enum ArticleType {
    MP("公众号"),
    CHANNELS("视频号");

    private final String label;

    ArticleType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
