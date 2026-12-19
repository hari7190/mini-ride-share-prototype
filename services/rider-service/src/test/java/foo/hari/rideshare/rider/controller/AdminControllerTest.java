package foo.hari.rideshare.rider.controller;

import foo.hari.rideshare.rider.config.SecurityConfig;
import foo.hari.rideshare.rider.dto.AdminOverview.ActivityRow;
import foo.hari.rideshare.rider.dto.AdminOverview.Counts;
import foo.hari.rideshare.rider.repository.AdminQueryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AdminController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = "jwt.secret=test-only-secret-that-is-at-least-32-bytes")
class AdminControllerTest {

    private static final UUID USER_ID = UUID.fromString("550e8400-e29b-41d4-a716-446655440001");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AdminQueryRepository queries;

    @ParameterizedTest
    @ValueSource(strings = {"/api/rider/admin/overview", "/api/rider/admin/rides/7/activity"})
    void nonAdmin_isForbiddenAndNothingIsRead(String path) throws Exception {
        when(queries.isAdmin(USER_ID)).thenReturn(false);

        mockMvc.perform(get(path).with(jwt().jwt(j -> j.subject(USER_ID.toString()))))
                .andExpect(status().isForbidden());

        verify(queries).isAdmin(USER_ID);
        verifyNoMoreInteractions(queries);
    }

    @Test
    void withoutToken_isUnauthorized() throws Exception {
        mockMvc.perform(get("/api/rider/admin/overview")).andExpect(status().isUnauthorized());
    }

    @Test
    void admin_getsTheOverview() throws Exception {
        when(queries.isAdmin(USER_ID)).thenReturn(true);
        when(queries.counts()).thenReturn(new Counts(3, 1, 0, 2, 0, 1, 5, 1));
        when(queries.activity(anyInt())).thenReturn(List.of(new ActivityRow(
                1L, OffsetDateTime.parse("2026-12-19T22:00:00Z"), "RIDE_REQUESTED", 7L, "alice", null)));

        mockMvc.perform(get("/api/rider/admin/overview").with(jwt().jwt(j -> j.subject(USER_ID.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.driversOnline").value(3))
                .andExpect(jsonPath("$.activity[0].rider").value("alice"))
                .andExpect(jsonPath("$.activity[0].occurredAt").value("2026-12-19T22:00:00Z"));
    }
}
