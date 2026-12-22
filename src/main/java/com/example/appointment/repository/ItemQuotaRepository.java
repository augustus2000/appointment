package com.example.appointment.repository;

import com.example.appointment.entity.ItemQuota;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ItemQuotaRepository extends JpaRepository<ItemQuota, Long> {

    List<ItemQuota> findByUserId(Long userId);

    /** 一次查一批顾客的计次余额（选人页一行显示「某项目还剩几次」） */
    List<ItemQuota> findByUserIdIn(Collection<Long> userIds);

    Optional<ItemQuota> findByUserIdAndItemId(Long userId, Long itemId);

    /**
     * 扣次 / 充值时锁行，避免并发扣成负数。
     * 行不存在时返回空，由调用方决定是新建（充值）还是次数不足（扣次）。
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select q from ItemQuota q where q.userId = :userId and q.itemId = :itemId")
    Optional<ItemQuota> findForUpdate(@Param("userId") Long userId, @Param("itemId") Long itemId);
}
