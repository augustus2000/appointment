package com.example.appointment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 新增一篇首页内容：type=mp 传 url；type=channels 传 finderId + feedId。
 */
public record ArticleRequest(
        @NotBlank(message = "请选择类型") String type,
        @NotBlank(message = "请填写标题") @Size(max = 60, message = "标题最长 60 字") String title,
        @Size(max = 1000, message = "链接过长") String url,
        @Size(max = 100, message = "视频号 ID 过长") String finderId,
        @Size(max = 100, message = "feedId 过长") String feedId
) {
}
