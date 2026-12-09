package com.ngtintoreria.erp.clientanalytics;

import com.ngtintoreria.erp.common.ApiExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionAttribute;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ClientAnalyticsServiceTest {
    @Test void rejectsInvalidFiltersBeforeAnyDatabaseRead() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ClientAnalyticsService service = new ClientAnalyticsService(jdbc);
        assertThatThrownBy(() -> service.summary(null, LocalDate.of(2026, 6, 2), LocalDate.of(2026, 6, 1),
                "PROCESS", "ORDERS", null, 0, 50, null)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("fecha inicial");
        assertThatThrownBy(() -> service.summary(null, LocalDate.MIN, null, "PROCESS", "ORDERS", null, 0, 50, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.summary(null, null, LocalDate.MAX, "PROCESS", "ORDERS", null, 0, 50, null))
                .isInstanceOf(IllegalArgumentException.class);
        for (String dimension : List.of("UNKNOWN", "process_types; drop table clients")) {
            assertThatThrownBy(() -> service.summary(null, null, null, dimension, "ORDERS", null, 0, 50, null))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("dimensión");
        }
        assertThatThrownBy(() -> service.summary(null, null, null, "PROCESS", "COST", null, 0, 50, null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("métrica");
        assertThatThrownBy(() -> service.summary(null, null, null, "PROCESS", "QUANTITY", null, 0, 50, null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("unidad");
        assertThatThrownBy(() -> service.summary(null, null, null, "PROCESS", "QUANTITY", " ", 0, 50, null))
                .isInstanceOf(IllegalArgumentException.class);
        for (String unit : List.of("USD", "kg' or 1=1 --")) {
            assertThatThrownBy(() -> service.summary(null, null, null, "PROCESS", "ORDERS", unit, 0, 50, null))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> service.summary(null, null, null, "PROCESS", "ORDERS", null, -1, 50, null))
                .isInstanceOf(IllegalArgumentException.class);
        for (int limit : List.of(0, 101)) {
            assertThatThrownBy(() -> service.summary(null, null, null, "PROCESS", "ORDERS", null, 0, limit, null))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        verifyNoInteractions(jdbc);
    }

    @Test void bothEndpointsRequireOrdersReadOrAdministrator() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(SecurityTestConfig.class)) {
            ClientAnalyticsController controller = context.getBean(ClientAnalyticsController.class);
            ClientAnalyticsService service = context.getBean(ClientAnalyticsService.class);
            when(service.clients()).thenReturn(List.of());
            for (String permission : List.of("QUALITY_READ", "CLIENTS_READ", "REPORTS_EXPORT")) {
                SecurityContextHolder.getContext().setAuthentication(auth(permission));
                assertThatThrownBy(controller::clients).isInstanceOf(AccessDeniedException.class);
                assertThatThrownBy(() -> controller.summary(null, null, null, "PROCESS", "ORDERS", null, 0, 50, auth(permission)))
                        .isInstanceOf(AccessDeniedException.class);
            }
            verifyNoInteractions(service);
            for (String permission : List.of("ORDERS_READ", "ROLE_ADMIN")) {
                Authentication authentication = auth(permission);
                SecurityContextHolder.getContext().setAuthentication(authentication);
                assertThat(controller.clients()).isEmpty();
                controller.summary(null, null, null, "PROCESS", "ORDERS", null, 0, 50, authentication);
                verify(service).summary(null, null, null, "PROCESS", "ORDERS", null, 0, 50, authentication);
            }
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test void printingRequiresExplicitExportAndTheExistingRolePolicy() {
        assertThat(ClientAnalyticsService.canPrint(null)).isFalse();
        assertThat(ClientAnalyticsService.canPrint(auth("ORDERS_READ"))).isFalse();
        assertThat(ClientAnalyticsService.canPrint(auth("ROLE_ADMIN"))).isFalse();
        assertThat(ClientAnalyticsService.canPrint(auth("ORDERS_READ", "REPORTS_EXPORT"))).isTrue();
        assertThat(ClientAnalyticsService.canPrint(auth("ROLE_ADMIN", "REPORTS_EXPORT"))).isTrue();
        assertThat(ClientAnalyticsService.canPrint(auth("ROLE_PRODUCTION", "ORDERS_READ", "REPORTS_EXPORT"))).isFalse();
        assertThat(ClientAnalyticsService.canPrint(auth("ROLE_PRODUCTION", "ROLE_SALES", "ORDERS_READ", "REPORTS_EXPORT"))).isTrue();
    }

    @Test void httpBindingAndValidationReturnBadRequestWithoutReadingTheDatabase() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        MockMvc mvc = mvc(new ClientAnalyticsService(jdbc));
        for (String query : List.of("clientId=invalid", "from=2026-99-01", "from=2026-06-02&to=2026-06-01",
                "offset=-1", "offset=2147483648", "limit=0", "limit=101", "dimension=COST", "metric=COST",
                "metric=QUANTITY", "unit=USD")) {
            mvc.perform(get("/api/client-analytics/summary?" + query)).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(jdbc);
    }

    @Test void httpDefaultsMatchTheContractAndMissingClientReturnsNotFound() throws Exception {
        ClientAnalyticsService service = mock(ClientAnalyticsService.class);
        MockMvc mvc = mvc(service);
        mvc.perform(get("/api/client-analytics/summary")).andExpect(status().isOk());
        verify(service).summary(null, null, null, "PROCESS", "ORDERS", null, 0, 50, null);
        UUID absent = UUID.randomUUID();
        when(service.summary(absent, null, null, "PROCESS", "ORDERS", null, 0, 50, null))
                .thenThrow(new NoSuchElementException("Cliente sin pedidos"));
        mvc.perform(get("/api/client-analytics/summary").param("clientId", absent.toString())).andExpect(status().isNotFound());
    }

    @Test void allReadsShareAReadOnlyRepeatableReadTransaction() throws Exception {
        AnnotationTransactionAttributeSource source = new AnnotationTransactionAttributeSource();
        for (var method : List.of(ClientAnalyticsService.class.getMethod("clients"),
                ClientAnalyticsService.class.getMethod("summary", UUID.class, LocalDate.class, LocalDate.class,
                        String.class, String.class, String.class, int.class, int.class, Authentication.class))) {
            TransactionAttribute attribute = source.getTransactionAttribute(method, ClientAnalyticsService.class);
            assertThat(attribute).isNotNull();
            assertThat(attribute.isReadOnly()).isTrue();
            assertThat(attribute.getIsolationLevel()).isEqualTo(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        }
    }

    private static MockMvc mvc(ClientAnalyticsService service) {
        return MockMvcBuilders.standaloneSetup(new ClientAnalyticsController(service))
                .setControllerAdvice(new ApiExceptionHandler()).build();
    }
    private static Authentication auth(String... permissions) {
        return UsernamePasswordAuthenticationToken.authenticated("viewer", "", Arrays.stream(permissions).map(SimpleGrantedAuthority::new).toList());
    }

    @Configuration
    @EnableMethodSecurity
    static class SecurityTestConfig {
        @Bean ClientAnalyticsService service() { return mock(ClientAnalyticsService.class); }
        @Bean ClientAnalyticsController controller(ClientAnalyticsService service) { return new ClientAnalyticsController(service); }
    }
}
