package com.mediflow.agent.service.admin.setup;

import com.mediflow.agent.service.admin.catalog.HospitalCatalogImport;
import com.mediflow.agent.service.appointment.policy.HospitalRules;
import com.mediflow.agent.mapper.admin.setup.AdminSetupMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.flywaydb.core.Flyway;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;

@Service
@Profile("mysql")
public class AdminSetupService {
    private final AdminSetupMapper mapper;
    private final HospitalRules rules;
    private final HospitalCatalogImport catalog;
    private final Clock clock;
    private final ObjectProvider<Flyway> flyway;

    public AdminSetupService(AdminSetupMapper mapper, HospitalRules rules, HospitalCatalogImport catalog, Clock clock,
                             ObjectProvider<Flyway> flyway) {
        this.mapper = mapper;
        this.rules = rules;
        this.catalog = catalog;
        this.clock = clock;
        this.flyway = flyway;
    }

    public record SetupProfile(String name, String contact, Instant activatedAt, Instant initializedAt) {}
    public record Checks(long departments, long doctors, long schedules) {}
    public record Setup(SetupProfile profile, HospitalRules.Rules rules, HospitalRules.Rules defaults, Checks checks,
                        String timezone, boolean required) {}
    public record Activation(String name, String contact, int scheduleDays, int patientDays,
                             LocalTime cancellationCutoff, int checkInLead) {}
    public record Initialization(String name, String contact, HospitalRules.Rules rules, HospitalRules.Rules defaults,
                                 boolean required, String schemaVersion) {}

    public Initialization initialization() {
        var stored = mapper.readProfile();
        var migration = flyway.getIfAvailable();
        var version = migration == null ? null : migration.info().current();
        return new Initialization(stored.name(), stored.contact(), rules.active(), HospitalRules.DEFAULTS,
                rules.initializationRequired(), version == null ? null : version.getVersion().getVersion());
    }

    @Transactional
    public void saveInitialization(Activation input, boolean complete) {
        validateRules(input);
        int updated = mapper.saveInitialization(input.name().strip(), input.contact().strip(), input.scheduleDays(),
                input.patientDays(), input.cancellationCutoff(), input.checkInLead(), complete ? clock.instant() : null);
        if (updated == 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "初始化状态已变化，请刷新页面。");
    }

    public Setup read() {
        var stored = mapper.readProfile();
        var profile = new SetupProfile(stored.name(), stored.contact(), stored.activatedAt(), stored.initializedAt());
        var activeRules = rules.active();
        return new Setup(profile, activeRules, HospitalRules.DEFAULTS, checks(activeRules.patientDays()),
                HospitalRules.ZONE.getId(), !rules.bookingEnabled());
    }

    @Transactional
    public Setup activate(long operatorId, Activation input) {
        requireInitialized();
        validateRules(input);
        Checks checks = checks(input.patientDays());
        if (checks.departments() == 0 || checks.doctors() == 0 || checks.schedules() == 0) {
            throw new IllegalArgumentException("请先准备启用的科室、医生和有余号的开放排班。");
        }
        mapper.activate(input.name().strip(), input.contact().strip(), input.scheduleDays(), input.patientDays(),
                input.cancellationCutoff(), input.checkInLead(), clock.instant(), operatorId);
        return read();
    }

    public HospitalCatalogImport.Preview previewImport(HospitalCatalogImport.Kind kind, String csv) {
        requireInitialized();
        return catalog.preview(kind, csv);
    }

    public int commitImport(HospitalCatalogImport.Kind kind, String csv, String token) {
        requireInitialized();
        return catalog.commit(kind, csv, token);
    }

    private void requireInitialized() {
        if (rules.initializationRequired()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "请先完成系统初始化。");
        }
    }

    private static void validateRules(Activation input) {
        if (input.patientDays() > input.scheduleDays() + 1 || input.cancellationCutoff().getSecond() != 0
                || input.cancellationCutoff().getNano() != 0) {
            throw new IllegalArgumentException("患者查号范围应在排班范围内，截止时间填写到分钟。");
        }
    }

    public Checks checks(int patientDays) {
        var now = clock.instant();
        var from = now.atZone(HospitalRules.ZONE).toLocalDate();
        var readiness = mapper.readiness(from, from.plusDays(patientDays - 1L), now);
        return new Checks(readiness.departments(), readiness.doctors(), readiness.schedules());
    }
}
