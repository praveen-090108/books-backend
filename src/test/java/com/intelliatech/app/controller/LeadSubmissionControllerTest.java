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
        assertEquals(Map.of("id",7L,"statusHistory",List.of()), controller.get(12L, resources, 7L));
        verifyNoInteractions(files);
    }

    @Test
    void changingResourceStatusRequiresEditPermission() {
        when(permissions.can("lead", "resource_submissions", "VIEW")).thenReturn(true);
        var change = new LeadSubmissionController.StatusChange(LeadSubmissionController.ResourceStatus.INTERVIEW, "Interview scheduled");
        assertThrows(AccessDeniedException.class, () -> controller.changeResourceStatus(12L,7L,change));
        verifyNoInteractions(jdbc, files, leads);
    }

    @Test
    void proposalAcceptsMultipleRemarksWithoutChangingStatus() {
        when(permissions.can("lead","proposal_submissions","VIEW")).thenReturn(true);
        when(permissions.can("lead","proposal_submissions","EDIT")).thenReturn(true);
        when(tenant.requireOrganizationId()).thenReturn(3L);
        when(jdbc.queryForList(LEAD+" FOR UPDATE",String.class,12L,3L)).thenReturn(List.of("FIXED_COST"));
        when(jdbc.queryForList("SELECT * FROM lead_submissions WHERE organization_id=? AND lead_id=? AND kind=? AND deleted_at IS NULL AND id=?",
                3L,12L,"proposals",7L)).thenReturn(List.of(Map.of("id",7L)));
        var context=org.springframework.security.core.context.SecurityContextHolder.getContext();
        context.setAuthentication(new org.springframework.security.authentication.TestingAuthenticationToken("tester",null));
        try {
            for (String note : List.of("Client requested a call", "Call completed")) {
                controller.updateProposalStatus(12L,7L,new LeadSubmissionController.ProposalStatusChange(
                        LeadSubmissionController.ProposalStatus.SUBMITTED,note));
                verify(jdbc).update("INSERT INTO lead_proposal_status_history(submission_id,previous_status,status,remarks,changed_by) VALUES (?,?,?,?,?)",
                        7L,"SUBMITTED","SUBMITTED",note,"tester");
            }
            verify(jdbc,never()).update(startsWith("UPDATE lead_submissions"),any(Object[].class));
            controller.updateProposalStatus(12L,7L,new LeadSubmissionController.ProposalStatusChange(
                    LeadSubmissionController.ProposalStatus.WON,"Client approved"));
            verify(jdbc).update("UPDATE lead_submissions SET proposal_status=? WHERE organization_id=? AND lead_id=? AND kind=? AND deleted_at IS NULL AND id=?",
                    "WON",3L,12L,"proposals",7L);
            verify(jdbc).update("INSERT INTO lead_proposal_status_history(submission_id,previous_status,status,remarks,changed_by) VALUES (?,?,?,?,?)",
                    7L,"SUBMITTED","WON","Client approved","tester");
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    @Test
    void staffingStatusUpdateRecordsPreviousStatusAndRemark() {
        when(permissions.can("lead","resource_submissions","VIEW")).thenReturn(true);
        when(permissions.can("lead","resource_submissions","EDIT")).thenReturn(true);
        when(tenant.requireOrganizationId()).thenReturn(3L);
        when(jdbc.queryForList(LEAD+" FOR UPDATE",String.class,12L,3L)).thenReturn(List.of("STAFFING"));
        when(jdbc.queryForList("SELECT * FROM lead_submissions WHERE organization_id=? AND lead_id=? AND kind=? AND deleted_at IS NULL AND id=?",
                3L,12L,"resources",7L)).thenReturn(List.of(Map.of("id",7L)));
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.authentication.TestingAuthenticationToken("tester",null));
        try {
            controller.changeResourceStatus(12L,7L,new LeadSubmissionController.StatusChange(
                    LeadSubmissionController.ResourceStatus.INTERVIEW,"Interview booked"));
            verify(jdbc).update("UPDATE lead_submissions SET resource_status=? WHERE organization_id=? AND lead_id=? AND kind=? AND deleted_at IS NULL AND id=?",
                    "INTERVIEW",3L,12L,"resources",7L);
            verify(jdbc).update("INSERT INTO lead_resource_status_history(submission_id,previous_status,status,remarks,changed_by) VALUES (?,?,?,?,?)",
                    7L,"PROFILE_SUBMITTED","INTERVIEW","Interview booked","tester");
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }
}
