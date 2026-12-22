package com.example.appointment.repository;

import com.example.appointment.domain.AppointmentStatus;
import com.example.appointment.entity.Appointment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.time.LocalDate;
import java.util.List;

public interface AppointmentRepository extends JpaRepository<Appointment, Long>, JpaSpecificationExecutor<Appointment> {

    Page<Appointment> findByUserId(Long userId, Pageable pageable);

    Page<Appointment> findByUserIdAndStatus(Long userId, AppointmentStatus status, Pageable pageable);

    Page<Appointment> findByWorkerIdOrderByAppointDateDescIdDesc(Long workerId, Pageable pageable);

    Page<Appointment> findByWorkerIdAndStatusOrderByAppointDateDescIdDesc(Long workerId, AppointmentStatus status, Pageable pageable);

    Page<Appointment> findByWorkerIdAndAppointDateOrderByAppointTimeAsc(Long workerId, LocalDate appointDate, Pageable pageable);

    List<Appointment> findTop50ByUserIdOrderByCreateTimeDescIdDesc(Long userId);

    /** 待上传账单：已结账但还没传账单照片的单 */
    List<Appointment> findTop50ByWorkerIdAndStatusAndBillStateOrderByIdDesc(Long workerId,
                                                                           AppointmentStatus status,
                                                                           String billState);

    long countByWorkerIdAndAppointDateAndStatusIn(Long workerId, LocalDate appointDate, List<AppointmentStatus> statuses);

    List<Appointment> findByWorkerIdAndAppointDateAndStatusIn(Long workerId, LocalDate appointDate, List<AppointmentStatus> statuses);

    long countByWorkerIdAndAppointDateAndAppointTimeAndStatusIn(Long workerId, LocalDate appointDate,
                                                                String appointTime, List<AppointmentStatus> statuses);

    long countByWorkerIdAndAppointDateAndAppointTimeAndStatusInAndIdNot(Long workerId, LocalDate appointDate,
                                                                       String appointTime,
                                                                       List<AppointmentStatus> statuses, Long id);

    long countByUserIdAndStatus(Long userId, AppointmentStatus status);

    long countByWorkerId(Long workerId);

    long countByItemId(Long itemId);
}