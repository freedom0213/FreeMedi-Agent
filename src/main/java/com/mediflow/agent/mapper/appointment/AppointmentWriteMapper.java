package com.mediflow.agent.mapper.appointment;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Mapper
public interface AppointmentWriteMapper {
    @Select("""
            <script>
            SELECT id, patient_id, slot_id, booked_via FROM appointment WHERE appointment_no=#{number}
            <if test="patientId != null">AND patient_id=#{patientId}</if>
            </script>
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Optional<VisitTarget> findVisit(@Param("number") String number, @Param("patientId") Long patientId);

    @Select("""
            SELECT s.status, s.start_at, s.end_at, ds.schedule_date FROM appointment_slot s
            JOIN doctor_schedule ds ON ds.id=s.schedule_id WHERE s.id=#{slotId} FOR UPDATE
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Optional<VisitSlot> lockVisitSlot(@Param("slotId") long slotId);

    @Update("UPDATE appointment SET status='CHECKED_IN', checked_in_at=#{at} WHERE id=#{id}")
    void checkIn(@Param("id") long id, @Param("at") Instant at);

    @Update("UPDATE appointment SET status='CANCELLED', cancelled_at=#{at} WHERE id=#{id}")
    void cancel(@Param("id") long id, @Param("at") Instant at);

    @Select("SELECT id FROM appointment WHERE slot_id=#{slotId} AND status IN ('BOOKED','CHECKED_IN','VISITED') FOR UPDATE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<Long> lockActiveVisits(@Param("slotId") long slotId);

    @Update("UPDATE appointment_slot SET status=#{status}, version=version+1 WHERE id=#{slotId}")
    void releaseSlot(@Param("slotId") long slotId, @Param("status") String status);

    @Insert("""
            INSERT INTO operation_audit_log(operation_no, patient_id, operator_type, operator_id,
                operation_type, target_type, target_id, result_status)
            VALUES (#{number},#{patientId},#{operatorType},#{operatorId},#{operation},'APPOINTMENT',#{id},'SUCCEEDED')
            """)
    void insertVisitAudit(@Param("number") String number, @Param("patientId") long patientId,
                          @Param("operatorType") String operatorType, @Param("operatorId") long operatorId,
                          @Param("operation") String operation, @Param("id") long id);

    @Insert("""
            INSERT INTO appointment(appointment_no, patient_id, department_id, doctor_id, slot_id,
                booked_via, status, idempotency_key, confirmed_version, booked_at, rescheduled_from_id)
            VALUES (#{number},#{patientId},#{departmentId},#{doctorId},#{slotId},#{source},'BOOKED',
                #{key},0,#{bookedAt},#{originalId})
            """)
    void insertReplacement(Replacement row);

    @Update("UPDATE appointment SET status='RESCHEDULED' WHERE id=#{id}")
    void markRescheduled(@Param("id") long id);

    @Select("""
            SELECT audit.target_id=#{originalId} AND audit.request_digest=SHA2(CONCAT(#{originalId}, ':', #{slotId}), 256) AS matches_request,
                   audit.result_code, replacement.appointment_no
            FROM operation_audit_log audit
            LEFT JOIN appointment replacement ON replacement.rescheduled_from_id=audit.target_id
            WHERE audit.patient_id=#{patientId} AND audit.operation_type='APPOINTMENT_RESCHEDULE' AND audit.idempotency_key=#{key}
            ORDER BY audit.id LIMIT 1
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Optional<RescheduleOutcome> recordedReschedule(@Param("originalId") long originalId, @Param("slotId") long slotId,
                                                   @Param("patientId") long patientId, @Param("key") String key);

    @Insert("""
            INSERT INTO operation_audit_log(operation_no, patient_id, operator_type, operator_id, operation_type,
                target_type, target_id, idempotency_key, result_status, result_code, request_digest)
            VALUES (#{number},#{patientId},'PATIENT',#{patientId},'APPOINTMENT_RESCHEDULE','APPOINTMENT',#{originalId},
                #{key,jdbcType=VARCHAR},#{result},#{code,jdbcType=VARCHAR},SHA2(CONCAT(#{originalId}, ':', #{slotId}), 256))
            """)
    void insertRescheduleAudit(RescheduleAudit row);

    @Select("SELECT status FROM appointment WHERE appointment_no=#{number} AND patient_id=#{patientId}")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    String verify(@Param("number") String number, @Param("patientId") long patientId);

    @Select("""
            SELECT a.appointment_no, a.booked_via AS source, a.slot_id, p.plan_no,
                   a.confirmed_version AS version, a.status
            FROM appointment a LEFT JOIN agent_plan p ON p.id=a.plan_id
            WHERE a.patient_id=#{patientId} AND a.idempotency_key=#{key}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Optional<StoredIntent> lookup(@Param("patientId") long patientId, @Param("key") String key);

    @Select("""
            SELECT a.appointment_no, a.status FROM appointment a JOIN agent_plan p ON p.id=a.plan_id
            WHERE a.patient_id=#{patientId} AND a.booked_via='AGENT' AND p.plan_no=#{planNo}
              AND a.confirmed_version=#{version} AND p.version=#{version}
            LIMIT 2
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<AppointmentStatus> lookupPlan(@Param("patientId") long patientId, @Param("planNo") String planNo,
                                       @Param("version") int version);

    @Select("""
            SELECT COALESCE(audit.target_id,0) AS slot_id, audit.result_code, p.plan_no, COALESCE(p.version,0) AS version
            FROM operation_audit_log audit LEFT JOIN agent_plan p ON p.id=audit.plan_id
            WHERE audit.patient_id=#{patientId} AND audit.idempotency_key=#{key}
              AND audit.operation_type='APPOINTMENT_CREATE' AND audit.result_status='REJECTED'
              AND audit.result_code NOT IN ('IDEMPOTENCY_CONFLICT','PLAN_NOT_FOUND')
            ORDER BY audit.id LIMIT 1
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Optional<StoredRejection> recordedRejection(@Param("patientId") long patientId, @Param("key") String key);

    @Select("""
            SELECT appointment_no, plan_id, slot_id, booked_via AS source, status FROM appointment
            WHERE patient_id=#{patientId} AND idempotency_key=#{key}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Optional<ExistingRow> findExisting(@Param("patientId") long patientId, @Param("key") String key);

    @Select("""
            SELECT id, department_id, doctor_id, slot_id, version, status, expires_at
            FROM agent_plan WHERE plan_no=#{planNo} AND patient_id=#{patientId} AND version=#{version} FOR UPDATE
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Optional<PlanRow> lockPlan(@Param("planNo") String planNo, @Param("patientId") long patientId,
                               @Param("version") int version);

    @Select("""
            SELECT id, status FROM appointment_slot
            WHERE id=#{slotId} AND schedule_id=#{scheduleId} AND start_at > UTC_TIMESTAMP(3)
              AND EXISTS (SELECT 1 FROM doctor_schedule ds WHERE ds.id=appointment_slot.schedule_id AND ds.schedule_date<=#{endDate})
            FOR UPDATE
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Optional<SlotInventory> lockBookableSlot(@Param("slotId") long slotId, @Param("scheduleId") long scheduleId,
                                            @Param("endDate") LocalDate endDate);

    @Select("""
            SELECT ds.id AS schedule_id, ds.doctor_id, d.department_id
            FROM appointment_slot s JOIN doctor_schedule ds ON ds.id=s.schedule_id
            JOIN doctor d ON d.id=ds.doctor_id WHERE s.id=#{slotId}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Optional<SlotPath> findSlotPath(@Param("slotId") long slotId);

    @Update("UPDATE appointment_slot SET status='RESERVED', version=version+1 WHERE id=#{slotId} AND status='AVAILABLE'")
    int reserveSlot(@Param("slotId") long slotId);

    @Insert("""
            INSERT INTO appointment(appointment_no, patient_id, department_id, doctor_id, slot_id,
                plan_id, booked_via, status, idempotency_key, confirmed_version, booked_at)
            VALUES (#{number},#{patientId},#{departmentId},#{doctorId},#{slotId},#{planId,jdbcType=BIGINT},
                #{source},'BOOKED',#{key},#{version},UTC_TIMESTAMP(3))
            """)
    void insertBooking(BookingRow row);

    @Select("SELECT id FROM appointment WHERE appointment_no=#{number}")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Optional<Long> appointmentId(@Param("number") String number);

    @Update("UPDATE agent_plan SET status='EXECUTED' WHERE id=#{id} AND status='CONFIRMED'")
    void markPlanExecuted(@Param("id") long id);

    @Insert("""
            INSERT INTO operation_audit_log(operation_no, patient_id, operator_type, operator_id,
                operation_type, target_type, target_id, plan_id, idempotency_key, result_status, result_code)
            VALUES (#{number},#{patientId},#{operatorType},#{patientId},'APPOINTMENT_CREATE',#{targetType},
                #{targetId,jdbcType=BIGINT},#{planId,jdbcType=BIGINT},#{key},#{result},#{code,jdbcType=VARCHAR})
            """)
    void insertBookingAudit(BookingAudit row);

    record VisitTarget(long id, long patientId, long slotId, String bookedVia) {}
    record VisitSlot(String status, Instant startAt, Instant endAt, LocalDate scheduleDate) {}
    record Replacement(String number, long patientId, long departmentId, long doctorId, long slotId,
                       String source, String key, Instant bookedAt, long originalId) {}
    record RescheduleOutcome(Boolean matchesRequest, String resultCode, String appointmentNo) {}
    record RescheduleAudit(String number, long patientId, long originalId, long slotId, String key, String result, String code) {}
    record StoredIntent(String appointmentNo, String source, long slotId, String planNo, int version, String status) {}
    record AppointmentStatus(String appointmentNo, String status) {}
    record StoredRejection(long slotId, String resultCode, String planNo, int version) {}
    record ExistingRow(String appointmentNo, Long planId, long slotId, String source, String status) {}
    record PlanRow(long id, long departmentId, long doctorId, long slotId, int version, String status, Instant expiresAt) {}
    record SlotInventory(long id, String status) {}
    record SlotPath(long scheduleId, long doctorId, long departmentId) {}
    record BookingRow(String number, long patientId, long departmentId, long doctorId, long slotId,
                      Long planId, String source, String key, int version) {}
    record BookingAudit(String number, long patientId, String operatorType, String targetType, Long targetId,
                        Long planId, String key, String result, String code) {}
}
