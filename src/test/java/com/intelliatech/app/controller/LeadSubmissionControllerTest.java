package com.intelliatech.app.controller;

import com.intelliatech.app.exception.ResourceNotFoundException;
import com.intelliatech.app.security.PermissionGuard;
import com.intelliatech.app.security.TenantContext;
import com.intelliatech.app.service.FileStorageService;
import com.intelliatech.app.service.LeadManagementService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import static com.intelliatech.app.controller.LeadSubmissionController.Kind.resources;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LeadSubmissionControllerTest {
    private static final String LEAD = "SELECT lead_type FROM leads WHERE id=? AND organization_id=? AND deleted=FALSE AND draft=FALSE";
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final TenantContext tenant = mock(TenantContext.class);
    private final LeadManagementService leads = mock(LeadManagementService.class);
    private final PermissionGuard permissions = mock(PermissionGuard.class);
    private final FileStorageService files = mock(FileStorageService.class);
    private final LeadSubmissionController controller = new LeadSubmissionController(jdbc, tenant, leads, permissions, files);

    @Test
    void deniesWithoutViewPermissionBeforeAccessingRecordsOrStorage() {
        assertThrows(AccessDeniedException.class, () -> controller.attachment(12L, resources, 7L, false));
        verifyNoInteractions(jdbc, files, leads);
    }

    @Test
    void rejectsWrongTenantOrLeadTypeBeforeAccessingSubmission() {
        when(permissions.can("lead", "resource_submissions", "VIEW")).thenReturn(true);
        when(tenant.requireOrganizationId()).thenReturn(3L);
        when(jdbc.queryForList(LEAD, String.class, 12L, 3L)).thenReturn(List.of(), List.of("FIXED_COST"));
        assertThrows(ResourceNotFoundException.class, () -> controller.get(12L, resources, 7L));
        assertThrows(ResourceNotFoundException.class, () -> controller.get(12L, resources, 7L));
        verifyNoInteractions(files);
    }

    @Test
    void resourceViewDoesNotRevealCtcOrAttachmentsWithoutPermissions() {
        when(permissions.can("lead", "resource_submissions", "VIEW")).thenReturn(true);
        when(tenant.requireOrganizationId()).thenReturn(3L);
        when(jdbc.queryForList(LEAD, String.class, 12L, 3L)).thenReturn(List.of("STAFFING"));
        var row = new HashMap<String,Object>(Map.of("id",7L,"current_ctc",100,"expected_ctc",200));
        when(jdbc.queryForList("SELECT * FROM lead_submissions WHERE organization_id=? AND lead_id=? AND kind=? AND deleted_at IS NULL AND id=?",
                3L, 12L, "resources", 7L)).thenReturn(List.of(row));
        assertEquals(Map.of("id",7L), controller.get(12L, resources, 7L));
        verifyNoInteractions(files);
    }
}
