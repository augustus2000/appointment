package com.example.appointment.dto;

/**
 * 新建 / 重新生成绑定码后的返回：师傅记录 + 绑定码 + 过期时间。
 */
public record WorkerBindVO(
        WorkerVO worker,
        String bindCode,
        String bindExpireAt
) {
}
