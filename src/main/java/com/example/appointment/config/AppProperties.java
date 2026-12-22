package com.example.appointment.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 应用配置：JWT、文件上传目录、微信小程序。
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private String uploadDir = "./uploads";

    private final Storage storage = new Storage();

    private final Jwt jwt = new Jwt();

    private final Wx wx = new Wx();

    private final Print print = new Print();

    private final Admin admin = new Admin();

    private final Backup backup = new Backup();

    /**
     * 文件存储：local 落本机 upload-dir，cos 落腾讯云对象存储，s3 落 S3 兼容存储。
     * 各实现在 {@code com.example.appointment.service.storage} 包里，业务层只认 StorageService 接口。
     *
     * <p>要加阿里云 OSS 之类的第三种，只在这个类里加一个子节点（比如 {@code Oss}），
     * 再到 storage 包里加一个实现类即可，上传/读取/前端都不用改。</p>
     */
    @Getter
    @Setter
    public static class Storage {
        /** local：本机 upload-dir（默认，行为和以前一致）；cos：腾讯云 COS；s3 / minio / silo：S3 兼容存储 */
        private String type = "local";
        private final Cos cos = new Cos();
        private final S3 s3 = new S3();

        /** 腾讯云对象存储。密钥走环境变量，别写进 yml 提交上去 */
        @Getter
        @Setter
        public static class Cos {
            private String secretId = "";
            private String secretKey = "";
            /** 存储桶地域，如 ap-shanghai */
            private String region = "ap-shanghai";
            /** 存储桶名，形如 augustus-1250000000 */
            private String bucket = "";
            /** 对象键根目录，对应桶里按环境建的目录：prod / test / dev */
            private String rootDir = "dev";
            /** 私有读签名地址有效期（秒），默认 1 小时 */
            private int presignSeconds = 3600;
            /** 建连超时（毫秒），默认值偏长，图片上传卡住时会把请求线程一起拖住 */
            private int connectTimeoutMs = 5000;
            /** 读写超时（毫秒） */
            private int socketTimeoutMs = 30000;
        }

        /**
         * S3 兼容存储：MinIO、AWS S3、Ceph、SeaweedFS、阿里云 OSS 的 S3 端点都走这一套。
         * 自建 MinIO 填 http://ip:9000 即可，不需要 region（填了也不影响）。
         */
        @Getter
        @Setter
        public static class S3 {
            /** 端点，必须带协议头：http://127.0.0.1:9000 或 https://minio.example.com */
            private String endpoint = "";
            /** 访问密钥（MinIO 里就是 MINIO_ROOT_USER 或某个 access key） */
            private String accessKey = "";
            private String secretKey = "";
            private String bucket = "";
            /** 桶里的前缀目录。留空 = 桶根（一个桶一个环境时就这么用）；多环境共桶再填 dev / test / prod */
            private String rootDir = "";
            /** 云厂商的 S3 端点才需要，自建 MinIO 留空或写 us-east-1 */
            private String region = "us-east-1";
            /** 私有读签名地址有效期（秒） */
            private int presignSeconds = 3600;
        }
    }

    @Getter
    @Setter
    public static class Jwt {
        /** HS256 密钥，长度需 >= 32 字节 */
        private String secret = "appointment-miniapp-jwt-secret-key-change-me-please";
        /** 登录有效期（小时） */
        private long expireHours = 168;
    }

    /** Web 管理端：口令登录 + 用哪个账号当管理员 */
    @Getter
    @Setter
    public static class Admin {
        /** 上线前务必改掉（也可用环境变量 ADMIN_WEB_PASSWORD 覆盖） */
        private String webPassword = "augustus-admin";
        /** 口令登录后以哪个 user_id 的身份签发 token，必须是 role=ADMIN */
        private long userId = 2;
    }

    /**
     * PC 打印客户端配置：WebSocket 长连接 + 打印密钥。
     * WebSocket 和 HTTP 共用 server.port，不单独开端口。
     */
    @Getter
    @Setter
    public static class Print {
        /** 客户端建连/请求时带的密钥，生产用环境变量 PRINT_KEY 覆盖 */
        private String key = "";
        /** 小票抬头的店名 */
        private String shopName = "奥古斯都推拿";
        /** 长连接路径 */
        private String wsPath = "/ws/print";
        /** 对外暴露的端口（等于 server.port，供客户端与文档对齐） */
        private int port = 8080;
    }

    /**
     * 数据库备份：每天定时 mysqldump 一份，落到 uploadDir/backup 下。
     * 时间/开关/保留天数/下载密码都能在 Web 后台改（存 backup_settings 表），
     * 这里的值只是首次建表时的默认值。
     */
    @Getter
    @Setter
    public static class Backup {
        /** 默认开关 */
        private boolean enabled = true;
        /** 默认每天几点跑，HH:mm */
        private String time = "02:00";
        /** 默认保留天数 */
        private int keepDays = 14;
        /** 默认下载密码（客户端下载备份时要填），上线前改掉 */
        private String password = "augustus-backup";
        /** mysqldump 可执行文件路径；留空则按 PATH + 常见安装位置找 */
        private String mysqldump = "";
        /** 备份目录名，相对 uploadDir */
        private String dir = "backup";
        /** 单次备份超时（秒） */
        private int timeoutSeconds = 600;
    }

    /**
     * 微信小程序配置：wx.login 换 openid 登录。
     * 正式环境必须配置 app-id / app-secret，并关闭 mock-enabled。
     */
    @Getter
    @Setter
    public static class Wx {
        private String appId = "";
        private String appSecret = "";
        /** 本地联调开关：开启后不请求微信接口，直接使用请求里的 openId 或 mock-open-id */
        private boolean mockEnabled = false;
        /** mock 模式下未传 openId 时使用的默认 openid */
        private String mockOpenId = "mock-openid-001";
    }
}