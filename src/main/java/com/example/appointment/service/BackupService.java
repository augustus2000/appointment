package com.example.appointment.service;

import com.example.appointment.common.BizException;
import com.example.appointment.config.AppProperties;
import com.example.appointment.domain.BackupStatus;
import com.example.appointment.entity.BackupRecord;
import com.example.appointment.entity.BackupSetting;
import com.example.appointment.repository.BackupRecordRepository;
import com.example.appointment.repository.BackupSettingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPOutputStream;

/**
 * 数据库备份：mysqldump 流式 gzip 落到 uploads/backup/。
 *
 * <p>为什么不是 XtraBackup：XtraBackup 是物理备份，产物是整个 InnoDB 数据目录（ibd/ibdata/undo/redo），
 * 这个库不到 1 MB，物理备份出来至少几百 MB；而且必须在 MySQL 停机或加锁的前提下 prepare，
 * 只能恢复到同版本同配置的 MySQL 上，Windows 客户端下载下来等于一堆无法打开的文件。
 * 逻辑备份（mysqldump）出来是几 MB 的 .sql.gz，任何 MySQL 都能直接 source 恢复，
 * 出问题时能肉眼查、能只捞一张表。库小、单机、要下载到 Windows 存着 —— 逻辑备份是对的选择。
 * 真要做物理备份/增量，那是另一套（Percona XtraBackup + binlog），跟"下载到客户端留档"不是一件事。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BackupService {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final DateTimeFormatter HUMAN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final BackupRecordRepository recordRepository;
    private final BackupSettingRepository settingRepository;
    private final AppProperties properties;
    private final Environment environment;

    /** 备份目录：uploadDir/backup */
    public Path dir() {
        Path base = Paths.get(properties.getUploadDir()).toAbsolutePath().normalize();
        Path dir = base.resolve(properties.getBackup().getDir());
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new BizException("备份目录创建失败：" + e.getMessage());
        }
        return dir;
    }

    /** 单行设置，没有就用 application.yml 的默认值建一行 */
    @Transactional
    public BackupSetting setting() {
        return settingRepository.findById(BackupSetting.SINGLETON_ID).orElseGet(() -> {
            BackupSetting s = new BackupSetting();
            AppProperties.Backup def = properties.getBackup();
            s.setEnabled(def.isEnabled());
            s.setBackupTime(def.getTime());
            s.setKeepDays(def.getKeepDays());
            s.setDownloadPassword(def.getPassword());
            s.setUpdatedAt(LocalDateTime.now());
            return settingRepository.save(s);
        });
    }

    @Transactional
    public BackupSetting saveSetting(boolean enabled, String time, int keepDays, String password) {
        BackupSetting s = setting();
        if (time != null && !time.isBlank()) {
            if (!time.matches("([01]\\d|2[0-3]):[0-5]\\d")) {
                throw new BizException("备份时间要写成 HH:mm，比如 02:00");
            }
            s.setBackupTime(time);
        }
        if (keepDays > 0 && keepDays <= 3650) {
            s.setKeepDays(keepDays);
        }
        s.setEnabled(enabled);
        if (password != null && !password.isBlank()) {
            if (password.length() < 4) {
                throw new BizException("下载密码至少 4 位");
            }
            s.setDownloadPassword(password.trim());
        }
        s.setUpdatedAt(LocalDateTime.now());
        return settingRepository.save(s);
    }

    /** 定时任务入口：到点且今天还没成功跑过才跑，一分钟一次调用是安全的 */
    public void tick() {
        BackupSetting s = setting();
        if (!s.isEnabled()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        String hhmm = String.format("%02d:%02d", now.getHour(), now.getMinute());
        if (!hhmm.equals(s.getBackupTime())) {
            return;
        }
        if (recordRepository.existsByBackupDateAndStatusIn(now.toLocalDate(),
                List.of(BackupStatus.OK, BackupStatus.RUNNING))) {
            return;
        }
        // 另一个实例可能正在跑（同库同目录），10 分钟内的 RUNNING 记录算它的，别抢
        boolean otherRunning = recordRepository.findTop60ByOrderByIdDesc().stream()
                .anyMatch(r -> r.getStatus() == BackupStatus.RUNNING
                        && r.getStartedAt() != null
                        && r.getStartedAt().isAfter(now.minusMinutes(10)));
        if (otherRunning) {
            return;
        }
        log.info("定时备份开始（{}）", hhmm);
        run("SCHEDULE");
    }

    /**
     * 跑一次备份。同步执行：定时线程池里跑，不占 web 线程；
     * 管理员点「立即备份」时也是同步等（库只有几 MB，通常 1-3 秒）。
     */
    public synchronized BackupRecord run(String triggerType) {
        LocalDateTime started = LocalDateTime.now();
        BackupRecord record = new BackupRecord();
        record.setBackupDate(started.toLocalDate());
        // 后缀带随机串：万一同一套代码跑了两份（IDEA 一份 + jar 一份），同一秒也不会抢同一个文件名
        record.setFileName("appointment-" + started.format(STAMP) + "-"
                + Long.toHexString(Double.doubleToLongBits(Math.random())).substring(0, 4) + ".sql.gz");
        record.setStatus(BackupStatus.RUNNING);
        record.setTriggerType(triggerType);
        record.setStartedAt(started);
        record.setSizeBytes(0L);
        record = recordRepository.save(record);

        Path target = dir().resolve(record.getFileName());
        Path partial = target.resolveSibling(target.getFileName() + ".part");
        long begin = System.currentTimeMillis();
        try {
            dumpTo(partial);
            Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING);
            long size = Files.size(target);
            if (size < 64) {
                throw new IOException("备份文件只有 " + size + " 字节，mysqldump 大概没跑成功");
            }
            long cost = System.currentTimeMillis() - begin;
            record.setStatus(BackupStatus.OK);
            record.setSizeBytes(size);
            record.setMessage("耗时 " + cost + " ms");
            record.setFinishedAt(LocalDateTime.now());
            recordRepository.save(record);
            log.info("备份完成：{}（{} 字节，{} ms）", record.getFileName(), size, cost);
            cleanup(record.getBackupDate());
            return record;
        } catch (Exception e) {
            try {
                Files.deleteIfExists(partial);
            } catch (IOException ignore) {
                // 删临时文件失败不影响结论
            }
            record.setStatus(BackupStatus.FAIL);
            record.setMessage(truncate(e.getMessage(), 480));
            record.setFinishedAt(LocalDateTime.now());
            recordRepository.save(record);
            log.warn("备份失败：{}", e.getMessage());
            return record;
        }
    }

    /** 调 mysqldump，stdout 直接流式 gzip 进文件，不落中间明文 */
    private void dumpTo(Path out) throws IOException, InterruptedException {
        String url = environment.getProperty("spring.datasource.url", "jdbc:mysql://localhost:3306/appointment");
        String user = environment.getProperty("spring.datasource.username", "root");
        String password = environment.getProperty("spring.datasource.password", "");
        Jdbc jdbc = Jdbc.parse(url);

        String bin = resolveMysqldump();
        List<String> cmd = new ArrayList<>();
        cmd.add(bin);
        cmd.add("--host=" + jdbc.host());
        cmd.add("--port=" + jdbc.port());
        cmd.add("--user=" + user);
        // 密码走环境变量 MYSQL_PWD，不出现在进程命令行里（ps 能看到）
        cmd.add("--single-transaction");
        cmd.add("--quick");
        cmd.add("--skip-lock-tables");
        cmd.add("--default-character-set=utf8mb4");
        cmd.add("--no-tablespaces");
        cmd.add("--set-gtid-purged=OFF");
        cmd.add("--routines");
        cmd.add("--events");
        cmd.add("--triggers");
        cmd.add("--databases");
        cmd.add(jdbc.database());

        ProcessBuilder builder = new ProcessBuilder(cmd);
        builder.redirectErrorStream(false);
        if (!password.isEmpty()) {
            builder.environment().put("MYSQL_PWD", password);
        }
        Process process = builder.start();

        // stderr 单独线程收，防止管道塞满卡死
        StringBuilder errors = new StringBuilder();
        Thread errReader = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (errors.length() < 4000) {
                        errors.append(line).append('\n');
                    }
                }
            } catch (IOException ignore) {
                // 进程被强杀时读流会抛，忽略
            }
        });
        errReader.setDaemon(true);
        errReader.start();

        try (OutputStream file = Files.newOutputStream(out);
             GZIPOutputStream gzip = new GZIPOutputStream(file, 64 * 1024)) {
            process.getInputStream().transferTo(gzip);
        }

        int timeout = Math.max(30, properties.getBackup().getTimeoutSeconds());
        if (!process.waitFor(timeout, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IOException("mysqldump 超过 " + timeout + " 秒没结束，已强杀");
        }
        errReader.join(2000);
        int code = process.exitValue();
        String err = errors.toString().trim();
        if (code != 0) {
            throw new IOException("mysqldump 退出码 " + code + (err.isEmpty() ? "" : "：" + err));
        }
        if (err.contains("ERROR")) {
            throw new IOException(err);
        }
    }

    /** 找 mysqldump：配置 > 环境变量 > PATH > 常见安装位置 */
    private String resolveMysqldump() {
        String configured = properties.getBackup().getMysqldump();
        if (configured != null && !configured.isBlank()) {
            return configured;
        }
        String env = System.getenv("MYSQLDUMP_PATH");
        if (env != null && !env.isBlank()) {
            return env;
        }
        String[] candidates = {
                "mysqldump",
                "/usr/local/bin/mysqldump",
                "/opt/homebrew/bin/mysqldump",
                "/usr/bin/mysqldump",
                "/usr/local/mysql/bin/mysqldump",
                "C:\\Program Files\\MySQL\\MySQL Server 8.0\\bin\\mysqldump.exe",
                "/usr/bin/mysqldump.exe"
        };
        for (String candidate : candidates) {
            if (candidate.equals("mysqldump")) {
                // PATH 里的直接返回，交给进程启动时判断
                return candidate;
            }
            if (Files.isExecutable(Paths.get(candidate))) {
                return candidate;
            }
        }
        return "mysqldump";
    }

    /** 超期清理：文件删掉，记录一起删（保留最近 keepDays 天） */
    private void cleanup(LocalDate today) {
        int keepDays = Math.max(1, setting().getKeepDays());
        LocalDate cutoff = today.minusDays(keepDays);
        List<BackupRecord> old = recordRepository.findByBackupDateBefore(cutoff);
        if (old.isEmpty()) {
            return;
        }
        for (BackupRecord r : old) {
            try {
                Files.deleteIfExists(dir().resolve(r.getFileName()));
            } catch (IOException e) {
                log.warn("删旧备份文件失败 {}：{}", r.getFileName(), e.getMessage());
            }
        }
        recordRepository.deleteAll(old);
        log.info("清理 {} 天前的备份 {} 条", keepDays, old.size());
    }

    /** 某天最新的成功备份，客户端启动补下用 */
    public BackupRecord latestOf(LocalDate date) {
        return recordRepository.findFirstByBackupDateAndStatusOrderByIdDesc(date, BackupStatus.OK).orElse(null);
    }

    public List<BackupRecord> recent() {
        return recordRepository.findTop60ByOrderByIdDesc();
    }

    public BackupRecord byId(Long id) {
        return recordRepository.findById(id).orElseThrow(() -> BizException.notFound("备份记录不存在"));
    }

    public Path fileOf(BackupRecord record) {
        Path file = dir().resolve(record.getFileName()).normalize();
        if (!file.startsWith(dir())) {
            throw BizException.forbidden("备份文件路径不合法");
        }
        if (!Files.isRegularFile(file)) {
            throw BizException.notFound("备份文件已不在磁盘上（可能被清理了）");
        }
        return file;
    }

    public void markDownloaded(BackupRecord record) {
        record.setDownloadCount(record.getDownloadCount() + 1);
        recordRepository.save(record);
    }

    /** 客户端下载密码校验，常量时间比较，别用 equals 漏时序 */
    public boolean passwordMatches(String input) {
        String expected = setting().getDownloadPassword();
        if (expected == null || expected.isBlank() || input == null) {
            return false;
        }
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                input.getBytes(StandardCharsets.UTF_8));
    }

    public Map<String, Object> toMap(BackupRecord r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.getId());
        m.put("fileName", r.getFileName());
        m.put("backupDate", r.getBackupDate() == null ? null : r.getBackupDate().toString());
        m.put("sizeBytes", r.getSizeBytes() == null ? 0L : r.getSizeBytes());
        m.put("sizeText", humanSize(r.getSizeBytes() == null ? 0L : r.getSizeBytes()));
        m.put("status", r.getStatus() == null ? null : r.getStatus().name());
        m.put("statusText", statusText(r.getStatus()));
        m.put("message", r.getMessage());
        m.put("triggerType", r.getTriggerType());
        m.put("startedAt", r.getStartedAt() == null ? null : r.getStartedAt().format(HUMAN));
        m.put("finishedAt", r.getFinishedAt() == null ? null : r.getFinishedAt().format(HUMAN));
        m.put("downloadCount", r.getDownloadCount());
        return m;
    }

    public static String humanSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return String.format("%.1f KB", bytes / 1024.0);
        }
        return String.format("%.1f MB", bytes / 1024.0 / 1024.0);
    }

    private String statusText(BackupStatus status) {
        if (status == null) {
            return "";
        }
        return switch (status) {
            case RUNNING -> "进行中";
            case OK -> "成功";
            case FAIL -> "失败";
        };
    }

    private String truncate(String text, int max) {
        if (text == null) {
            return null;
        }
        return text.length() <= max ? text : text.substring(0, max);
    }

    /** jdbc:mysql://host:port/db?xxx → 三段 */
    record Jdbc(String host, int port, String database) {
        static Jdbc parse(String url) {
            String rest = url;
            int idx = rest.indexOf("//");
            if (idx >= 0) {
                rest = rest.substring(idx + 2);
            }
            int q = rest.indexOf('?');
            if (q >= 0) {
                rest = rest.substring(0, q);
            }
            int slash = rest.indexOf('/');
            String hostPort = slash >= 0 ? rest.substring(0, slash) : rest;
            String db = slash >= 0 ? rest.substring(slash + 1) : "appointment";
            String host = hostPort;
            int port = 3306;
            int colon = hostPort.lastIndexOf(':');
            if (colon >= 0) {
                host = hostPort.substring(0, colon);
                try {
                    port = Integer.parseInt(hostPort.substring(colon + 1));
                } catch (NumberFormatException ignore) {
                    port = 3306;
                }
            }
            if (host.isEmpty()) {
                host = "localhost";
            }
            return new Jdbc(host, port, db.isEmpty() ? "appointment" : db);
        }
    }

    /** 距上次成功备份多久（首页/后台展示用） */
    public String sinceLastOk() {
        return recordRepository.findTop60ByOrderByIdDesc().stream()
                .filter(r -> r.getStatus() == BackupStatus.OK)
                .findFirst()
                .map(r -> {
                    Duration d = Duration.between(r.getFinishedAt() == null ? r.getStartedAt() : r.getFinishedAt(),
                            LocalDateTime.now());
                    long hours = d.toHours();
                    if (hours < 1) {
                        return Math.max(1, d.toMinutes()) + " 分钟前";
                    }
                    return hours + " 小时前";
                })
                .orElse("还没有成功备份");
    }
}
