package com.example.appointment.service.storage;

import java.io.IOException;
import java.util.Locale;

/**
 * 文件存储统一出口。业务代码只依赖这个接口，不关心文件到底落在本机磁盘还是对象存储。
 *
 * <h2>约定（很重要，加第三种存储时照着来就行）</h2>
 * <ol>
 *   <li><b>对外路径</b>：所有图片在库里、在接口里都叫 {@code /uploads/{用途}/{文件名}}，
 *       例如 {@code /uploads/proof/9f3c.jpg}。数据库里存的就是这个值，
 *       <b>换存储后端不用改库、不用改前端</b>。</li>
 *   <li><b>对象键</b>：由实现类自己翻译。本地是 {@code uploadDir/proof/9f3c.jpg}，
 *       腾讯云 COS 是 {@code {root-dir}/proof/9f3c.jpg}（root-dir 就是桶里的 prod/test/dev）。</li>
 *   <li><b>读取</b>：本地由静态资源映射直接发文件；云端由 {@code MediaController} 把
 *       {@code /uploads/**} 换成 302 跳转到签名地址，浏览器/小程序照旧拼服务器地址就能看。</li>
 * </ol>
 *
 * <h2>怎么再加一种存储（例如阿里云 OSS）</h2>
 * <p>只动这个包，三步：</p>
 * <ol>
 *   <li>新建 {@code OssStorageService implements StorageService}，标
 *       {@code @ConditionalOnProperty(prefix="app.storage", name="type", havingValue="oss")}；</li>
 *   <li>在 {@code AppProperties.Storage} 里加一个 {@code Oss} 子节点（老板、密钥、bucket、root-dir）；</li>
 *   <li>application.yml 里把 {@code app.storage.type} 设成 {@code oss}。</li>
 * </ol>
 * <p>上传接口、头像接口、内联接口、Web 后台、小程序一行都不用改。</p>
 */
public interface StorageService {

    /** 对外路径的固定前缀，和以前一样，别改，改了库里的老数据就全废了 */
    String URL_PREFIX = "/uploads/";

    /** 当前实现的名字，用于启动日志和排障：local / cos / 以后可能的 oss */
    String provider();

    /**
     * 存一个文件。
     *
     * @param folder      用途目录：avatar / proof / article / bill / misc
     * @param filename    文件名，调用方已经保证唯一（UUID）
     * @param data        文件字节
     * @param contentType MIME，云端必须带上，否则浏览器打开图片会变成下载
     * @return 对外路径，形如 {@code /uploads/proof/xxx.jpg}
     */
    String put(String folder, String filename, byte[] data, String contentType);

    /**
     * 把对外路径翻译成「客户端能直接访问」的地址。
     * 本地原样返回（相对路径，前端自己拼域名）；云端返回带签名的绝对地址。
     */
    String accessUrl(String path);

    /**
     * 按对外路径读原始字节，供 {@code /api/upload/inline}、{@code /api/avatar/{id}} 转 base64。
     *
     * @param maxBytes 上限，超过就返回 null（不要把大图塞进 JSON）
     * @return 文件字节；不存在、超限、读失败都返回 null
     */
    byte[] read(String path, long maxBytes);

    /** 删除，返回是否删掉了。目前业务上没有删图的地方，留给以后清理用。 */
    boolean delete(String path);

    /** 启动日志里打的一行说明 */
    default String describe() {
        return provider();
    }

    /* ==================== 公共小工具，各实现共用 ==================== */

    /**
     * 兜一层：用途目录不许为空。
     * 桶根（或 uploads 根目录）只放 avatar / proof / article / bill / misc 这些目录，
     * 一旦有人漏传 folder，文件就会散落在根上，混在目录中间很难再分回去——所以直接拦掉。
     */
    static void requireFolder(String folder, String provider) {
        if (folder == null || folder.isBlank()) {
            throw new IllegalStateException(provider + " 存储拒绝写入根目录：缺少用途目录（avatar/proof/article/bill/misc）");
        }
    }

    /**
     * 对外路径 → 相对键。{@code /uploads/proof/a.jpg} → {@code proof/a.jpg}。
     * 不认识的前缀（比如微信头像的 https 外链）返回 null。
     */
    static String relative(String path) {
        if (path == null) {
            return null;
        }
        String value = path.trim();
        if (!value.startsWith(URL_PREFIX)) {
            return null;
        }
        String rel = value.substring(URL_PREFIX.length());
        if (rel.isEmpty()) {
            return null;
        }
        // 防目录穿越：不允许 .. / . / 空段
        for (String segment : rel.split("/", -1)) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                return null;
            }
        }
        return rel;
    }

    /** 相对键 → 对外路径 */
    static String url(String folder, String filename) {
        return URL_PREFIX + folder + "/" + filename;
    }

    /** 只按扩展名猜 MIME，够用；上传时统一转 JPEG，历史数据里还有 png/webp/gif */
    static String mimeOf(String filename) {
        String name = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        String ext = dot >= 0 ? name.substring(dot + 1) : "";
        switch (ext) {
            case "png":
                return "image/png";
            case "webp":
                return "image/webp";
            case "gif":
                return "image/gif";
            default:
                return "image/jpeg";
        }
    }

    /** 读流时按上限截断，超了就停（云端读大图时防止把内存打爆） */
    static byte[] readLimited(java.io.InputStream in, long maxBytes) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long total = 0;
        int n;
        while ((n = in.read(buffer)) != -1) {
            total += n;
            if (total > maxBytes) {
                return null;
            }
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    /** 仅用于日志里打印配置，避免把密钥原样写进日志 */
    static String mask(String secret) {
        if (secret == null || secret.isEmpty()) {
            return "(空)";
        }
        if (secret.length() <= 8) {
            return "****";
        }
        return secret.substring(0, 4) + "****" + secret.substring(secret.length() - 4);
    }
}
