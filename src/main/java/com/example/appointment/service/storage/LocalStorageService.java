package com.example.appointment.service.storage;

import com.example.appointment.common.BizException;
import com.example.appointment.config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;

/**
 * 本地磁盘存储：文件落在 {@code app.upload-dir}（默认 ./uploads）下，
 * 对外路径 {@code /uploads/{用途}/{文件名}} 由 {@code WebConfig} 的静态映射直接发出去。
 *
 * <p>这是默认实现，行为和改造前完全一致——同一台机器、同一个目录、同一个 URL。
 * 数据库备份（uploads/backup）不受这个接口管，仍然走 {@code BackupService}。</p>
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.storage", name = "type", havingValue = "local", matchIfMissing = true)
public class LocalStorageService implements StorageService {

    private final Path root;

    public LocalStorageService(AppProperties properties) {
        this.root = Paths.get(properties.getUploadDir()).toAbsolutePath().normalize();
        log.info("文件存储：本地磁盘 {}（app.storage.type=local）", root);
    }

    @Override
    public String provider() {
        return "local";
    }

    @Override
    public String describe() {
        return "本地磁盘 " + root;
    }

    @Override
    public String put(String folder, String filename, byte[] data, String contentType) {
        StorageService.requireFolder(folder, "local");
        Path dir = root.resolve(folder).normalize();
        if (!dir.startsWith(root)) {
            throw new BizException("存储目录不合法");
        }
        Path file = dir.resolve(filename).normalize();
        if (!file.startsWith(root)) {
            throw new BizException("文件名不合法");
        }
        try {
            Files.createDirectories(dir);
            Files.write(file, data, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException e) {
            log.error("本地写文件失败：{}", file, e);
            throw new BizException("保存图片失败，请稍后重试");
        }
        return StorageService.url(folder, filename);
    }

    @Override
    public String accessUrl(String path) {
        // 本地直接由静态映射发文件，相对路径交给前端拼域名（小程序 fullUrl、Web 后台 baseUrl）
        return path;
    }

    @Override
    public byte[] read(String path, long maxBytes) {
        Path file = resolve(path);
        if (file == null) {
            return null;
        }
        try {
            if (!Files.isReadable(file) || Files.isDirectory(file) || Files.size(file) > maxBytes) {
                return null;
            }
            return Files.readAllBytes(file);
        } catch (IOException e) {
            log.warn("本地读文件失败：{}", file, e);
            return null;
        }
    }

    @Override
    public boolean delete(String path) {
        Path file = resolve(path);
        if (file == null) {
            return false;
        }
        try {
            return Files.deleteIfExists(file);
        } catch (IOException e) {
            log.warn("本地删文件失败：{}", file, e);
            return false;
        }
    }

    /** 对外路径 → 本地绝对路径，非法或越界返回 null */
    public Path resolve(String path) {
        String rel = StorageService.relative(path);
        if (rel == null) {
            return null;
        }
        Path file = root.resolve(rel).normalize();
        return file.startsWith(root) ? file : null;
    }

    /** 上传根目录，给需要直接摸磁盘的老代码（备份、静态映射）用 */
    public Path root() {
        return root;
    }
}
