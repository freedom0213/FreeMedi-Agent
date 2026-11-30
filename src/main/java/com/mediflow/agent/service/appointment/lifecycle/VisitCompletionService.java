package com.mediflow.agent.service.appointment.lifecycle;

import com.mediflow.agent.mapper.appointment.AppointmentLockMapper;
import com.mediflow.agent.mapper.appointment.VisitCompletionMapper;
import com.mediflow.agent.mapper.appointment.VisitCompletionMapper.VisitRow;
import com.mediflow.agent.service.appointment.query.SlotQueryService;
import com.mediflow.agent.security.account.AdminAccess.Scope;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
@Profile("mysql")
public class VisitCompletionService {
    public enum Outcome { CONFIRMED, UNCONFIRMED }
    private final VisitCompletionMapper mapper;
    private final AppointmentLockMapper locks;
    private final Clock clock;

    public VisitCompletionService(VisitCompletionMapper mapper, Clock clock, AppointmentLockMapper locks) {
        this.mapper = mapper;
        this.locks = locks;
        this.clock = clock;
    }

    @Transactional
    public void complete(String number, long operator, Scope scope) {
        var visit = visit(number, scope);
        String status = lock(visit);
        Instant now = clock.instant();
        if (!visit.scheduleDate().equals(SlotQueryService.hospitalDate(now))) {
            throw conflict("只可登记当日预约的就诊结果。");
        }
        if (!"CHECKED_IN".equals(status)) throw conflict("只有已签到的预约可以登记已就诊，请刷新核对。");
        mapper.markVisited(visit.id(), now);
        audit(visit, operator, "APPOINTMENT_VISITED", now);
    }

    @Transactional
    public void review(String number, long operator, Scope scope, Outcome outcome, String reason, Long expectedReviewId) {
        var visit = visit(number, scope);
        String status = lock(visit);
        Instant now = clock.instant();
        boolean originallyVisited = "VISITED".equals(status);
        if (!originallyVisited && !("CHECKED_IN".equals(status) && visit.scheduleDate().isBefore(SlotQueryService.hospitalDate(now)))) {
            throw conflict("就诊流程结束后才可复核结果。");
        }
        var last = mapper.lockLatestReview(visit.id()).orElse(null);
        Long currentReviewId = last == null ? null : last.id();
        if (!Objects.equals(currentReviewId, expectedReviewId)) throw conflict("复核记录已变化，请刷新后重新核对。");
        boolean confirmed = last == null ? originallyVisited : Outcome.valueOf(last.outcome()) == Outcome.CONFIRMED;
        if (confirmed == (outcome == Outcome.CONFIRMED)) throw conflict("复核结果与当前结果相同。");
        String operation = audit(visit, operator, "APPOINTMENT_VISIT_REVIEW", now);
        mapper.insertReview(visit.id(), operation, outcome.name(), reason.strip(), now);
    }

    private VisitRow visit(String number, Scope scope) {
        var visit = mapper.visit(number)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到这笔预约。"));
        scope.require(visit.departmentId());
        return visit;
    }

    private String lock(VisitRow visit) {
        locks.lockPatient(visit.patientId());
        String status = locks.lockAppointmentStatus(visit.id());
        if (status == null) throw new EmptyResultDataAccessException(1);
        return status;
    }

    private String audit(VisitRow visit, long operator, String action, Instant now) {
        String operation = UUID.randomUUID().toString();
        mapper.insertAudit(operation, visit.patientId(), operator, action, visit.id(), now);
        return operation;
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
