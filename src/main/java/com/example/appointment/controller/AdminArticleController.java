package com.example.appointment.controller;

import com.example.appointment.common.ApiResponse;
import com.example.appointment.dto.ArticleRequest;
import com.example.appointment.dto.ArticleVO;
import com.example.appointment.dto.StatusUpdateRequest;
import com.example.appointment.service.ArticleService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理员端：首页内容（公众号文章 / 视频号视频）维护。
 * 临时测试功能，后续可能下掉。
 */
@RestController
@RequestMapping("/api/admin/articles")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminArticleController {

    private final ArticleService articleService;

    @GetMapping
    public ApiResponse<List<ArticleVO>> list() {
        return ApiResponse.ok(articleService.listAll());
    }

    @PostMapping
    public ApiResponse<ArticleVO> create(@Valid @RequestBody ArticleRequest request) {
        return ApiResponse.ok(articleService.create(request));
    }

    @PatchMapping("/{id}/status")
    public ApiResponse<ArticleVO> updateStatus(@PathVariable Long id,
                                               @Valid @RequestBody StatusUpdateRequest request) {
        return ApiResponse.ok(articleService.updateEnabled(id, request.status()));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        articleService.delete(id);
        return ApiResponse.ok();
    }
}
