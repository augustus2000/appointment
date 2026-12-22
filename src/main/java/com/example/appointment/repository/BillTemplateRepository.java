package com.example.appointment.repository;

import com.example.appointment.entity.BillTemplate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface BillTemplateRepository extends JpaRepository<BillTemplate, Long> {

    /** 取某个 code 当前生效的版本（版本号最大且启用） */
    Optional<BillTemplate> findFirstByCodeAndEnabledTrueOrderByVersionDesc(String code);

    Optional<BillTemplate> findFirstByCodeOrderByVersionDesc(String code);
}
