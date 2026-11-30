package com.mediflow.agent.controller.support;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ApiExceptionHandlerTest {
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new ErrorEndpoints())
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    void handlesBadRequestWithoutAnExceptionMessage() throws Exception {
        mvc.perform(get("/bad-request-without-message"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(jsonPath("$.error").value("请求参数无效"));
    }

    @Test
    void doesNotExposeRawBadRequestDetails() throws Exception {
        mvc.perform(get("/bad-request-with-details"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("请求参数无效"));
    }

    @Test
    void doesNotExposeRawForbiddenDetails() throws Exception {
        mvc.perform(get("/forbidden"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("无权执行此操作。"));
    }

    @Test
    void keepsExplicitResponseStatusAndReason() throws Exception {
        mvc.perform(get("/not-found"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("未找到预约。"));
    }

    @Test
    void keepsExistingConflictResponse() throws Exception {
        mvc.perform(get("/conflict"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("预约任务已更新，请刷新后再试。"));
    }

    @RestController
    static class ErrorEndpoints {
        @GetMapping("/bad-request-without-message")
        void badRequestWithoutMessage() {
            throw new IllegalArgumentException();
        }

        @GetMapping("/bad-request-with-details")
        void badRequestWithDetails() {
            throw new IllegalArgumentException("internal argument details");
        }

        @GetMapping("/forbidden")
        void forbidden() {
            throw new SecurityException("internal authorization details");
        }

        @GetMapping("/not-found")
        void notFound() {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到预约。");
        }

        @GetMapping("/conflict")
        void conflict() {
            throw new OptimisticLockingFailureException("stale version");
        }
    }
}
