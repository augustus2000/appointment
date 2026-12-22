package com.example.appointment.repository;

import com.example.appointment.entity.QuotaLogItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface QuotaLogItemRepository extends JpaRepository<QuotaLogItem, Long> {

    List<QuotaLogItem> findByLogIdInOrderByIdAsc(Collection<Long> logIds);
}
