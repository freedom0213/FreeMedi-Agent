package com.mediflow.agent.mapper.appointment;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

@Mapper
public interface VisitCompletionMapper {
    @Select("""
            SELECT a.id, a.patient_id, a.department_id, sc.schedule_date
            FROM appointment a JOIN appointment_slot s ON s.id=a.slot_id
            JOIN doctor_schedule sc ON sc.id=s.schedule_id WHERE a.appointment_no=#{number}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Optional<VisitRow> visit(@Param("number") String number);

    @Update("UPDATE appointment SET status='VISITED', visited_at=#{at} WHERE id=#{id}")
    void markVisited(@Param("id") long id, @Param("at") Instant at);

    @Select("""
            SELECT id, outcome FROM appointment_visit_review
            WHERE appointment_id=#{appointmentId} ORDER BY id DESC LIMIT 1 FOR UPDATE
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Optional<ReviewRow> lockLatestReview(@Param("appointmentId") long appointmentId);

    @Insert("""
            INSERT INTO appointment_visit_review(appointment_id,audit_operation_no,outcome,reason,reviewed_at)
            VALUES (#{appointmentId},#{operation},#{outcome},#{reason},#{at})
            """)
    void insertReview(@Param("appointmentId") long appointmentId, @Param("operation") String operation,
                      @Param("outcome") String outcome, @Param("reason") String reason, @Param("at") Instant at);

    @Insert("""
            INSERT INTO operation_audit_log(operation_no,patient_id,operator_type,operator_id,
                operation_type,target_type,target_id,result_status,created_at)
            VALUES (#{operation},#{patientId},'ADMIN',#{operator},#{action},'APPOINTMENT',#{appointmentId},'SUCCEEDED',#{at})
            """)
    void insertAudit(@Param("operation") String operation, @Param("patientId") long patientId,
                     @Param("operator") long operator, @Param("action") String action,
                     @Param("appointmentId") long appointmentId, @Param("at") Instant at);

    record VisitRow(long id, long patientId, long departmentId, LocalDate scheduleDate) {}
    record ReviewRow(long id, String outcome) {}
}
