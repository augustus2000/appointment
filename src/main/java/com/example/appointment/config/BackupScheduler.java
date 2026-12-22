package com.example.appointment.config;

import com.example.appointment.service.BackupService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * 备份调度：每分钟看一次「现在是不是设置里的备份时间」。
 *
 * <p>没有用固定的 cron 表达式，因为备份时间要在后台随时改；真正的判断在
 * {@link BackupService#tick()}：到点 + 今天还没成功过才跑，所以一分钟一次的轮询不会重复备份。
 */
@Slf4j
@Configuration
@EnableScheduling
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.backup.scheduler-enabled", havingValue = "true", matchIfMissing = true)
public class BackupScheduler {

    private final BackupService backupService;

    @Scheduled(cron = "0 * * * * *")
    public void tick() {
        try {
            backupService.tick();
        } catch (Exception e) {
            // 定时任务里抛出去没人接，吞掉记日志，别让调度线程挂掉
            log.warn("备份调度异常：{}", e.getMessage(), e);
        }
    }
}
