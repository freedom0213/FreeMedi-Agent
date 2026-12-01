package com.mediflow.agent.service.appointment.policy;

import com.mediflow.agent.mapper.appointment.HospitalRulesMapper;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

@Service
@Profile("mysql")
public class HospitalRules {
    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    public static final Rules DEFAULTS = new Rules(90, 28, LocalTime.of(23, 0), 30);

    public record Rules(int scheduleDays, int patientDays, LocalTime cancellationCutoff, int checkInLead) {
        public LocalDate patientEnd(LocalDate today) { return today.plusDays(patientDays - 1L); }

        public Instant cancelBefore(LocalDate day) {
            return day.minusDays(1).atTime(cancellationCutoff).atZone(ZONE).toInstant();
        }

        public Instant checkInFrom(Instant start) { return start.minus(checkInLead, ChronoUnit.MINUTES); }
    }

    public static void requirePatientDate(LocalDate date, LocalDate start, LocalDate end) {
        if (date != null && (date.isBefore(start) || date.isAfter(end))) {
            throw new PatientDateOutsideWindow(end);
        }
    }

    public static final class PatientDateOutsideWindow extends IllegalArgumentException {
        private PatientDateOutsideWindow(LocalDate end) {
            super("当前可查询至 " + end + "，请在范围内选择日期。");
        }
    }

    private final HospitalRulesMapper mapper;

    public HospitalRules(HospitalRulesMapper mapper) { this.mapper = mapper; }

    public Rules active() {
        var row = mapper.active().orElseThrow(() -> new EmptyResultDataAccessException(1));
        return new Rules(row.scheduleDays(), row.patientDays(), row.cancellationCutoff(), row.checkInLead());
    }

    public boolean bookingEnabled() {
        return mapper.bookingEnabled().orElseThrow(() -> new EmptyResultDataAccessException(1));
    }

    public boolean initializationRequired() {
        return mapper.initializationRequired().orElseThrow(() -> new EmptyResultDataAccessException(1));
    }

    public record PublicProfile(String name, String contact, boolean demo, boolean bookingEnabled) {}

    public PublicProfile publicProfile() {
        var row = mapper.publicProfile().orElseThrow(() -> new EmptyResultDataAccessException(1));
        return new PublicProfile(row.name(), row.contact(), row.demo(), row.bookingEnabled());
    }
}
