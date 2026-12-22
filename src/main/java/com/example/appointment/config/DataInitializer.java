package com.example.appointment.config;

import com.example.appointment.domain.ItemStatus;
import com.example.appointment.entity.BackupSetting;
import com.example.appointment.entity.ServiceItem;
import com.example.appointment.repository.BackupSettingRepository;
import com.example.appointment.repository.ServiceItemRepository;
import com.example.appointment.config.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 初始化数据：内置「其他」服务项目。
 * <p>
 * 管理员不在这里创建：角色直接存在 users.role 里，需要时把某个账号改成 ADMIN 即可，
 * 不再依赖启动配置，也不会在启动日志里提示。
 */
@Slf4j
@Component
@Order(10)
@RequiredArgsConstructor
public class DataInitializer implements CommandLineRunner {

    private final ServiceItemRepository itemRepository;
    private final BackupSettingRepository backupSettingRepository;
    private final AppProperties properties;

    @Override
    @Transactional
    public void run(String... args) {
        if (!itemRepository.existsByItemName("其他")) {
            ServiceItem item = new ServiceItem();
            item.setItemName("其他");
            item.setItemDesc("未在上方列出的服务，请在备注中说明");
            item.setStatus(ItemStatus.ACTIVE);
            item.setBuiltin(true);
            itemRepository.save(item);
            log.info("已初始化内置服务项目「其他」");
        }

        // 备份设置：只建一行，之后由后台改；已有就不要覆盖管理员的设置
        if (backupSettingRepository.findById(BackupSetting.SINGLETON_ID).isEmpty()) {
            AppProperties.Backup def = properties.getBackup();
            BackupSetting setting = new BackupSetting();
            setting.setEnabled(def.isEnabled());
            setting.setBackupTime(def.getTime());
            setting.setKeepDays(def.getKeepDays());
            setting.setDownloadPassword(def.getPassword());
            setting.setUpdatedAt(java.time.LocalDateTime.now());
            backupSettingRepository.save(setting);
            log.info("已初始化备份设置：每天 {}，保留 {} 天", def.getTime(), def.getKeepDays());
        }
    }
}
