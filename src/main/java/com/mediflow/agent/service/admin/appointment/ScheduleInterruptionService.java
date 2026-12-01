package com.mediflow.agent.service.admin.appointment;

import com.mediflow.agent.mapper.admin.appointment.ScheduleInterruptionMapper;
import com.mediflow.agent.mapper.admin.appointment.ScheduleInterruptionMapper.InterruptionRow;
import com.mediflow.agent.mapper.admin.appointment.ScheduleInterruptionMapper.ScheduleRow;
import com.mediflow.agent.mapper.admin.appointment.ScheduleInterruptionMapper.VisitRow;
import com.mediflow.agent.mapper.appointment.AppointmentLockMapper;
import com.mediflow.agent.service.appointment.query.SlotQueryService;
import com.mediflow.agent.security.account.AdminAccess.Scope;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
@Profile("mysql")
public class ScheduleInterruptionService {
    public enum Outcome { SUBSTITUTE, FOLLOW_UP, REBOOK }
    public record Impact(String appointmentNo, String timeRange) {}
    public record Preview(String token, Instant firstStart, List<Impact> appointments) {}
    public record Result(String reason, Instant stoppedAt, int affected) {}

    private final ScheduleInterruptionMapper mapper;
    private final AppointmentLockMapper locks;
    private final Clock clock;

    public ScheduleInterruptionService(ScheduleInterruptionMapper mapper, Clock clock, AppointmentLockMapper locks) {
        this.mapper = mapper;
        this.locks = locks;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Preview preview(long schedule, Scope scope) {
        var path = path(schedule);
        scope.require(path.departmentId());
        return preview(schedule, path.status(), mapper.visits(schedule, false), firstStart(schedule));
    }

    public Result result(long schedule, Scope scope) {
        scope.require(path(schedule).departmentId());
        var stopped = mapper.interruption(schedule, false).orElse(null);
        if (stopped == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "该排班没有停诊记录。");
        return result(stopped);
    }

    @Transactional
    public Result stop(long schedule, Scope scope, long operator, UUID requestId, String token, String reason) {
        var path = path(schedule);
        scope.require(path.departmentId());
        // Keep patient locks ahead of inventory locks, including the foreign keys used by audit inserts.
        var patients = mapper.visits(schedule, false).stream().map(VisitRow::patientId).distinct().sorted().toList();
        patients.forEach(locks::lockPatient);
        locks.lockDepartment(path.departmentId());
        locks.lockDoctor(path.departmentId(), path.doctorId());
        String status = locks.lockSchedule(path.doctorId(), schedule);
        var existing = mapper.interruption(schedule, true).orElse(null);
        if (existing != null) {
            if (existing.requestId().equals(requestId.toString()) && existing.previewToken().equals(token) && existing.publicReason().equals(reason.strip())) {
                return result(existing);
            }
            throw conflict("该排班已办理停诊，请查看处理记录。");
        }
        var current = mapper.visits(schedule, true);
        var confirmation = preview(schedule, status, current, firstStart(schedule));
        if (!confirmation.token().equals(token) || current.stream().anyMatch(v -> !patients.contains(v.patientId()))) {
            throw conflict("受影响预约已变更，请重新预览名单后确认。");
        }
        var stoppedAt = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        mapper.insertInterruption(schedule, requestId.toString(), token, reason.strip(), operator, stoppedAt, current.size());
        mapper.closeSchedule(schedule);
        mapper.closeSlots(schedule);
        for (var visit : current) {
            mapper.interruptAppointment(visit.id());
            mapper.insertInterruptedVisit(visit.id(), schedule);
            audit(operator, visit, "APPOINTMENT_INTERRUPTED");
        }
        return new Result(reason.strip(), stoppedAt, current.size());
    }

    @Transactional
    public void arrange(String number, Scope scope, long operator, Outcome outcome, String note) {
        var visit = mapper.interruptedVisit(number)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到待处理预约。"));
        scope.require(visit.departmentId());
        locks.lockPatient(visit.patientId());
        int updated = mapper.arrange(visit.id(), operator, outcome.name(), note.strip());
        if (updated == 0) {
            if (mapper.lockMatchingArrangement(visit.id(), outcome.name(), note.strip()).isEmpty()) {
                throw conflict("该预约已登记处理结果，请刷新核对。");
            }
            return;
        }
        audit(operator, visit, "APPOINTMENT_ARRANGED");
    }

    private ScheduleRow path(long schedule) {
        return mapper.schedule(schedule)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到排班。"));
    }

    private Instant firstStart(long schedule) {
        return mapper.firstStart(schedule).orElseThrow(() -> conflict("该排班没有号源。"));
    }

    private Preview preview(long schedule, String status, List<VisitRow> visits, Instant first) {
        if (!"OPEN".equals(status)) throw conflict("仅可办理开放排班的停诊。");
        if (!clock.instant().isBefore(first)) throw conflict("排班已经开始，请联系门诊人工处理。");
        if (visits.stream().anyMatch(v -> !"BOOKED".equals(v.status()))) throw conflict("已有患者签到，请联系门诊人工处理。");
        String token = digest(schedule + ":" + first + ":" + visits.stream().map(VisitRow::id).toList());
        return new Preview(token, first, visits.stream().map(v -> new Impact(v.appointmentNo(),
                SlotQueryService.formatTime(v.startAt()) + "-" + SlotQueryService.formatTime(v.endAt()))).toList());
    }

    private Result result(InterruptionRow stopped) {
        return new Result(stopped.publicReason(), stopped.occurredAt(), stopped.affectedCount());
    }

    private void audit(long operator, VisitRow visit, String action) {
        mapper.insertAudit(UUID.randomUUID().toString(), visit.patientId(), operator, action, visit.id());
    }

    private static String digest(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
