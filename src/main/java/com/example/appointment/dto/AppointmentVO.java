package com.example.appointment.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 预约详情 / 列表项，聚合了用户、师傅、项目名称，便于前端直接渲染。
 */
@Getter
@Builder
public class AppointmentVO {

    private Long id;
    private Long userId;
    private String userName;
    private String userPhone;
    private String userAvatar;

    private Long workerId;
    private String workerName;
    private String workerAvatar;
    private String workerPhone;
    private String workerExpertiseField;

    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate appointDate;
    private String appointTime;

    private Long itemId;
    private String itemName;
    /** 项目原价（元），代客预约单按它出合计总价；未定价为空 */
    private String itemPrice;
    private String itemRemark;

    /** pending / completed / rejected / cancelled */
    private String status;
    private String statusText;

    /** 待服务里的「待审核」子状态：true = 等师傅通过或驳回 */
    private boolean needReview;

    /** 账单照片（多张时英文逗号拼接） */
    private String billProof;
    /** 账单照片拆好的列表，前端直接渲染多图 */
    private java.util.List<String> billProofs;
    /** 是否还缺账单照片（已完成 + 没传）→ 师傅端显示「待上传账单」 */
    private boolean needBill;
    /** 账单照片上传时间（结账时随手上传也算），老数据为空 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime billUploadTime;
    /** 账单文字说明 */
    private String billRemark;
    /** 现金收费单的合计金额（元）；扣次单为空 */
    private String billAmount;

    private String contactName;
    private String contactPhone;
    private String remark;
    private String rejectReason;
    private String cancelReason;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime reviewTime;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime rejectTime;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime cancelTime;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime completeTime;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createTime;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updateTime;
}