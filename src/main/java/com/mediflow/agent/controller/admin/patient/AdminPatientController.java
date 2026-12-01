package com.mediflow.agent.controller.admin.patient;

import com.mediflow.agent.mapper.admin.patient.AdminPatientMapper.Patient;
import com.mediflow.agent.security.account.AccountCredentials.TemporaryPassword;
import com.mediflow.agent.security.config.AdminSecurityConfiguration.AdminAccount;
import com.mediflow.agent.service.admin.patient.AdminPatientService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@Profile("mysql")
@RequestMapping("/api/v1/admin/patients")
public class AdminPatientController {
    private final AdminPatientService patients;

    public AdminPatientController(AdminPatientService patients) {
        this.patients = patients;
    }

    public record NewPatient(@NotBlank @Pattern(regexp = "[A-Za-z0-9._-]{1,64}") String username,
                             @NotBlank @Size(max = 100) String displayName) {}

    @GetMapping
    public List<Patient> list(@RequestParam(defaultValue = "") @Size(max = 100) String q) {
        return patients.list(q);
    }

    @PostMapping
    public ResponseEntity<TemporaryPassword> create(@Valid @RequestBody NewPatient input) {
        var result = patients.create(input.username(), input.displayName());
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(result);
    }

    @PostMapping("/{id}/password-reset")
    public ResponseEntity<TemporaryPassword> resetPassword(@AuthenticationPrincipal AdminAccount operator,
                                                          @PathVariable long id) {
        var result = patients.resetPassword(id, operator.accountId());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }
}
