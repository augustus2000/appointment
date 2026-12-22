package com.example.appointment.service.storage;

import com.example.appointment.common.BizException;
import com.example.appointment.config.AppProperties;
import com.qcloud.cos.COSClient;
import com.qcloud.cos.ClientConfig;
import com.qcloud.cos.auth.BasicCOSCredentials;
import com.qcloud.cos.auth.COSCredentials;
import com.qcloud.cos.exception.CosClientException;
import com.qcloud.cos.http.HttpMethodName;
import com.qcloud.cos.model.COSObject;
import com.qcloud.cos.model.COSObjectInputStream;
import com.qcloud.cos.model.GeneratePresignedUrlRequest;
import com.qcloud.cos.model.GetObjectRequest;
import com.qcloud.cos.model.ObjectMetadata;
import com.qcloud.cos.model.PutObjectRequest;
import com.qcloud.cos.region.Region;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URL;
import java.util.Date;

/**
 * 腾讯云对象存储（COS）实现。
 *
 * <p>桶是私有读，客户端拿不到永久直链：{@link #accessUrl} 每次现签一个带有效期的地址，
 * {@code MediaController} 收到 {@code /uploads/**} 请求就 302 跳过去。</p>
 *
 * <p>对象键 = {@code {root-dir}/{用途}/{文件名}}。root-dir 就是桶里按环境建的那几个目录，
 * 生产用 prod、测试用 test、本地开发用 dev，由 {@code app.storage.cos.root-dir} 指定，
 * 三个环境同一个桶也不会互相看到对方的图。</p>
 *
 * <p>配置只要有一项缺失，启动就直接失败，并且把缺哪个环境变量写进异常消息——
 * 不要等到用户上传时报一个莫名其妙的 NullPointerException。</p>
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.storage", name = "type", havingValue = "cos")
public class CosStorageService implements StorageService, DisposableBean {

    private final COSClient client;
    private final String bucket;
    private final String rootDir;
    private final int presignSeconds;

    public CosStorageService(AppProperties properties) {
        AppProperties.Storage.Cos cos = properties.getStorage().getCos();
        String secretId = require(cos.getSecretId(), "app.storage.cos.secret-id / 环境变量 COS_SECRET_ID");
        String secretKey = require(cos.getSecretKey(), "app.storage.cos.secret-key / 环境变量 COS_SECRET_KEY");
        String region = require(cos.getRegion(), "app.storage.cos.region / 环境变量 COS_REGION");
        this.bucket = require(cos.getBucket(), "app.storage.cos.bucket / 环境变量 COS_BUCKET");
        // root-dir 允许为空：空 = 桶根（桶本身按环境分开时用），否则对象键前缀环境目录
        this.rootDir = trimSlashes(cos.getRootDir() == null ? "" : cos.getRootDir());
        this.presignSeconds = Math.max(60, cos.getPresignSeconds());

        COSCredentials credentials = new BasicCOSCredentials(secretId, secretKey);
        ClientConfig config = new ClientConfig(new Region(region));
        config.setConnectionTimeout(cos.getConnectTimeoutMs());
        config.setSocketTimeout(cos.getSocketTimeoutMs());
        this.client = new COSClient(credentials, config);

        log.info("文件存储：腾讯云 COS bucket={} region={} root={} 签名有效期={}s（secret-id {}）",
                bucket, region, rootDir.isEmpty() ? "桶根" : rootDir, presignSeconds, StorageService.mask(secretId));
    }

    @Override
    public String provider() {
        return "cos";
    }

    @Override
    public String describe() {
        return "腾讯云 COS " + bucket + (rootDir.isEmpty() ? "" : "/" + rootDir);
    }

    @Override
    public String put(String folder, String filename, byte[] data, String contentType) {
        StorageService.requireFolder(folder, "cos");
        String key = keyOf(folder + "/" + filename);
        ObjectMetadata meta = new ObjectMetadata();
        // 不设 Content-Type 会落成 application/octet-stream，浏览器点开就是下载而不是看图
        meta.setContentType(StringUtils.hasText(contentType) ? contentType : StorageService.mimeOf(filename));
        meta.setContentLength(data.length);
        try {
            client.putObject(new PutObjectRequest(bucket, key, new ByteArrayInputStream(data), meta));
        } catch (CosClientException e) {
            log.error("上传 COS 失败 key={}", key, e);
            throw new BizException("图片上传到云端失败，请稍后重试");
        }
        return StorageService.url(folder, filename);
    }

    @Override
    public String accessUrl(String path) {
        String rel = StorageService.relative(path);
        if (rel == null) {
            // 微信头像这类外链，原样交给前端
            return path;
        }
        GeneratePresignedUrlRequest request =
                new GeneratePresignedUrlRequest(bucket, keyOf(rel), HttpMethodName.GET);
        request.setExpiration(new Date(System.currentTimeMillis() + presignSeconds * 1000L));
        try {
            URL url = client.generatePresignedUrl(request);
            // 签名只算方法、路径、参数，不含协议，换成 https 不会破坏签名
            return url.toString().replaceFirst("^http://", "https://");
        } catch (CosClientException e) {
            log.error("生成 COS 签名地址失败 key={}", keyOf(rel), e);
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
        try {
            COSObject object = client.getObject(new GetObjectRequest(bucket, key));
            try (COSObjectInputStream in = object.getObjectContent()) {
                return StorageService.readLimited(in, maxBytes);
            }
        } catch (CosClientException | IOException e) {
            log.warn("读取 COS 对象失败 key={}", key, e);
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
            client.deleteObject(bucket, keyOf(rel));
            return true;
        } catch (CosClientException e) {
            log.warn("删除 COS 对象失败 key={}", keyOf(rel), e);
            return false;
        }
    }

    /** 对象是否存在，给排障接口和迁移脚本用 */
    public boolean exists(String path) {
        String rel = StorageService.relative(path);
        if (rel == null) {
            return false;
        }
        try {
            return client.doesObjectExist(bucket, keyOf(rel));
        } catch (CosClientException e) {
            log.warn("探测 COS 对象失败 key={}", keyOf(rel), e);
            return false;
        }
    }

    /** 相对键 → 桶里的完整对象键：[{root-dir}/]{用途}/{文件名} */
    private String keyOf(String relative) {
        return rootDir.isEmpty() ? relative : rootDir + "/" + relative;
    }

    private static String require(String value, String hint) {
        if (!StringUtils.hasText(value)) {
            throw new IllegalStateException("app.storage.type=cos 但缺少配置：" + hint + "（当前为空）");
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

    @Override
    public void destroy() {
        // 里面维护着连接池，不关会有线程泄漏，devtools 热重启时尤其明显
        client.shutdown();
    }
}
