package com.example.appointment.controller;

import com.example.appointment.common.ApiResponse;
import com.example.appointment.common.BizException;
import com.example.appointment.service.storage.StorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Base64;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 图片上传，按用途分目录：avatar、proof、article、bill、misc。
 * 目录名走白名单，前端传不认识的值统一丢 misc，避免乱建目录。
 *
 * <p>这里只管「把图处理成什么样」，不管「存到哪儿」——落本地磁盘还是腾讯云 COS
 * 由 {@link StorageService} 的实现决定，配置一个 {@code app.storage.type} 就切过去，
 * 返回值格式两种模式完全一样（{@code /uploads/xxx}），所以数据库和前端都不用动。</p>
 *
 * <p>上传时统一压一遍：最长边缩到 {@link #MAX_SIDE} 以内、重编码成 JPEG（质量 0.85），
 * 同时生成同目录的 {@code xxx_thumb.jpg} 缩略图（最长边 {@link #THUMB_SIDE}），列表小图加载缩略图。
 * 手机相册里动辄 1-2MB、4000px 的长截图，原样存下来小程序 image 解码很吃力，
 * 会出现「灰框不显示、点开预览又能看」的情况，压过之后就不会了。</p>
 */
@RestController
@RequestMapping("/api/upload")
@RequiredArgsConstructor
public class UploadController {

    /** 允许的图片用途，对应 uploads 下的一级子目录 */
    private static final Set<String> TYPES = Set.of("avatar", "proof", "article", "bill", "misc");

    /** 压缩后最长边（像素），够大屏展示，也不至于让手机解码吃力 */
    private static final int MAX_SIDE = 1280;

    /** 缩略图最长边（像素），列表里 100rpx 左右的小图用它，手机解码几乎没负担 */
    private static final int THUMB_SIDE = 320;

    private static final float JPEG_QUALITY = 0.85f;

    /** 内联返回的图片上限，缩略图十几 KB，原图也就一两百 KB */
    private static final long MAX_INLINE_BYTES = 512 * 1024L;

    private final StorageService storage;

    @PostMapping
    public ApiResponse<Map<String, String>> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "type", required = false) String type) throws IOException {
        if (file.isEmpty()) {
            throw new BizException("请选择要上传的文件");
        }
        String contentType = file.getContentType();
        if (contentType == null || !contentType.startsWith("image/")) {
            throw new BizException("仅支持上传图片文件");
        }
        BufferedImage source;
        try (InputStream in = file.getInputStream()) {
            source = ImageIO.read(in);
        }
        if (source == null) {
            throw new BizException("图片解析失败，请换一张试试");
        }

        String folder = normalizeType(type);
        BufferedImage big = shrink(source, MAX_SIDE);
        BufferedImage small = shrink(source, THUMB_SIDE);

        String base = UUID.randomUUID().toString().replace("-", "");
        String filename = base + ".jpg";
        String thumbName = base + "_thumb.jpg";
        String url = storage.put(folder, filename, toJpeg(big), "image/jpeg");
        String thumb = storage.put(folder, thumbName, toJpeg(small), "image/jpeg");
        return ApiResponse.ok(Map.of("url", url, "thumb", thumb));
    }

    /**
     * 把上传目录里的图片读成 data URI。
     * 真机调试走局域网 http，部分机型 image 组件直接加载 http 图片会被拦（模拟器不会），
     * 前端加载失败就调这里拿 base64 渲染，跟头像那套 {@code /api/avatar/{id}} 一个思路。
     */
    @GetMapping("/inline")
    public ApiResponse<Map<String, String>> inline(@RequestParam("path") String path) {
        String value = path == null ? "" : path.trim();
        if (StorageService.relative(value) == null) {
            throw new BizException("只能读上传目录里的图片");
        }
        byte[] data = storage.read(value, MAX_INLINE_BYTES);
        if (data == null || data.length == 0) {
            return ApiResponse.ok(Map.of());
        }
        String mime = StorageService.mimeOf(value);
        String inline = "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(data);
        return ApiResponse.ok(Map.of("data", inline));
    }

    /** 按最长边等比缩小；本来就小的原样返回 */
    private BufferedImage shrink(BufferedImage source, int limit) {
        int width = source.getWidth();
        int height = source.getHeight();
        int maxSide = Math.max(width, height);
        if (maxSide <= limit) {
            return source;
        }
        double scale = (double) limit / maxSide;
        int targetWidth = Math.max(1, (int) Math.round(width * scale));
        int targetHeight = Math.max(1, (int) Math.round(height * scale));
        BufferedImage target = new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = target.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            // 透明区域铺白底，转 JPEG 不会发黑
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, targetWidth, targetHeight);
            graphics.drawImage(source, 0, 0, targetWidth, targetHeight, null);
        } finally {
            graphics.dispose();
        }
        return target;
    }

    /**
     * 统一编码成 JPEG 字节：照片体积小、手机解码快。
     * 以前是直接写文件，现在写内存——不落盘的实现（对象存储）要的是字节数组，
     * 顺带也避免了「写盘成功、上传云端失败」这种半截状态。
     */
    private byte[] toJpeg(BufferedImage image) throws IOException {
        BufferedImage rgb = image;
        if (rgb.getType() != BufferedImage.TYPE_INT_RGB) {
            BufferedImage converted = new BufferedImage(rgb.getWidth(), rgb.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = converted.createGraphics();
            try {
                graphics.setColor(Color.WHITE);
                graphics.fillRect(0, 0, rgb.getWidth(), rgb.getHeight());
                graphics.drawImage(rgb, 0, 0, null);
            } finally {
                graphics.dispose();
            }
            rgb = converted;
        }
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpg");
        if (!writers.hasNext()) {
            throw new BizException("服务端缺少图片处理能力");
        }
        ImageWriter writer = writers.next();
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (OutputStream out = buffer;
             ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed()) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(JPEG_QUALITY);
            }
            writer.setOutput(ios);
            writer.write(null, new IIOImage(rgb, null, null), param);
        } finally {
            writer.dispose();
        }
        return buffer.toByteArray();
    }

    private String normalizeType(String type) {
        String value = type == null ? "" : type.trim().toLowerCase(Locale.ROOT);
        return TYPES.contains(value) ? value : "misc";
    }
}
