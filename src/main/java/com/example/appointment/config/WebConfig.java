package com.example.appointment.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Paths;

/**
 * 静态资源映射：本地上传目录 -> /uploads/**。
 *
 * <p>只在 {@code app.storage.type=local} 时注册。云端模式（cos）下这个前缀交给
 * {@code MediaController} 转 302 到签名地址，两个处理器抢同一个路径会互相打架，
 * 所以这里是互斥的。</p>
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

    private final AppProperties properties;

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String type = properties.getStorage().getType();
        if (!"local".equalsIgnoreCase(type)) {
            log.info("app.storage.type={}：/uploads/** 交给 MediaController 转签名地址，不注册本地静态映射", type);
            return;
        }
        String location = "file:" + Paths.get(properties.getUploadDir()).toAbsolutePath().normalize() + "/";
        log.info("静态资源映射 /uploads/** -> {}", location);
        registry.addResourceHandler("/uploads/**").addResourceLocations(location);
    }
}
