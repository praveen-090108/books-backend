package com.intelliatech.app.controller;

import com.intelliatech.app.exception.ResourceNotFoundException;
import com.intelliatech.app.security.TenantContext;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class VendorContactControllerTest {
    @Test
    void contactsCannotBeListedForAVendorOutsideTheCurrentOrganization() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        TenantContext tenants = mock(TenantContext.class);
        when(tenants.requireOrganizationId()).thenReturn(42L);
        when(jdbc.queryForObject("SELECT COUNT(*) FROM vendors WHERE id=? AND organization_id=?",
                Long.class, 7L, 42L)).thenReturn(0L);
        assertThrows(ResourceNotFoundException.class, () -> new VendorContactController(jdbc, tenants).list(7L));
        verify(jdbc).queryForObject("SELECT COUNT(*) FROM vendors WHERE id=? AND organization_id=?",
                Long.class, 7L, 42L);
        verifyNoMoreInteractions(jdbc);
    }

    @Test
    void addScopesTheInsertToTheAuthenticatedOrganization() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        TenantContext tenants = mock(TenantContext.class);
        when(tenants.requireOrganizationId()).thenReturn(42L);
        var input = new VendorContactController.ContactInput("Accounts",null,null,null,null,null);
        assertThrows(ResourceNotFoundException.class, () -> new VendorContactController(jdbc, tenants).add(7L,input));
        verify(jdbc).update(startsWith("INSERT INTO vendor_contacts"), eq("Accounts"), isNull(), isNull(),
                isNull(), isNull(), isNull(), eq(7L), eq(42L));
    }
}
