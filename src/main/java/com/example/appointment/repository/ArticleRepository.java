package com.example.appointment.repository;

import com.example.appointment.entity.Article;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ArticleRepository extends JpaRepository<Article, Long> {

    List<Article> findAllByOrderByIdDesc();

    List<Article> findByEnabledTrueOrderByIdDesc();
}
