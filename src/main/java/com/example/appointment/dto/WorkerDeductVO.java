package com.example.appointment.dto;

import java.util.List;

/**
 * 师傅端「扣费服务」的一条扣次记录：谁、扣了什么项目各几次、什么时候，以及这单的账单照片状态。
 * 只含扣次（DEDUCT），充值和顾客余次不在这里。
 * billProofs 是这单已上传的账单照片（可能多张），billUploaded=false 表示还没传账单。
 */
public record WorkerDeductVO(
        Long id,
        Long customerId,
        String customerName,
        String customerPhone,
        String customerInitial,
        String customerAvatar,
        int changeCount,
        Long appointmentId,
        String appointmentDate,
        String appointmentTime,
        String remark,
        String createTime,
        List<QuotaLogVO.Item> items,
        boolean billUploaded,
        List<String> billProofs,
        String billRemark,
        String billUploadTime
) {
}
