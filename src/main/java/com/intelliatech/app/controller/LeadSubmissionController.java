package com.intelliatech.app.controller;

import com.intelliatech.app.exception.ResourceConflictException;
import com.intelliatech.app.exception.ResourceNotFoundException;
import com.intelliatech.app.security.PermissionGuard;
import com.intelliatech.app.security.TenantContext;
import com.intelliatech.app.service.FileStorageService;
import com.intelliatech.app.service.LeadManagementService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/leads/{leadId}")
@RequiredArgsConstructor
public class LeadSubmissionController {
    private static final String SCOPE = "organization_id=? AND lead_id=? AND kind=? AND deleted_at IS NULL";
    private final JdbcTemplate jdbc;
    private final TenantContext tenants;
    private final LeadManagementService leads;
    private final PermissionGuard permissions;
    private final FileStorageService storage;

    public record Input(@NotBlank @Size(max=180) String personName, @NotBlank @Email @Size(max=254) String email,
            @Size(max=40) String mobile, @Size(max=180) String location, @PositiveOrZero @Digits(integer=17,fraction=2) BigDecimal currentCtc,
            @Positive @Digits(integer=17,fraction=2) BigDecimal expectedCtc, String currencyCode, String profileType,
            Long vendorId, @NotNull LocalDate submissionDate, @Size(max=180) String title, @Size(max=4000) String remarks) {}

    public enum Kind {
        resources("STAFFING"), proposals("FIXED_COST");
        final String leadType;
        Kind(String leadType) { this.leadType = leadType; }
    }

    private long org() { return tenants.requireOrganizationId(); }
    private String actor() { return SecurityContextHolder.getContext().getAuthentication().getName(); }
    private boolean can(Kind kind, String action) {
        return permissions.can("lead", kind == Kind.resources ? "resource_submissions" : "proposal_submissions", action);
    }

    private void access(long leadId, Kind kind, String action, boolean lock) {
        if (!can(kind,"VIEW") || !can(kind,action)) throw new AccessDeniedException("Submission permission required.");
        leads.assertLeadAccess(leadId);
        var rows = jdbc.queryForList("SELECT lead_type FROM leads WHERE id=? AND organization_id=? AND deleted=FALSE AND draft=FALSE" +
                (lock ? " FOR UPDATE" : ""), String.class, leadId, org());
        if (rows.isEmpty() || !kind.leadType.equalsIgnoreCase(rows.getFirst()))
            throw new ResourceNotFoundException("Submissions are not available for this lead.");
    }

    private Map<String,Object> row(long leadId, Kind kind, long id) {
        var rows = jdbc.queryForList("SELECT * FROM lead_submissions WHERE " + SCOPE + " AND id=?", org(), leadId, kind.name(), id);
        if (rows.isEmpty()) throw new ResourceNotFoundException("Submission not found.");
        return rows.getFirst();
    }

    private Map<String,Object> present(Map<String,Object> row, Kind kind) {
        if (kind == Kind.resources && !can(kind,"VIEW_CTC")) {
            row.remove("current_ctc"); row.remove("expected_ctc");
        }
        if (can(kind,"DOWNLOAD")) {
            var files = jdbc.queryForList("SELECT file_name,file_size FROM lead_submission_files WHERE submission_id=? ORDER BY id DESC LIMIT 1", row.get("id"));
            if (!files.isEmpty()) row.putAll(files.getFirst());
        }
        return row;
    }

    @GetMapping("/{kind:resources|proposals}")
    @Transactional(readOnly=true)
    public Map<String,Object> list(@PathVariable long leadId, @PathVariable Kind kind,
            @RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="20") int size,
            @RequestParam(defaultValue="") String search, @RequestParam(defaultValue="") String profileType,
            @RequestParam(required=false) Long vendorId,
            @RequestParam(required=false) @org.springframework.format.annotation.DateTimeFormat(iso=org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required=false) @org.springframework.format.annotation.DateTimeFormat(iso=org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate to) {
        access(leadId,kind,"VIEW",false);
        int limit=Math.max(1,Math.min(size,100)), offset=Math.max(0,Math.min(page,1000000))*limit;
        var where=new StringBuilder(SCOPE);
        var args=new ArrayList<Object>(List.of(org(),leadId,kind.name()));
        if (!search.isBlank()) {
            where.append(" AND (LOWER(person_name) LIKE ? OR LOWER(email) LIKE ? OR mobile LIKE ?)");
            String q="%"+search.trim().toLowerCase(Locale.ROOT)+"%";
            args.addAll(List.of(q,q,q));
        }
        if (!profileType.isBlank()) { where.append(" AND profile_type=?"); args.add(profileType); }
        if (vendorId!=null) { where.append(" AND vendor_id=?"); args.add(vendorId); }
        if (from!=null) { where.append(" AND submission_date>=?"); args.add(from); }
        if (to!=null) { where.append(" AND submission_date<=?"); args.add(to); }
        Long total=jdbc.queryForObject("SELECT COUNT(*) FROM lead_submissions WHERE "+where,Long.class,args.toArray());
        args.add(limit); args.add(offset);
        var rows=jdbc.queryForList("SELECT * FROM lead_submissions WHERE "+where+" ORDER BY "+
                (kind==Kind.proposals ? "version_number DESC" : "submission_date DESC,id DESC")+" LIMIT ? OFFSET ?",args.toArray());
        return Map.of("content",rows.stream().map(r->present(r,kind)).toList(),"totalElements",total);
    }

    @GetMapping("/{kind:resources|proposals}/{id}")
    public Map<String,Object> get(@PathVariable long leadId,@PathVariable Kind kind,@PathVariable long id) {
        access(leadId,kind,"VIEW",false);
        var details=present(row(leadId,kind,id),kind);
        String historyTable=kind==Kind.resources?"lead_resource_status_history":"lead_proposal_status_history";
        details.put("statusHistory",jdbc.queryForList(
                "SELECT id,previous_status,status,remarks,changed_by,changed_at FROM "+historyTable+" WHERE submission_id=? ORDER BY id DESC",id));
        return details;
    }

    public enum ResourceStatus { PROFILE_SUBMITTED, INTERVIEW, SELECTED, REJECTED }
    public record StatusChange(@NotNull ResourceStatus status,@NotBlank @Size(max=4000) String remarks) {}
    public enum ProposalStatus { SUBMITTED, WON, REJECTED }
    public record ProposalStatusChange(@NotNull ProposalStatus status,@NotBlank @Size(max=4000) String remarks) {}

    @PatchMapping("/proposals/{id}/status")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void updateProposalStatus(@PathVariable long leadId,@PathVariable long id,@Valid @RequestBody ProposalStatusChange input) {
        access(leadId,Kind.proposals,"EDIT",true);
        var proposal=row(leadId,Kind.proposals,id);
        String previous=Objects.toString(proposal.get("proposal_status"),ProposalStatus.SUBMITTED.name());
        String next=input.status().name();
        boolean changed=!previous.equals(next);
        if (changed) jdbc.update("UPDATE lead_submissions SET proposal_status=? WHERE "+SCOPE+" AND id=?",next,org(),leadId,Kind.proposals.name(),id);
        jdbc.update("INSERT INTO lead_proposal_status_history(submission_id,previous_status,status,remarks,changed_by) VALUES (?,?,?,?,?)",
                id,previous,next,input.remarks().strip(),actor());
        activity(leadId,id,changed?"Proposal status changed: "+next:"Proposal remark added");
        audit(id,Kind.proposals,changed?"STATUS_CHANGE":"ADD_REMARK");
    }

    @PatchMapping("/resources/{id}/status")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void changeResourceStatus(@PathVariable long leadId,@PathVariable long id,@Valid @RequestBody StatusChange input) {
        access(leadId,Kind.resources,"EDIT",true);
        var submission=row(leadId,Kind.resources,id);
        String previous=Objects.toString(submission.get("resource_status"),ResourceStatus.PROFILE_SUBMITTED.name());
        String next=input.status().name();
        if (previous.equals(next)) throw new IllegalArgumentException("Select a different status.");
        jdbc.update("UPDATE lead_submissions SET resource_status=? WHERE "+SCOPE+" AND id=?",next,org(),leadId,Kind.resources.name(),id);
        jdbc.update("INSERT INTO lead_resource_status_history(submission_id,previous_status,status,remarks,changed_by) VALUES (?,?,?,?,?)",
                id,previous,next,input.remarks().strip(),actor());
        activity(leadId,id,"Resource status changed: "+switch(input.status()) {
            case PROFILE_SUBMITTED -> "Profile Submitted";
            case INTERVIEW -> "Interview";
            case SELECTED -> "Selected";
            case REJECTED -> "Rejected";
        });
        audit(id,Kind.resources,"STATUS_CHANGE");
    }

    @GetMapping("/submission-summary")
    public Map<String,Object> summary(@PathVariable long leadId) {
        leads.assertLeadAccess(leadId);
        var lead=jdbc.queryForList("SELECT lead_type FROM leads WHERE id=? AND organization_id=? AND deleted=FALSE AND draft=FALSE",
                String.class,leadId,org());
        if (lead.isEmpty()) return Map.of();
        Kind kind=Arrays.stream(Kind.values()).filter(k->k.leadType.equalsIgnoreCase(lead.getFirst())).findFirst().orElse(null);
        if (kind==null || !can(kind,"VIEW")) return Map.of();
        var counts = jdbc.queryForMap("SELECT COUNT(*) total, COALESCE(SUM(profile_type='MARKET'),0) market, COALESCE(SUM(profile_type='VENDOR'),0) vendor, MAX(version_number) latestVersion, MAX(submission_date) lastSubmissionDate FROM lead_submissions WHERE "+SCOPE,
                org(),leadId,kind.name());
        counts.put("kind",kind.name());
        return counts;
    }

    @GetMapping("/{kind:resources|proposals}/options")
    public Map<String,Object> options(@PathVariable long leadId,@PathVariable Kind kind) {
        access(leadId,kind,"VIEW",false);
        if (kind==Kind.proposals) return Map.of();
        return Map.of("vendors",jdbc.queryForList("SELECT id,vendor_name name FROM vendors WHERE organization_id=? AND status='ACTIVE' ORDER BY vendor_name,id",org()),
                "currencies",jdbc.queryForList("SELECT code,name FROM currency_master WHERE active=TRUE ORDER BY display_order,code"),
                "baseCurrency",jdbc.query("SELECT base_currency FROM organization_settings WHERE organization_id=?",r->r.next()?r.getString(1):"INR",org()));
    }

    @PostMapping(path="/{kind:resources|proposals}", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> create(@PathVariable long leadId,@PathVariable Kind kind,
            @Valid @RequestPart("submission") Input input,@RequestPart(value="file",required=false) MultipartFile file) {
        return save(leadId,kind,null,input,file);
    }

    @PutMapping(path="/{kind:resources|proposals}/{id}", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> update(@PathVariable long leadId,@PathVariable Kind kind,@PathVariable long id,
            @Valid @RequestPart("submission") Input input,@RequestPart(value="file",required=false) MultipartFile file) {
        return save(leadId,kind,id,input,file);
    }

    private Map<String,Object> save(long leadId,Kind kind,Long id,Input input,MultipartFile file) {
        access(leadId,kind,id==null?"CREATE":"EDIT",true);
        var old=id==null?null:row(leadId,kind,id);
        if (input.submissionDate().isAfter(LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"))))
            throw new IllegalArgumentException("Submission date cannot be in the future.");
        String email=input.email().strip().toLowerCase(Locale.ROOT);
        String mobile=null, profile=null, currency=null;
        Long vendor=null;
        BigDecimal current=null, expected=null;
        if (kind==Kind.resources) {
            mobile=input.mobile()==null?"":input.mobile().strip().replaceAll("[ .()-]","");
            if (!mobile.matches("\\+[1-9][0-9]{6,14}")) throw new IllegalArgumentException("Enter a mobile number with its international country code.");
            if (input.location()==null || input.location().isBlank()) throw new IllegalArgumentException("Candidate location is required.");
            profile=input.profileType();
            if (!"MARKET".equals(profile) && !"VENDOR".equals(profile)) throw new IllegalArgumentException("Select a profile type.");
            if ("VENDOR".equals(profile)) {
                vendor=input.vendorId();
                if (vendor==null || jdbc.queryForObject("SELECT COUNT(*) FROM vendors WHERE id=? AND organization_id=? AND status='ACTIVE'",Long.class,vendor,org())==0)
                    throw new IllegalArgumentException("Select an active vendor from your organization.");
            }
            currency=input.currencyCode();
            current=input.currentCtc(); expected=input.expectedCtc();
            if (old!=null && !can(kind,"VIEW_CTC")) {
                currency=(String)old.get("currency_code"); current=(BigDecimal)old.get("current_ctc"); expected=(BigDecimal)old.get("expected_ctc");
            }
            if (expected==null || currency==null || jdbc.queryForObject("SELECT COUNT(*) FROM currency_master WHERE code=? AND active=TRUE",Long.class,currency)==0)
                throw new IllegalArgumentException("Expected CTC and an active currency are required.");
            if (jdbc.queryForObject("SELECT COUNT(*) FROM lead_submissions WHERE "+SCOPE+" AND (email=? OR mobile=?) AND id<>?",
                    Long.class,org(),leadId,kind.name(),email,mobile,id==null?0L:id)>0)
                throw new ResourceConflictException("This candidate has already been submitted against this lead. Please review or update the existing submission.");
        }
        var attachment=file==null?null:storage.uploadLeadSubmission(file,org(),leadId,kind==Kind.proposals);
        if (id==null) {
            Integer version=kind==Kind.proposals?jdbc.queryForObject("SELECT COALESCE(MAX(version_number),0)+1 FROM lead_submissions WHERE organization_id=? AND lead_id=? AND kind='proposals'",Integer.class,org(),leadId):null;
            jdbc.update("INSERT INTO lead_submissions(organization_id,lead_id,kind,version_number,person_name,email,mobile,location,current_ctc,expected_ctc,currency_code,profile_type,vendor_id,submission_date,title,remarks,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                    org(),leadId,kind.name(),version,input.personName().strip(),email,mobile,input.location(),current,expected,currency,profile,vendor,input.submissionDate(),input.title(),input.remarks(),actor());
            id=jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        } else {
            jdbc.update("UPDATE lead_submissions SET person_name=?,email=?,mobile=?,location=?,current_ctc=?,expected_ctc=?,currency_code=?,profile_type=?,vendor_id=?,submission_date=?,title=?,remarks=?,updated_by=?,updated_at=CURRENT_TIMESTAMP(6) WHERE "+SCOPE+" AND id=?",
                    input.personName().strip(),email,mobile,input.location(),current,expected,currency,profile,vendor,input.submissionDate(),input.title(),input.remarks(),actor(),org(),leadId,kind.name(),id);
        }
        if (attachment!=null) jdbc.update("INSERT INTO lead_submission_files(submission_id,storage_key,file_name,file_size,created_by) VALUES (?,?,?,?,?)",
                id,attachment.key(),attachment.fileName(),attachment.size(),actor());
        var saved=row(leadId,kind,id);
        String event=kind==Kind.resources?(old==null?"Resource submitted":"Resource details updated"):
                ("Proposal version "+saved.get("version_number")+
                        (old!=null?" updated":((Number)saved.get("version_number")).intValue()>1?" resubmitted":" submitted"));
        activity(leadId,id,event);
        audit(id,kind,old==null?"CREATE":"UPDATE");
        return present(saved,kind);
    }

    @DeleteMapping("/{kind:resources|proposals}/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void delete(@PathVariable long leadId,@PathVariable Kind kind,@PathVariable long id) {
        access(leadId,kind,"DELETE",true);
        row(leadId,kind,id);
        jdbc.update("UPDATE lead_submissions SET deleted_at=CURRENT_TIMESTAMP(6),deleted_by=? WHERE "+SCOPE+" AND id=?",actor(),org(),leadId,kind.name(),id);
        activity(leadId,id,kind==Kind.resources?"Resource deleted":"Proposal deleted");
        audit(id,kind,"DELETE");
    }

    private void activity(long leadId,long id,String title) {
        jdbc.update("INSERT INTO lead_activities (organization_id,entity_type,entity_id,activity_type,title,description,created_by) VALUES (?,'LEAD',?,'SUBMISSION',?,?,?)",
                org(),leadId,title,"Submission #"+id,actor());
    }

    private void audit(long id, Kind kind, String action) {
        jdbc.update("INSERT INTO lead_audit_log(organization_id,entity_type,entity_id,action,new_values_json,performed_by) VALUES (?,?,?,?,JSON_OBJECT(),?)",
                org(),kind==Kind.resources?"RESOURCE_SUBMISSION":"PROPOSAL_SUBMISSION",id,action,actor());
    }

    @GetMapping("/{kind:resources|proposals}/{id}/attachment")
    public ResponseEntity<byte[]> attachment(@PathVariable long leadId,@PathVariable Kind kind,@PathVariable long id,
            @RequestParam(defaultValue="false") boolean preview) {
        access(leadId,kind,"DOWNLOAD",false);
        row(leadId,kind,id);
        var files=jdbc.queryForList("SELECT storage_key,file_name FROM lead_submission_files WHERE submission_id=? ORDER BY id DESC LIMIT 1",id);
        if (files.isEmpty()) throw new ResourceNotFoundException("Attachment not found.");
        var file=storage.downloadLeadSubmission((String)files.getFirst().get("storage_key"),org(),leadId);
        boolean pdf=preview && MediaType.APPLICATION_PDF_VALUE.equals(file.contentType());
        var disposition=(pdf?ContentDisposition.inline():ContentDisposition.attachment())
                .filename((String)files.getFirst().get("file_name"),StandardCharsets.UTF_8).build();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION,disposition.toString()).header("X-Content-Type-Options","nosniff")
                .contentType(pdf?MediaType.APPLICATION_PDF:MediaType.APPLICATION_OCTET_STREAM).body(file.content());
    }
}
