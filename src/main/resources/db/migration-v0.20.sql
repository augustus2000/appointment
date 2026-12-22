-- v0.20 账单照片改成可以传多张：一列存逗号分隔的路径（小票 + 支付截图 + 聊天记录）
ALTER TABLE `appointments`
    MODIFY COLUMN `bill_proof` VARCHAR(1000) DEFAULT NULL COMMENT '账单照片（多张英文逗号分隔）';
