package com.mediflow.agent.service.admin.patient;

import com.mediflow.agent.mapper.admin.patient.AdminPatientMapper;
import com.mediflow.agent.mapper.admin.patient.AdminPatientMapper.Patient;
import com.mediflow.agent.security.account.AccountCredentials;
import com.mediflow.agent.security.account.AccountCredentials.TemporaryPassword;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
@Profile("mysql")
public class AdminPatientService {
    private final AdminPatientMapper mapper;
    private final AccountCredentials credentials;
    private final PasswordEncoder passwords;

    public AdminPatientService(AdminPatientMapper mapper, AccountCredentials credentials, PasswordEncoder passwords) {
        this.mapper = mapper;
        this.credentials = credentials;
        this.passwords = passwords;
    }

    public List<Patient> list(String query) {
        return mapper.list(query.strip());
    }

    public TemporaryPassword create(String username, String displayName) {
        var temporary = credentials.issueTemporaryPassword();
        try {
            mapper.insert(username, displayName.strip(), passwords.encode(temporary.password()), temporary.expiresAt());
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "登录账号已存在。");
        }
        return temporary;
    }

    @Transactional
    public TemporaryPassword resetPassword(long id, long operator) {
        String status = mapper.lockStatus(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "患者账号不存在。"));
        if (!"ACTIVE".equals(status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "此患者账号已停用，无法重置密码。");
        }
        return credentials.resetPassword(id, operator);
    }
}
