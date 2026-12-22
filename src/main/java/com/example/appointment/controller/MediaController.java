package com.example.appointment.controller;

import com.example.appointment.config.AppProperties;
import com.example.appointment.service.storage.StorageService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.Locale;

/**
 * 云端存储模式下的 /uploads/** 入口（{@code app.storage.type} 不是 local 时生效：cos / s3 / minio / silo 都走这里）。
 *
 * <p>为什么还要保留这个前缀：数据库里存的老数据、小程序的 {@code fullUrl()}、Web 后台的
 * {@code baseUrl()} 拼的都是 {@code /uploads/xxx}。只要这里做一个 302，
 * 全部客户端一行都不用改，签名地址也不会泄露到库里、日志里。</p>
 *
 * <p>两条分支：</p>
 * <ol>
 *   <li>本地磁盘上还有这个文件（迁移前的老图、以及从不上云的数据库备份）——直接发文件；</li>
 *   <li>本地没有——签一个地址 302 跳过去，真正的字节由云端直出，不占服务器出口带宽。</li>
 * </ol>
 */
@Slf4j
@Controller
@RequiredArgsConstructor
@ConditionalOnExpression("!'local'.equalsIgnoreCase('${app.storage.type:local}')")
public class MediaController {

    /** 302 允许客户端缓存的时间，比签名有效期短，避免缓存到过期地址 */
    private static final Duration REDIRECT_CACHE = Duration.ofMinutes(30);

    private final StorageService storage;
    private final AppProperties properties;

    /** 新格式：/uploads/{用途}/{文件名} */
    @GetMapping("/uploads/{folder}/{name:.+}")
    public ResponseEntity<?> raw(@PathVariable String folder,
                                 @PathVariable String name,
                                 HttpServletRequest request) {
        return serve(folder, name, request);
    }

    /**
     * 老格式：/uploads/{文件名}（用途目录是后来才加的，早期头像、文章封面都直接躺在 uploads 根下）。
     * 少这条映射，切到云端后这些老图会集体 404 —— local 模式下由静态映射兜着，所以以前没暴露。
     */
    @GetMapping("/uploads/{name:.+}")
    public ResponseEntity<?> rawRoot(@PathVariable String name, HttpServletRequest request) {
        return serve(null, name, request);
    }

    private ResponseEntity<?> serve(String folder, String name, HttpServletRequest request) {
        Path root = Paths.get(properties.getUploadDir()).toAbsolutePath().normalize();
        Path file = folder == null ? root.resolve(name).normalize() : root.resolve(folder).resolve(name).normalize();
        if (file.startsWith(root) && Files.isReadable(file) && !Files.isDirectory(file)) {
            Resource resource = new FileSystemResource(file);
            return ResponseEntity.ok()
                    .contentType(mediaType(name))
                    .contentLength(file.toFile().length())
                    .cacheControl(CacheControl.maxAge(Duration.ofDays(7)).cachePublic())
                    .body(resource);
        }

        String path = folder == null
                ? StorageService.URL_PREFIX + name
                : StorageService.URL_PREFIX + folder + "/" + name;
        if (StorageService.relative(path) == null) {
            return ResponseEntity.notFound().build();
        }
        String signed = storage.accessUrl(path);
        if (signed == null || signed.equals(path)) {
            return ResponseEntity.notFound().build();
        }
        log.debug("{} -> 302 {}", request.getRequestURI(), signed);
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(signed))
                .cacheControl(CacheControl.maxAge(REDIRECT_CACHE).cachePublic())
                .build();
    }

    private MediaType mediaType(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".png")) {
            return MediaType.IMAGE_PNG;
        }
        if (lower.endsWith(".gif")) {
            return MediaType.IMAGE_GIF;
        }
        if (lower.endsWith(".webp")) {
            return MediaType.parseMediaType("image/webp");
        }
        if (lower.endsWith(".gz")) {
            return MediaType.parseMediaType("application/gzip");
        }
        return MediaType.IMAGE_JPEG;
    }
}
