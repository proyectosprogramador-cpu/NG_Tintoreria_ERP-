package com.ngtintoreria.erp.quality;

import com.ngtintoreria.erp.audit.AuditService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class QualitySubmissionTest {
    private final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    private final AuditService audit=mock(AuditService.class);
    private final QualityController controller=new QualityController(jdbc,audit,mock(QualityStorageService.class));
    private final UUID id=UUID.randomUUID();

    @Test void anInspectionEditedAfterSavingCannotBeFinalizedWithAStaleVersion() {
        when(jdbc.queryForList(anyString(),eq(id))).thenReturn(List.of(Map.of("status","DRAFT","version_no",4)));
        assertThatThrownBy(()->controller.submit(id,new QualityController.SubmitRequest("Listo",3),mock(Authentication.class)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("cambió después");
        verify(jdbc,never()).update(anyString(),any(Object[].class));
        verifyNoInteractions(audit);
    }

    @Test void pendingChecksStillBlockSubmissionWithACurrentVersion() {
        when(jdbc.queryForList(anyString(),eq(id))).thenReturn(List.of(Map.of("status","DRAFT","version_no",4)));
        when(jdbc.queryForObject(anyString(),eq(Integer.class),eq(id))).thenAnswer(call->
                call.getArgument(0,String.class).contains("result='PENDING'")?1:3);
        assertThatThrownBy(()->controller.submit(id,new QualityController.SubmitRequest("Listo",4),mock(Authentication.class)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Todas las pruebas");
        verify(jdbc,never()).update(anyString(),any(Object[].class));
        verifyNoInteractions(audit);
    }
}
