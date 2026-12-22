package com.example.appointment.repository;

import com.example.appointment.domain.PrintJobStatus;
import com.example.appointment.entity.PrintJob;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface PrintJobRepository extends JpaRepository<PrintJob, Long> {

    /** 还没打成功的任务：客户端连上时补发，最多 20 条，按时间顺序 */
    List<PrintJob> findTop20ByStatusInOrderByIdAsc(Collection<PrintJobStatus> statuses);

    List<PrintJob> findTop20ByIdGreaterThanAndStatusInOrderByIdAsc(Long id, Collection<PrintJobStatus> statuses);

    List<PrintJob> findTop30ByOrderByIdDesc();

    /** 还没打成功的任务数，首页/小程序用来提示"还有几张没打" */
    long countByStatusIn(Collection<PrintJobStatus> statuses);
}
