package com.mediflow.agent.controller.patient.auth;

import com.mediflow.agent.security.account.AccountCredentials;
import com.mediflow.agent.security.account.PatientAccount;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@Profile("mysql")
public class PatientSessionController {
    private static final String USERNAME_PATTERN = "[A-Za-z0-9._-]{1,64}";
    private final AccountCredentials credentials;

    public PatientSessionController(AccountCredentials credentials) {
        this.credentials = credentials;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public void register(@Valid @RequestBody Registration input) {
        credentials.registerPatient(input.username(), input.displayName(), input.password());
    }

    @PostMapping("/register/availability")
    public UsernameAvailability availability(@Valid @RequestBody UsernameCheck input) {
        return new UsernameAvailability(credentials.patientUsernameAvailable(input.username()));
    }

    @GetMapping("/csrf")
    public CsrfResponse csrf(CsrfToken token, @AuthenticationPrincipal PatientAccount account) {
        return new CsrfResponse(token.getHeaderName(), token.getToken(),
                account == null ? null : Long.toString(account.getPatient().userId()));
    }

    @GetMapping("/session")
    public PatientSession session(@AuthenticationPrincipal PatientAccount account) {
        return new PatientSession(Long.toString(account.getPatient().userId()), account.getDisplayName(), account.mustChangePassword());
    }

    public record PatientSession(String patientId, String displayName, boolean mustChangePassword) { }

    public record CsrfResponse(String headerName, String token, String patientId) { }

    public record Registration(@NotBlank @Pattern(regexp = USERNAME_PATTERN) String username,
                               @NotBlank @Size(max = 100) String displayName,
                               @NotBlank @Size(max = 72) String password) { }

    public record UsernameCheck(@NotBlank @Pattern(regexp = USERNAME_PATTERN) String username) { }

    public record UsernameAvailability(boolean available) { }
}
