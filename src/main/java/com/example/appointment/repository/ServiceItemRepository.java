package com.example.appointment.repository;

import com.example.appointment.domain.ItemStatus;
import com.example.appointment.entity.ServiceItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ServiceItemRepository extends JpaRepository<ServiceItem, Long> {

    List<ServiceItem> findAllByOrderByBuiltinAscIdAsc();

    List<ServiceItem> findByStatusOrderByBuiltinAscIdAsc(ItemStatus status);

    List<ServiceItem> findByStatusAndBuiltinFalseOrderByBuiltinAscIdAsc(ItemStatus status);

    Optional<ServiceItem> findByItemName(String itemName);

    boolean existsByItemName(String itemName);
}