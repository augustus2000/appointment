package com.example.appointment.repository;

import com.example.appointment.entity.WorkerBlockSlot;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface WorkerBlockSlotRepository extends JpaRepository<WorkerBlockSlot, Long> {

    List<WorkerBlockSlot> findByWorkerIdAndBlockDateBetweenOrderByBlockDateAscTimeSlotAsc(
            Long workerId, LocalDate start, LocalDate end);

    List<WorkerBlockSlot> findByWorkerIdAndBlockDateOrderByTimeSlotAsc(Long workerId, LocalDate date);

    List<WorkerBlockSlot> findByWorkerIdAndBlockDateGreaterThanEqualOrderByBlockDateAscTimeSlotAsc(
            Long workerId, LocalDate start);

    @Modifying
    @Query("delete from WorkerBlockSlot s where s.workerId = :workerId and s.blockDate = :date")
    void deleteByWorkerIdAndBlockDate(@Param("workerId") Long workerId, @Param("date") LocalDate date);
}
