package com.example.appointment.domain;

/**
 * 打印任务状态：
 * PENDING  已生成，等客户端取走
 * SENT     已推给客户端，等回执
 * PRINTED  客户端回执打印成功
 * FAILED   客户端回执打印失败（打印机会离线、卡纸等）
 */
public enum PrintJobStatus {
    PENDING, SENT, PRINTED, FAILED
}
