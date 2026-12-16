package com.intelliatech.app.controller;

import com.intelliatech.app.exception.ResourceNotFoundException;
import com.intelliatech.app.security.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/vendors/{vendorId}/contacts")
@RequiredArgsConstructor
public class VendorContactController {
    private final JdbcTemplate jdbc;
    private final TenantContext tenants;

    public record ContactInput(@NotBlank @Size(max=150) String name, @Email @Size(max=254) String email,
            @Size(max=40) String mobile, @Size(max=150) String designation,
            @Size(max=150) String department, @Size(max=150) String city) {}

    public record Contact(long id, String name, String email, String mobile, String designation, String department, String city) {}

    @GetMapping
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('PURCHASE_VENDORS_VIEW')")
    public List<Contact> list(@PathVariable long vendorId) {
        long organizationId = tenants.requireOrganizationId();
        if (jdbc.queryForObject("SELECT COUNT(*) FROM vendors WHERE id=? AND organization_id=?",
                Long.class, vendorId, organizationId) == 0) throw new ResourceNotFoundException("Vendor not found.");
        return jdbc.query("""
                SELECT c.id,c.name,c.email,c.mobile,c.designation,c.department,c.city
                FROM vendor_contacts c JOIN vendors v ON v.id=c.vendor_id
                WHERE v.id=? AND v.organization_id=? ORDER BY c.id
                """, (row,index) -> new Contact(row.getLong("id"), row.getString("name"), row.getString("email"),
                row.getString("mobile"), row.getString("designation"), row.getString("department"), row.getString("city")),
                vendorId,organizationId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('PURCHASE_VENDORS_EDIT')")
    public void add(@PathVariable long vendorId, @Valid @RequestBody ContactInput input) {
        int inserted = jdbc.update("""
                INSERT INTO vendor_contacts(vendor_id,name,email,mobile,designation,department,city)
                SELECT id,?,?,?,?,?,? FROM vendors WHERE id=? AND organization_id=?
                """, input.name().strip(), clean(input.email()), clean(input.mobile()), clean(input.designation()),
                clean(input.department()), clean(input.city()), vendorId, tenants.requireOrganizationId());
        if (inserted == 0) throw new ResourceNotFoundException("Vendor not found.");
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
