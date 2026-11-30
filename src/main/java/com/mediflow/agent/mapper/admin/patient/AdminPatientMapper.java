package com.mediflow.agent.mapper.admin.patient;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Mapper
public interface AdminPatientMapper {
    @Select("""
            SELECT id, username, display_name, status, temporary_password_expires_at
            FROM sys_user
            WHERE role = 'PATIENT'
              AND (LOCATE(#{query}, username) > 0 OR LOCATE(#{query}, display_name) > 0)
            ORDER BY id DESC LIMIT 50
            """)
    List<Patient> list(@Param("query") String query);

    @Insert("""
            INSERT INTO sys_user(username, password_hash, display_name, role, status, temporary_password_expires_at)
            VALUES (#{username}, #{passwordHash}, #{displayName}, 'PATIENT', 'ACTIVE', #{expiresAt})
            """)
    void insert(@Param("username") String username, @Param("displayName") String displayName,
                @Param("passwordHash") String passwordHash, @Param("expiresAt") Instant expiresAt);

    @Select("SELECT status FROM sys_user WHERE id = #{id} AND role = 'PATIENT' FOR UPDATE")
    Optional<String> lockStatus(@Param("id") long id);

    record Patient(long id, String username, String displayName, String status, Instant temporaryPasswordExpiresAt) {}
}
