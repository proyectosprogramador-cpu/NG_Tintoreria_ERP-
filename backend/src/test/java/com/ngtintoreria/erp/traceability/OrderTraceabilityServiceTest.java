package com.ngtintoreria.erp.traceability;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OrderTraceabilityServiceTest {
    @Test void invalidFiltersAreRejectedBeforeReadingTheDatabase() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        OrderTraceabilityService service = new OrderTraceabilityService(jdbc);
        assertThatThrownBy(() -> service.orders(null, null, LocalDate.of(2026, 6, 2), LocalDate.of(2026, 6, 1), 0, 50))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("fecha inicial");
        assertThatThrownBy(() -> service.orders(null, null, null, null, -1, 50)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.orders(null, null, null, null, 0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.orders(null, null, null, null, 0, 101)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.orders("a".repeat(101), null, null, null, 0, 50)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(jdbc);
    }

    @Test void everyEndpointRequiresOrdersReadOrAdministrator() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(SecurityTestConfig.class)) {
            OrderTraceabilityController controller = context.getBean(OrderTraceabilityController.class);
            OrderTraceabilityService service = context.getBean(OrderTraceabilityService.class);
            when(service.clients()).thenReturn(List.of());
            SecurityContextHolder.getContext().setAuthentication(auth("QUALITY_READ"));
            assertThatThrownBy(controller::clients).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> controller.orders(null, null, null, null, 0, 50)).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> controller.detail(java.util.UUID.randomUUID(), auth("QUALITY_READ")))
                    .isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(service);
            SecurityContextHolder.getContext().setAuthentication(auth("ORDERS_READ"));
            assertThat(controller.clients()).isEmpty();
            SecurityContextHolder.getContext().setAuthentication(auth("ROLE_ADMIN"));
            assertThat(controller.clients()).isEmpty();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static UsernamePasswordAuthenticationToken auth(String permission) {
        return UsernamePasswordAuthenticationToken.authenticated("viewer", "", List.of(new SimpleGrantedAuthority(permission)));
    }

    @Configuration
    @EnableMethodSecurity
    static class SecurityTestConfig {
        @Bean OrderTraceabilityService service() { return mock(OrderTraceabilityService.class); }
        @Bean OrderTraceabilityController controller(OrderTraceabilityService service) { return new OrderTraceabilityController(service); }
    }
}
