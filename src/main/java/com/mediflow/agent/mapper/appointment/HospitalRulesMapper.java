package com.mediflow.agent.mapper.appointment;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Select;

import java.time.LocalTime;
import java.util.Optional;

@Mapper
public interface HospitalRulesMapper {
    @Select("SELECT schedule_days, patient_days, cancellation_cutoff, check_in_lead FROM hospital_settings WHERE id=1")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Optional<RulesRow> active();

    @Select("SELECT NOT initial_setup_required OR activated_at IS NOT NULL FROM hospital_settings WHERE id=1")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Optional<Boolean> bookingEnabled();

    @Select("SELECT initial_setup_required AND initialized_at IS NULL FROM hospital_settings WHERE id=1")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Optional<Boolean> initializationRequired();

    @Select("""
            SELECT hospital_name AS name, contact, NOT initial_setup_required AS demo,
                   NOT initial_setup_required OR activated_at IS NOT NULL AS booking_enabled
            FROM hospital_settings WHERE id=1
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Optional<ProfileRow> publicProfile();

    record RulesRow(int scheduleDays, int patientDays, LocalTime cancellationCutoff, int checkInLead) {}
    record ProfileRow(String name, String contact, boolean demo, boolean bookingEnabled) {}
}
