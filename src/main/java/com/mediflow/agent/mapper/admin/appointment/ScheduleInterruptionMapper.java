package com.mediflow.agent.mapper.admin.appointment;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Mapper
public interface ScheduleInterruptionMapper {
    @Select("""
            SELECT d.department_id, d.id AS doctor_id, s.status
            FROM doctor_schedule s JOIN doctor d ON d.id=s.doctor_id WHERE s.id=#{id}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Optional<ScheduleRow> schedule(@Param("id") long id);

    @Select("""
            <script>
            SELECT a.id, a.patient_id, a.appointment_no, a.status, s.start_at, s.end_at, a.department_id
            FROM appointment a JOIN appointment_slot s ON s.id=a.slot_id
            WHERE s.schedule_id=#{id} AND a.status IN ('BOOKED','CHECKED_IN','VISITED') ORDER BY a.id
            <if test="lock">FOR UPDATE</if>
            </script>
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<VisitRow> visits(@Param("id") long id, @Param("lock") boolean lock);

    @Select("SELECT start_at FROM appointment_slot WHERE schedule_id=#{id} ORDER BY start_at LIMIT 1")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Optional<Instant> firstStart(@Param("id") long id);

    @Select("""
            <script>
            SELECT request_id, preview_token, public_reason, occurred_at, affected_count
            FROM schedule_interruption WHERE schedule_id=#{id}
            <if test="lock">FOR UPDATE</if>
            </script>
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Optional<InterruptionRow> interruption(@Param("id") long id, @Param("lock") boolean lock);

    @Insert("""
            INSERT INTO schedule_interruption(schedule_id,request_id,preview_token,public_reason,operator_id,occurred_at,affected_count)
            VALUES (#{id},#{requestId},#{token},#{reason},#{operator},#{at},#{affected})
            """)
    void insertInterruption(@Param("id") long id, @Param("requestId") String requestId, @Param("token") String token,
                            @Param("reason") String reason, @Param("operator") long operator, @Param("at") Instant at,
                            @Param("affected") int affected);

    @Update("UPDATE doctor_schedule SET status='CLOSED' WHERE id=#{id}")
    void closeSchedule(@Param("id") long id);

    @Update("UPDATE appointment_slot SET status='CLOSED', version=version+1 WHERE schedule_id=#{id} AND status!='CLOSED'")
    void closeSlots(@Param("id") long id);

    @Update("UPDATE appointment SET status='INTERRUPTED' WHERE id=#{id}")
    void interruptAppointment(@Param("id") long id);

    @Insert("INSERT INTO interrupted_appointment(appointment_id,schedule_id) VALUES (#{id},#{scheduleId})")
    void insertInterruptedVisit(@Param("id") long id, @Param("scheduleId") long scheduleId);

    @Select("""
            SELECT a.id, a.patient_id, a.appointment_no, a.status, s.start_at, s.end_at, a.department_id
            FROM appointment a JOIN appointment_slot s ON s.id=a.slot_id
            JOIN interrupted_appointment i ON i.appointment_id=a.id WHERE a.appointment_no=#{number}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Optional<VisitRow> interruptedVisit(@Param("number") String number);

    @Update("""
            UPDATE interrupted_appointment SET outcome=#{outcome}, arrangement=#{note}, arranged_by=#{operator}, arranged_at=UTC_TIMESTAMP(3)
            WHERE appointment_id=#{id} AND outcome IS NULL
            """)
    int arrange(@Param("id") long id, @Param("operator") long operator, @Param("outcome") String outcome, @Param("note") String note);

    @Select("""
            SELECT appointment_id FROM interrupted_appointment
            WHERE appointment_id=#{id} AND outcome=#{outcome} AND arrangement=#{note} FOR UPDATE
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Optional<Long> lockMatchingArrangement(@Param("id") long id, @Param("outcome") String outcome, @Param("note") String note);

    @Insert("""
            INSERT INTO operation_audit_log(operation_no,patient_id,operator_type,operator_id,operation_type,target_type,target_id,result_status)
            VALUES (#{operation},#{patient},'ADMIN',#{operator},#{action},'APPOINTMENT',#{id},'SUCCEEDED')
            """)
    void insertAudit(@Param("operation") String operation, @Param("patient") long patient, @Param("operator") long operator,
                     @Param("action") String action, @Param("id") long id);

    record ScheduleRow(long departmentId, long doctorId, String status) {}
    record VisitRow(long id, long patientId, String appointmentNo, String status, Timestamp startAt, Timestamp endAt, long departmentId) {}
    record InterruptionRow(String requestId, String previewToken, String publicReason, Instant occurredAt, int affectedCount) {}
}
