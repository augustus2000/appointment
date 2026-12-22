package com.example.appointment.service.storage;

import com.example.appointment.common.BizException;
import com.example.appointment.config.AppProperties;
import io.minio.GetObjectArgs;
import io.minio.GetObjectResponse;
import io.minio.GetPresignedObjectUrlArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.StatObjectArgs;
import io.minio.errors.ErrorResponseException;
import io.minio.http.Method;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.ByteArrayInputStream;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * S3 协议实现：MinIO / AWS S3 / Ceph / SeaweedFS / 阿里云 OSS 的 S3 端点都能连。
 *
 * <p>{@code app.storage.type} 写 {@code s3}、{@code minio}、{@code silo} 都会装配这个类
 * （三个名字指向同一套实现，写哪个顺手用哪个）。</p>
 *
 * <p>与 COS 实现的差异只在「怎么拿到客户端」：这里靠 endpoint + accessKey/secretKey，
 * 所以自建 MinIO、云厂商的 S3 兼容端点、本地容器里的 MinIO 用的是同一份代码。</p>
 *
 * <p>{@code root-dir} 留空就表示桶根：对象键直接是 {@code {用途}/{文件名}}。
 * 一个桶只装一个环境（比如 dev-upload / prod-upload）时就这么用；
 * 多个环境共用一个桶时再填 dev / test / prod 分隔。</p>
 *
 * <p>桶保持私有，{@link #accessUrl} 每次现签一个带有效期的地址，
 * {@code MediaController} 收到 {@code /uploads/**} 就 302 跳过去，
 * 真正的字节由对象存储直出，不占服务器出口带宽。</p>
 */
@Slf4j
@Component
@ConditionalOnExpression("'${app.storage.type:local}'.matches('(?i)s3|minio|silo')")
public class S3StorageService implements StorageService {

    private final MinioClient client;
    private final String bucket;
    private final String rootDir;
    private final int presignSeconds;

    public S3StorageService(AppProperties properties) {
        AppProperties.Storage.S3 s3 = properties.getStorage().getS3();
        String endpoint = require(s3.getEndpoint(), "app.storage.s3.endpoint / 环境变量 S3_ENDPOINT");
        String lower = endpoint.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            throw new IllegalStateException(
                    "app.storage.s3.endpoint 必须带协议头，例如 https://minio.example.com:9000（当前：" + endpoint + "）");
        }
        String accessKey = require(s3.getAccessKey(), "app.storage.s3.access-key / 环境变量 S3_ACCESS_KEY");
        String secretKey = require(s3.getSecretKey(), "app.storage.s3.secret-key / 环境变量 S3_SECRET_KEY");
        this.bucket = require(s3.getBucket(), "app.storage.s3.bucket / 环境变量 S3_BUCKET");
        // root-dir 允许为空：空 = 桶根，对象键就是 proof/xxx.jpg
        this.rootDir = trimSlashes(s3.getRootDir() == null ? "" : s3.getRootDir());
        this.presignSeconds = Math.max(60, s3.getPresignSeconds());

        MinioClient.Builder builder = MinioClient.builder()
                .endpoint(endpoint)
                .credentials(accessKey, secretKey);
        if (StringUtils.hasText(s3.getRegion())) {
            builder.region(s3.getRegion().trim());
        }
        this.client = builder.build();

        log.info("文件存储：S3 协议 endpoint={} bucket={} root={} region={} 签名有效期={}s（access-key {}）",
                endpoint, bucket, rootDir.isEmpty() ? "桶根" : rootDir,
                StringUtils.hasText(s3.getRegion()) ? s3.getRegion() : "默认",
                presignSeconds, StorageService.mask(accessKey));
    }

    @Override
    public String provider() {
        return "s3";
    }

    @Override
    public String describe() {
        return "S3 兼容存储 " + bucket + (rootDir.isEmpty() ? "" : "/" + rootDir);
    }

    @Override
    public String put(String folder, String filename, byte[] data, String contentType) {
        StorageService.requireFolder(folder, "s3");
        String key = keyOf(folder + "/" + filename);
        try (ByteArrayInputStream in = new ByteArrayInputStream(data)) {
            client.putObject(PutObjectArgs.builder()
                    .bucket(bucket)
                    .object(key)
                    // partSize 传 -1 让 SDK 自己定分片大小；图片也就是一两百 KB，走单个 PUT
                    .stream(in, data.length, -1)
                    .contentType(StringUtils.hasText(contentType) ? contentType : StorageService.mimeOf(filename))
                    .build());
        } catch (Exception e) {
            log.error("上传到 S3 失败 key={}", key, e);
            throw new BizException("图片上传到云端失败，请稍后重试");
        }
        return StorageService.url(folder, filename);
    }

    @Override
    public String accessUrl(String path) {
        String rel = StorageService.relative(path);
        if (rel == null) {
            return path;
        }
        try {
            return client.getPresignedObjectUrl(GetPresignedObjectUrlArgs.builder()
                    .method(Method.GET)
                    .bucket(bucket)
                    .object(keyOf(rel))
                    .expiry(presignSeconds, TimeUnit.SECONDS)
                    .build());
        } catch (Exception e) {
            log.error("生成 S3 签名地址失败 key={}", keyOf(rel), e);
            throw new BizException("图片地址生成失败，请稍后重试");
        }
    }

    @Override
    public byte[] read(String path, long maxBytes) {
        String rel = StorageService.relative(path);
        if (rel == null) {
            return null;
        }
        String key = keyOf(rel);
        try (GetObjectResponse response = client.getObject(GetObjectArgs.builder()
                .bucket(bucket)
                .object(key)
                .build())) {
            return StorageService.readLimited(response, maxBytes);
        } catch (ErrorResponseException e) {
            // 对象不存在是正常情况（老图还在本地），不值得打 error
            log.warn("S3 对象不存在或不可读 key={}：{}", key, e.errorResponse().code());
            return null;
        } catch (Exception e) {
            log.warn("读取 S3 对象失败 key={}", key, e);
            return null;
        }
    }

    @Override
    public boolean delete(String path) {
        String rel = StorageService.relative(path);
        if (rel == null) {
            return false;
        }
        try {
            client.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(keyOf(rel)).build());
            return true;
        } catch (Exception e) {
            log.warn("删除 S3 对象失败 key={}", keyOf(rel), e);
            return false;
        }
    }

    /** 对象是否存在，给排障和迁移脚本用 */
    public boolean exists(String path) {
        String rel = StorageService.relative(path);
        if (rel == null) {
            return false;
        }
        try {
            client.statObject(StatObjectArgs.builder().bucket(bucket).object(keyOf(rel)).build());
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** 相对键 → 对象键：[{root-dir}/]{用途}/{文件名} */
    private String keyOf(String relative) {
        return rootDir.isEmpty() ? relative : rootDir + "/" + relative;
    }

    private static String require(String value, String hint) {
        if (!StringUtils.hasText(value)) {
            throw new IllegalStateException("app.storage.type=s3 但缺少配置：" + hint + "（当前为空）");
        }
        return value.trim();
    }

    private static String trimSlashes(String value) {
        String v = value.trim();
        while (v.startsWith("/")) {
            v = v.substring(1);
        }
        while (v.endsWith("/")) {
            v = v.substring(0, v.length() - 1);
        }
        return v;
    }
}
