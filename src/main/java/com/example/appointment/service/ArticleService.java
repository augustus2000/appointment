package com.example.appointment.service;

import com.example.appointment.common.BizException;
import com.example.appointment.domain.ArticleType;
import com.example.appointment.dto.ArticleRequest;
import com.example.appointment.dto.ArticleVO;
import com.example.appointment.entity.Article;
import com.example.appointment.repository.ArticleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * 首页内容（公众号文章 / 视频号视频）：管理员维护，顾客端只读启用中的。
 */
@Service
@RequiredArgsConstructor
public class ArticleService {

    private final ArticleRepository articleRepository;

    @Transactional(readOnly = true)
    public List<ArticleVO> listAll() {
        return articleRepository.findAllByOrderByIdDesc().stream().map(ArticleVO::from).toList();
    }

    @Transactional(readOnly = true)
    public List<ArticleVO> listEnabled() {
        return articleRepository.findByEnabledTrueOrderByIdDesc().stream().map(ArticleVO::from).toList();
    }

    @Transactional
    public ArticleVO create(ArticleRequest request) {
        ArticleType type = parseType(request.type());
        Article article = new Article();
        article.setType(type);
        article.setTitle(request.title().trim());
        if (type == ArticleType.MP) {
            String url = trim(request.url());
            if (!StringUtils.hasText(url)) {
                throw new BizException("公众号文章请填写链接");
            }
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                throw new BizException("链接要以 http:// 或 https:// 开头");
            }
            article.setUrl(url);
        } else {
            String finderId = trim(request.finderId());
            String feedId = trim(request.feedId());
            if (!StringUtils.hasText(finderId) || !StringUtils.hasText(feedId)) {
                throw new BizException("视频号请同时填写视频号 ID 和 feedId");
            }
            article.setFinderId(finderId);
            article.setFeedId(feedId);
        }
        article.setEnabled(true);
        articleRepository.save(article);
        return ArticleVO.from(article);
    }

    @Transactional
    public ArticleVO updateEnabled(Long id, String status) {
        Article article = articleRepository.findById(id)
                .orElseThrow(() -> new BizException("内容不存在"));
        article.setEnabled(!"disabled".equalsIgnoreCase(status));
        articleRepository.save(article);
        return ArticleVO.from(article);
    }

    @Transactional
    public void delete(Long id) {
        if (!articleRepository.existsById(id)) {
            throw new BizException("内容不存在");
        }
        articleRepository.deleteById(id);
    }

    private ArticleType parseType(String type) {
        String value = type == null ? "" : type.trim().toLowerCase();
        return switch (value) {
            case "mp", "article", "公众号" -> ArticleType.MP;
            case "channels", "video", "视频号" -> ArticleType.CHANNELS;
            default -> throw new BizException("类型只能是公众号或视频号");
        };
    }

    private String trim(String value) {
        return value == null ? null : value.trim();
    }
}
