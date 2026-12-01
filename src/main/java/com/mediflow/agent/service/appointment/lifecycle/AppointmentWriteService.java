package com.mediflow.agent.service.appointment.lifecycle;

import com.mediflow.agent.mapper.appointment.AppointmentLockMapper;
import com.mediflow.agent.mapper.appointment.AppointmentWriteMapper;
import com.mediflow.agent.mapper.appointment.AppointmentWriteMapper.BookingAudit;
import com.mediflow.agent.mapper.appointment.AppointmentWriteMapper.BookingRow;
import com.mediflow.agent.mapper.appointment.AppointmentWriteMapper.PlanRow;
import com.mediflow.agent.mapper.appointment.AppointmentWriteMapper.Replacement;
import com.mediflow.agent.mapper.appointment.AppointmentWriteMapper.RescheduleAudit;
import com.mediflow.agent.mapper.appointment.AppointmentWriteMapper.SlotPath;
import com.mediflow.agent.mapper.appointment.AppointmentWriteMapper.VisitSlot;
import com.mediflow.agent.mapper.appointment.AppointmentWriteMapper.VisitTarget;
import com.mediflow.agent.service.appointment.policy.HospitalRules;
import com.mediflow.agent.service.appointment.query.SlotQueryService;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import com.mediflow.agent.agent.booking.PlanStatus;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The single write entry point for appointments.
 *
 * <p>Both the agent confirmation flow and the ordinary portal booking flow call this class, so slot
 * locking, idempotency and auditing cannot be bypassed by adding another code path. It deliberately
 * knows nothing about agent tasks: an agent caller passes a {@link PlanClaim} whose plan row is
 * validated inside the same transaction that reserves the slot.
 *
 * <p>Doctor and department are always derived from the locked database rows, never from the caller,
 * so a request cannot book a slot that does not belong to the claimed doctor or department.
 */
@Service
@Profile("mysql")
public final class AppointmentWriteService {
    private static final Logger logger = LoggerFactory.getLogger(AppointmentWriteService.class);

    /** Where a booking came from. Recorded on the appointment row and used by audit. */
    public enum Source { AGENT, PORTAL }

    /** Who is booking. Mirrors the agent layer's principal without depending on it. */
    public record Actor(long userId, String type) {
        public Actor {
            if (userId <= 0 || type == null || type.isBlank()) {
                throw new IllegalArgumentException("booking actor is incomplete");
            }
        }
    }

    /** An agent plan the caller believes is confirmable; revalidated under lock in the transaction. */
    public record PlanClaim(String planNo, int version) {
        public PlanClaim {
            if (planNo == null || planNo.isBlank() || version <= 0) {
                throw new IllegalArgumentException("plan claim is incomplete");
            }
        }
    }

    /**
     * Exactly one target must be supplied: {@code plan} on the agent path, or {@code slotId} on the
     * portal path.
     */
    public record BookingCommand(Actor actor, String idempotencyKey, Source source,
                                 Long slotId, PlanClaim plan) {
        public BookingCommand {
            if (actor == null || idempotencyKey == null || idempotencyKey.isBlank() || source == null) {
                throw new IllegalArgumentException("booking command is incomplete");
            }
            if ((plan == null) == (slotId == null)) {
                throw new IllegalArgumentException("booking command needs exactly one target");
            }
        }

        public static BookingCommand forPlan(Actor actor, String idempotencyKey, String planNo, int version) {
            return new BookingCommand(actor, idempotencyKey, Source.AGENT, null, new PlanClaim(planNo, version));
        }

        public static BookingCommand forSlot(Actor actor, String idempotencyKey, long slotId) {
            return new BookingCommand(actor, idempotencyKey, Source.PORTAL, slotId, null);
        }
    }

    public record BookingResult(Outcome outcome, String appointmentNo, String code, String message) {
        public enum Outcome { CREATED, EXISTING, REJECTED }

        public boolean success() {
            return outcome != Outcome.REJECTED;
        }

        static BookingResult created(String appointmentNo) {
            return new BookingResult(Outcome.CREATED, appointmentNo, null, "预约已创建");
        }

        static BookingResult existing(String appointmentNo) {
            return new BookingResult(Outcome.EXISTING, appointmentNo, null, "预约已存在，已返回原预约");
        }

        static BookingResult replay(String appointmentNo, String status) {
            return switch (status) {
                case "CANCELLED" -> new BookingResult(Outcome.REJECTED, appointmentNo, "APPOINTMENT_CANCELLED", "原预约已取消。");
                case "RESCHEDULED" -> new BookingResult(Outcome.REJECTED, appointmentNo, "APPOINTMENT_RESCHEDULED",
                        "原预约已改约，可从原预约详情查看新预约。");
                case "INTERRUPTED" -> new BookingResult(Outcome.REJECTED, appointmentNo, "APPOINTMENT_INTERRUPTED",
                        "原排班已停诊，请查看预约详情中的院方安排。");
                default -> existing(appointmentNo);
            };
        }

        static BookingResult failure(String code, String message) {
            return new BookingResult(Outcome.REJECTED, null, code, message);
        }
    }

    public record VerificationResult(boolean success, String message, String code) {
    }

    public record RescheduleCommand(long patientId, String appointmentNo, long slotId, String idempotencyKey) {
    }

    public record LifecycleResult(boolean success, String code, String message) {
        static LifecycleResult accepted(String message) {
            return new LifecycleResult(true, null, message);
        }

        static LifecycleResult refused(String code, String message) {
            return new LifecycleResult(false, code, message);
        }
    }

    private final AppointmentWriteMapper mapper;
    private final AppointmentLockMapper locks;
    private final Clock clock;
    private final HospitalRules rules;
    private final TransactionTemplate transactions;
    /**
     * Used only when the booking transaction is already rolling back, so the failure record cannot
     * share it. Best effort: it must never replace the original error.
     */
    private final TransactionTemplate failureAuditTransactions;

    public AppointmentWriteService(AppointmentWriteMapper mapper, PlatformTransactionManager transactionManager, Clock clock,
                                   HospitalRules rules, AppointmentLockMapper locks) {
        this.clock = clock;
        this.rules = rules;
        this.mapper = mapper;
        this.locks = locks;
        this.transactions = new TransactionTemplate(transactionManager);
        this.failureAuditTransactions = new TransactionTemplate(transactionManager);
        this.failureAuditTransactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Runs the booking and records the outcome.
     *
     * <p>A business refusal is a normal result, not an error: {@link #bookInTransaction} returns it
     * and the transaction commits, so a refusal is audited inside that same transaction. Only an
     * unexpected exception rolls the transaction back, and that path needs its own transaction to be
     * able to leave a record at all.
     */
    public BookingResult book(BookingCommand command) {
        try {
            return transactions.execute(status -> bookInTransaction(command));
        } catch (DuplicateKeyException duplicate) {
            return transactions.execute(status -> resolveDuplicate(command, duplicate));
        } catch (RuntimeException unexpected) {
            auditUnexpectedFailure(command, unexpected);
            throw unexpected;
        }
    }

    public LifecycleResult cancel(String appointmentNo, long patientId) {
        return transactions.execute(tx -> changeVisit(appointmentNo, patientId, patientId, false));
    }

    public LifecycleResult checkIn(String appointmentNo, long administratorId) {
        return transactions.execute(tx -> changeVisit(appointmentNo, null, administratorId, true));
    }

    private LifecycleResult changeVisit(String appointmentNo, Long owner, long actor, boolean checkIn) {
        var target = findVisit(appointmentNo, owner);
        if (target == null) return LifecycleResult.refused("NOT_FOUND", "找不到这笔预约。");

        // Match the booking and closing order. Read mutable status only after locking the inventory.
        locks.lockPatient(target.patientId());
        SlotPath path = findSlotPath(target.slotId());
        String department = locks.lockDepartment(path.departmentId());
        String doctor = locks.lockDoctor(path.departmentId(), path.doctorId());
        String schedule = locks.lockSchedule(path.doctorId(), path.scheduleId());
        var slot = lockVisitSlot(target.slotId());
        String status = lockVisitStatus(target.id());
        var now = clock.instant();
        boolean clinicOpen = "ACTIVE".equals(department) && "ACTIVE".equals(doctor) && "OPEN".equals(schedule);

        if (checkIn) {
            if ("CHECKED_IN".equals(status)) return LifecycleResult.accepted("此预约已签到。");
            if (!"BOOKED".equals(status) || !clinicOpen || !"RESERVED".equals(slot.status())) {
                return LifecycleResult.refused("CHECK_IN_UNAVAILABLE", "当前预约无法签到，请核对预约和排班状态。");
            }
            var rule = rules.active();
            if (now.isBefore(rule.checkInFrom(slot.startAt())) || !now.isBefore(slot.endAt())) {
                return LifecycleResult.refused("CHECK_IN_OUTSIDE_WINDOW", "签到时间为预约开始前 " +
                        rule.checkInLead() + " 分钟至预约时段结束前。");
            }
            mapper.checkIn(target.id(), now);
        } else {
            if ("CANCELLED".equals(status)) return LifecycleResult.accepted("此预约已取消。");
            if (!"BOOKED".equals(status)) {
                return LifecycleResult.refused("CANCEL_UNAVAILABLE", "当前预约无法线上取消，请联系分诊台。");
            }
            if (!now.isBefore(rules.active().cancelBefore(slot.scheduleDate()))) {
                return LifecycleResult.refused("CANCEL_CUTOFF_PASSED", "已过线上取消时间，请联系分诊台。");
            }
            mapper.cancel(target.id(), now);
            releaseVacantSlot(target.slotId(), slot, clinicOpen, now);
        }
        mapper.insertVisitAudit("AUD-" + UUID.randomUUID().toString().replace("-", "").toUpperCase(),
                target.patientId(), checkIn ? "ADMIN" : "PATIENT", actor,
                checkIn ? "APPOINTMENT_CHECK_IN" : "APPOINTMENT_CANCEL", target.id());
        return LifecycleResult.accepted(checkIn ? "签到成功。" : "预约已取消。");
    }

    private VisitTarget findVisit(String number, Long patientId) {
        return mapper.findVisit(number, patientId).orElse(null);
    }

    private VisitSlot lockVisitSlot(long slotId) {
        return mapper.lockVisitSlot(slotId).orElseThrow(() -> new EmptyResultDataAccessException(1));
    }

    private String lockVisitStatus(long appointmentId) {
        var status = locks.lockAppointmentStatus(appointmentId);
        if (status == null) throw new EmptyResultDataAccessException(1);
        return status;
    }

    private void releaseVacantSlot(long slotId, VisitSlot slot, boolean clinicOpen, Instant now) {
        if ("RESERVED".equals(slot.status()) && mapper.lockActiveVisits(slotId).isEmpty()) {
            mapper.releaseSlot(slotId, clinicOpen && now.isBefore(slot.startAt()) ? "AVAILABLE" : "CLOSED");
        }
    }

    public BookingResult reschedule(RescheduleCommand command) {
        try {
            return transactions.execute(tx -> rescheduleInTransaction(command));
        } catch (RuntimeException failure) {
            try {
                failureAuditTransactions.executeWithoutResult(tx -> {
                    var original = findVisit(command.appointmentNo(), command.patientId());
                    if (original != null) auditReschedule(command, original.id(), "FAILED", "INTERNAL_ERROR", null);
                });
            } catch (RuntimeException auditFailure) {
                logger.warn("Could not audit failed reschedule: patient={} appointment={}",
                        command.patientId(), command.appointmentNo(), auditFailure);
            }
            throw failure;
        }
    }

    public Optional<BookingResult> lookupReschedule(RescheduleCommand command) {
        var original = findVisit(command.appointmentNo(), command.patientId());
        return original == null ? Optional.of(BookingResult.failure("NOT_FOUND", "找不到这笔预约。"))
                : recordedReschedule(command, original.id());
    }

    private BookingResult rescheduleInTransaction(RescheduleCommand command) {
        locks.lockPatient(command.patientId());
        var original = findVisit(command.appointmentNo(), command.patientId());
        if (original == null) return BookingResult.failure("NOT_FOUND", "找不到这笔预约。");
        var previous = recordedReschedule(command, original.id());
        if (previous.isPresent()) return previous.get();

        var oldPath = findSlotPath(original.slotId());
        var newPath = findSlotPath(command.slotId());
        String department = locks.lockDepartment(oldPath.departmentId());
        String doctor = locks.lockDoctor(oldPath.departmentId(), oldPath.doctorId());
        String oldSchedule = locks.lockSchedule(oldPath.doctorId(), oldPath.scheduleId());
        boolean sameDoctor = newPath != null && oldPath.doctorId() == newPath.doctorId()
                && oldPath.departmentId() == newPath.departmentId();
        // Both schedules are protected by the same doctor lock, also taken by booking and schedule closure.
        String newSchedule = sameDoctor ? locks.lockSchedule(oldPath.doctorId(), newPath.scheduleId()) : null;
        var oldSlot = lockVisitSlot(original.slotId());
        var newSlot = "OPEN".equals(newSchedule) && command.slotId() != original.slotId()
                ? lockVisitSlot(command.slotId()) : null;
        String status = lockVisitStatus(original.id());
        Instant now = clock.instant();
        if (!"BOOKED".equals(status) || !"RESERVED".equals(oldSlot.status()) || !now.isBefore(oldSlot.endAt())) {
            return rejectReschedule(command, original.id(), "ORIGINAL_UNAVAILABLE");
        }
        if (!now.isBefore(rules.active().cancelBefore(oldSlot.scheduleDate()))) {
            return rejectReschedule(command, original.id(), "RESCHEDULE_CUTOFF_PASSED");
        }
        if (command.slotId() == original.slotId()) return rejectReschedule(command, original.id(), "SAME_SLOT");
        if (newPath != null && !sameDoctor) return rejectReschedule(command, original.id(), "DIFFERENT_DOCTOR");
        var today = SlotQueryService.hospitalDate(now);
        if (newSlot == null || !"ACTIVE".equals(department) || !"ACTIVE".equals(doctor)
                || newSlot.scheduleDate().isBefore(today) || newSlot.scheduleDate().isAfter(rules.active().patientEnd(today))
                || !now.isBefore(newSlot.startAt())) {
            return rejectReschedule(command, original.id(), "SLOT_NOT_FOUND");
        }
        if (!reserveSlot(command.slotId())) return rejectReschedule(command, original.id(), "SLOT_UNAVAILABLE");

        String replacement = newAppointmentNumber();
        mapper.insertReplacement(new Replacement(replacement, command.patientId(), oldPath.departmentId(), oldPath.doctorId(),
                command.slotId(), original.bookedVia(), "RESCHEDULE-" + UUID.randomUUID(), now, original.id()));
        mapper.markRescheduled(original.id());
        releaseVacantSlot(original.slotId(), oldSlot, "OPEN".equals(oldSchedule), now);
        auditReschedule(command, original.id(), "SUCCEEDED", null, command.idempotencyKey());
        return new BookingResult(BookingResult.Outcome.CREATED, replacement, null, "改约成功。");
    }

    private Optional<BookingResult> recordedReschedule(RescheduleCommand command, long originalId) {
        return mapper.recordedReschedule(originalId, command.slotId(), command.patientId(), command.idempotencyKey())
                .map(row -> {
                    if (!Boolean.TRUE.equals(row.matchesRequest())) return keyConflict();
                    return row.resultCode() != null ? rescheduleRejection(row.resultCode())
                            : new BookingResult(BookingResult.Outcome.EXISTING, row.appointmentNo(), null, "已核验这次改约。");
                });
    }

    private BookingResult rejectReschedule(RescheduleCommand command, long originalId, String code) {
        auditReschedule(command, originalId, "REJECTED", code, command.idempotencyKey());
        return rescheduleRejection(code);
    }

    public static BookingResult rescheduleRejection(String code) {
        return BookingResult.failure(code, switch (code) {
            case "ORIGINAL_UNAVAILABLE" -> "原预约状态已变化，请返回详情核对。";
            case "RESCHEDULE_CUTOFF_PASSED" -> "已过线上改约时间。";
            case "SAME_SLOT" -> "请选择与原预约不同的时段。";
            case "DIFFERENT_DOCTOR" -> "请选择原科室、原医生的号源。";
            case "SLOT_UNAVAILABLE" -> "该时段已被预约，本次改约未变更原预约。";
            case "SLOT_NOT_FOUND" -> "所选时段已不可预约，本次改约未变更原预约。";
            default -> "系统处理失败，本次改约未变更原预约。";
        });
    }

    private void auditReschedule(RescheduleCommand command, long originalId, String result, String code, String key) {
        mapper.insertRescheduleAudit(new RescheduleAudit(UUID.randomUUID().toString(), command.patientId(),
                originalId, command.slotId(), key, result, code));
    }

    public VerificationResult verify(String appointmentNo, long patientId) {
        if (appointmentNo == null || appointmentNo.isBlank() || patientId <= 0) {
            return new VerificationResult(false, "预约核验参数无效", null);
        }
        String status = mapper.verify(appointmentNo, patientId);
        if (status == null) return new VerificationResult(false, "未找到预约记录", null);
        if ("CANCELLED".equals(status)) return new VerificationResult(false, "原预约已取消。", "APPOINTMENT_CANCELLED");
        if ("RESCHEDULED".equals(status)) {
            return new VerificationResult(false, "原预约已改约，可从原预约详情查看新预约。", "APPOINTMENT_RESCHEDULED");
        }
        if ("INTERRUPTED".equals(status)) {
            return new VerificationResult(false, "原排班已停诊，请查看预约详情中的院方安排。", "APPOINTMENT_INTERRUPTED");
        }
        return "BOOKED".equals(status) || "CHECKED_IN".equals(status) || "VISITED".equals(status)
                ? new VerificationResult(true, "预约核验成功", null)
                : new VerificationResult(false, "当前预约状态无法核验", null);
    }

    /** Reads the outcome of the exact original intent. This path never reserves or audits a new attempt. */
    public Optional<BookingResult> lookup(BookingCommand command) {
        var original = mapper.lookup(command.actor().userId(), command.idempotencyKey());
        if (original.isPresent()) {
            var row = original.get();
            return Optional.of(matchesIntent(command, row.source(), row.slotId(), row.planNo(), row.version())
                    ? BookingResult.replay(row.appointmentNo(), row.status()) : keyConflict());
        }
        return Optional.ofNullable(recordedRejection(command));
    }

    /** Older Agent checkpoints may lack the key. Only an appointment attached to that exact plan qualifies. */
    public Optional<BookingResult> lookupPlan(long patientId, PlanClaim plan) {
        var rows = mapper.lookupPlan(patientId, plan.planNo(), plan.version());
        return rows.size() == 1 ? Optional.of(BookingResult.replay(rows.get(0).appointmentNo(), rows.get(0).status()))
                : Optional.empty();
    }

    private BookingResult recordedRejection(BookingCommand command) {
        return mapper.recordedRejection(command.actor().userId(), command.idempotencyKey())
                .map(row -> matchesIntent(command, row.planNo() == null ? "PORTAL" : "AGENT",
                                row.slotId(), row.planNo(), row.version())
                        ? BookingResult.failure(row.resultCode(), "原预约未提交：" + rejectionMessage(row.resultCode()))
                        : keyConflict()).orElse(null);
    }

    private static BookingResult keyConflict() {
        return BookingResult.failure("IDEMPOTENCY_CONFLICT", "原请求标识已用于其他预约方案或号源。");
    }

    private static String rejectionMessage(String code) {
        return switch (code) {
            case "SLOT_UNAVAILABLE" -> "号源已被占用，请重新选择。";
            case "SLOT_INVALID", "SLOT_NOT_FOUND" -> "号源已失效，请重新查询。";
            case "PLAN_EXPIRED" -> "方案已过期，请重新查询。";
            default -> "预约条件未通过校验。";
        };
    }

    private static boolean matchesIntent(BookingCommand command, String source, long slotId, String planNo, int version) {
        return source.equals(command.source().name()) && (command.plan() == null
                ? Objects.equals(slotId, command.slotId())
                : command.plan().planNo().equals(planNo) && command.plan().version() == version);
    }

    private BookingResult bookInTransaction(BookingCommand command) {
        // Same patient and key must observe the first outcome even when two different slots are sent.
        locks.lockPatient(command.actor().userId());
        if (command.plan() != null) {
            PlanRow plan = findPlanForUpdate(command);
            if (plan == null) {
                return reject(command, "PLAN_NOT_FOUND", "预约方案不存在或不属于当前用户", null, null);
            }
            BookingResult existing = findExisting(command, plan.id(), null);
            if (existing != null) {
                return existing;
            }
            BookingResult recorded = recordedRejection(command);
            if (recorded != null) return recorded;
            if (!PlanStatus.CONFIRMED.name().equals(plan.status())) {
                return reject(command, "PLAN_NOT_CONFIRMED", "预约方案尚未完成确认",
                        plan.id(), plan.slotId());
            }
            if (!plan.expiresAt().isAfter(Instant.now())) {
                return reject(command, "PLAN_EXPIRED", "预约方案已过期，请重新查询号源",
                        plan.id(), plan.slotId());
            }
            SlotRow slot = findSlotForUpdate(plan.slotId());
            if (slot == null || slot.doctorId() != plan.doctorId()
                    || slot.departmentId() != plan.departmentId()) {
                return reject(command, "SLOT_INVALID", "预约方案对应的号源已失效", plan.id(), plan.slotId());
            }
            return reserveAndWrite(command, slot, plan.id(), plan.version());
        }

        BookingResult existing = findExisting(command, null, command.slotId());
        if (existing != null) {
            return existing;
        }
        BookingResult recorded = recordedRejection(command);
        if (recorded != null) return recorded;
        SlotRow slot = findSlotForUpdate(command.slotId());
        if (slot == null) {
            return reject(command, "SLOT_NOT_FOUND", "号源不存在或已被关闭", null, command.slotId());
        }
        return reserveAndWrite(command, slot, null, 0);
    }

    /**
     * Returns a business refusal and records it, so a patient asking "why did my booking not go
     * through" can be answered. The record shares the caller's transaction, which commits because a
     * refusal is a result rather than an exception.
     */
    private BookingResult reject(BookingCommand command, String code, String message,
                                Long planRowId, Long slotId) {
        insertAudit(command, "REJECTED", code, slotId == null ? "APPOINTMENT" : "APPOINTMENT_SLOT",
                slotId, planRowId);
        return BookingResult.failure(code, message);
    }

    /** Reserves the already locked slot and writes the appointment inside the caller's transaction. */
    private BookingResult reserveAndWrite(BookingCommand command, SlotRow slot,
                                          Long planRowId, int confirmedVersion) {
        if (!"AVAILABLE".equals(slot.status()) || !reserveSlot(slot.id())) {
            return reject(command, "SLOT_UNAVAILABLE", "号源已被占用", planRowId, slot.id());
        }

        String appointmentNo = newAppointmentNumber();
        mapper.insertBooking(new BookingRow(appointmentNo, command.actor().userId(), slot.departmentId(), slot.doctorId(),
                slot.id(), planRowId, command.source().name(), command.idempotencyKey(), confirmedVersion));
        long appointmentId = mapper.appointmentId(appointmentNo).orElseThrow(() -> new EmptyResultDataAccessException(1));
        if (planRowId != null) {
            mapper.markPlanExecuted(planRowId);
        }
        insertAudit(command, "SUCCEEDED", null, "APPOINTMENT", appointmentId, planRowId);
        return BookingResult.created(appointmentNo);
    }

    private boolean reserveSlot(long slotId) {
        return mapper.reserveSlot(slotId) == 1;
    }

    private static String newAppointmentNumber() {
        return "APT-" + UUID.randomUUID().toString().replace("-", "").toUpperCase();
    }

    /**
     * Writes one audit row. {@code target} names what the operation acted on: the created appointment
     * on success, or the slot the patient tried to book when the operation was refused.
     */
    private void insertAudit(BookingCommand command, String resultStatus, String resultCode,
                             String targetType, Long targetId, Long planRowId) {
        mapper.insertBookingAudit(new BookingAudit("AUD-" + UUID.randomUUID().toString().replace("-", "").toUpperCase(),
                command.actor().userId(), command.actor().type(), targetType, targetId, planRowId,
                command.idempotencyKey(), resultStatus, resultCode));
    }

    /**
     * Records an unexpected failure in its own transaction, because the booking transaction is
     * already rolling back. The record is best effort: a problem while auditing must not replace the
     * original error the caller needs to see.
     */
    private void auditUnexpectedFailure(BookingCommand command, RuntimeException cause) {
        String target = command.slotId() == null ? "APPOINTMENT" : "APPOINTMENT_SLOT";
        try {
            failureAuditTransactions.executeWithoutResult(status -> insertAudit(command,
                    "FAILED", "INTERNAL_ERROR", target, command.slotId(), null));
        } catch (RuntimeException auditFailure) {
            // The audit row shares patient_id and idempotency_key with the appointment row, so a
            // failure caused by one of those columns cannot be audited either. The application log
            // is then the only record, which is why it carries the identifying fields.
            logger.warn("could not record a failed appointment attempt: status=FAILED code=INTERNAL_ERROR "
                            + "patient={} target={} targetId={} cause={}",
                    command.actor().userId(), target, command.slotId(), cause.toString(), auditFailure);
        }
    }

    private BookingResult resolveDuplicate(BookingCommand command, DuplicateKeyException duplicate) {
        Long planRowId = null;
        Long slotId = command.slotId();
        if (command.plan() != null) {
            PlanRow plan = findPlanForUpdate(command);
            if (plan == null) {
                return reject(command, "PLAN_NOT_FOUND", "预约方案不存在或不属于当前用户", null, null);
            }
            planRowId = plan.id();
            slotId = null;
        }
        BookingResult existing = findExisting(command, planRowId, slotId);
        if (existing == null) {
            throw duplicate;
        }
        return existing;
    }

    /**
     * Idempotent replay lookup. An agent booking is tied to its plan, a portal booking to its slot,
     * so reusing a key for a different target is reported instead of silently returning the first one.
     */
    private BookingResult findExisting(BookingCommand command, Long planRowId, Long slotId) {
        var row = mapper.findExisting(command.actor().userId(), command.idempotencyKey()).orElse(null);
        if (row == null) return null;
        if (!command.source().name().equals(row.source())) return keyConflict();
        if (planRowId != null && !Objects.equals(row.planId(), planRowId)) {
            return reject(command, "IDEMPOTENCY_CONFLICT", "幂等键已用于其他预约方案", planRowId, null);
        }
        if (planRowId == null && slotId != null && row.slotId() != slotId) {
            return reject(command, "IDEMPOTENCY_CONFLICT", "幂等键已用于其他号源", null, slotId);
        }
        return BookingResult.replay(row.appointmentNo(), row.status());
    }

    private PlanRow findPlanForUpdate(BookingCommand command) {
        return mapper.lockPlan(command.plan().planNo(), command.actor().userId(), command.plan().version()).orElse(null);
    }

    private SlotRow findSlotForUpdate(Long slotId) {
        if (slotId == null) {
            return null;
        }
        if (!rules.bookingEnabled()) return null;
        var path = findSlotPath(slotId);
        if (path == null
                || !"ACTIVE".equals(locks.lockDepartment(path.departmentId()))
                || !"ACTIVE".equals(locks.lockDoctor(path.departmentId(), path.doctorId()))
                || !"OPEN".equals(locks.lockSchedule(path.doctorId(), path.scheduleId()))) {
            return null;
        }
        return mapper.lockBookableSlot(slotId, path.scheduleId(),
                        rules.active().patientEnd(SlotQueryService.hospitalDate(clock.instant())))
                .map(row -> new SlotRow(row.id(), row.status(), path.doctorId(), path.departmentId())).orElse(null);
    }

    private SlotPath findSlotPath(long slotId) {
        return mapper.findSlotPath(slotId).orElse(null);
    }

    private record SlotRow(long id, String status, long doctorId, long departmentId) {
    }


}
