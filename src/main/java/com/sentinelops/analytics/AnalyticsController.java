package com.sentinelops.analytics;

import com.sentinelops.analytics.SlaDtos.*;
import com.sentinelops.common.ApiException;
import com.sentinelops.security.OrganizationPermissions;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

@RestController @Validated @RequestMapping("/api/v1")
public class AnalyticsController {
    private final AnalyticsService analytics;private final SlaPolicyService policies;private final SlaEvaluationService slas;private final OrganizationPermissions permissions;private final double riskRatio;
    public AnalyticsController(AnalyticsService analytics,SlaPolicyService policies,SlaEvaluationService slas,OrganizationPermissions permissions,@Value("${sentinelops.sla.at-risk-ratio:0.8}") double riskRatio){this.analytics=analytics;this.policies=policies;this.slas=slas;this.permissions=permissions;this.riskRatio=riskRatio;}
    private Range range(Instant from,Instant to){Instant end=to==null?Instant.now():to;Instant start=from==null?end.minus(Duration.ofDays(30)):from;if(!start.isBefore(end))throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_DATE_RANGE","from must be before to");if(Duration.between(start,end).compareTo(Duration.ofDays(366))>0)throw new ApiException(HttpStatus.BAD_REQUEST,"DATE_RANGE_TOO_LARGE","Analytics date range cannot exceed 366 days");return new Range(start,end);}
    @GetMapping("/analytics/overview") @PreAuthorize("@organizationPermissions.isMember(authentication)") public Map<String,Object> overview(Authentication a,@RequestParam(required=false) Instant from,@RequestParam(required=false) Instant to){Range x=range(from,to);return Map.of("overview",analytics.overview(permissions.organizationId(a),x.from,x.to),"timezone","UTC","atRiskThreshold",riskRatio);}
    @GetMapping("/analytics/incidents/trends") @PreAuthorize("@organizationPermissions.isMember(authentication)") public List<AnalyticsService.Bucket> trends(Authentication a,@RequestParam(required=false) Instant from,@RequestParam(required=false) Instant to){Range x=range(from,to);return analytics.trends(permissions.organizationId(a),x.from,x.to);}
    @GetMapping("/analytics/incidents/distribution") @PreAuthorize("@organizationPermissions.isMember(authentication)") public List<AnalyticsService.Distribution> distribution(Authentication a,@RequestParam(defaultValue="severity") String dimension,@RequestParam(required=false) Instant from,@RequestParam(required=false) Instant to){Range x=range(from,to);try{return analytics.distribution(permissions.organizationId(a),x.from,x.to,dimension);}catch(IllegalArgumentException e){throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_DISTRIBUTION","Unsupported distribution dimension");}}
    @GetMapping("/analytics/services") @PreAuthorize("@organizationPermissions.isMember(authentication)") public List<AnalyticsService.ServiceMetric> services(Authentication a,@RequestParam(required=false) Instant from,@RequestParam(required=false) Instant to){Range x=range(from,to);return analytics.services(permissions.organizationId(a),x.from,x.to);}
    @GetMapping("/analytics/escalations") @PreAuthorize("@organizationPermissions.isMember(authentication)") public AnalyticsService.EscalationMetric escalations(Authentication a,@RequestParam(required=false) Instant from,@RequestParam(required=false) Instant to){Range x=range(from,to);return analytics.escalations(permissions.organizationId(a),x.from,x.to);}
    @GetMapping("/analytics/sla") @PreAuthorize("@organizationPermissions.isMember(authentication)") public AnalyticsService.SlaMetric sla(Authentication a,@RequestParam(required=false) Instant from,@RequestParam(required=false) Instant to){Range x=range(from,to);return analytics.sla(permissions.organizationId(a),x.from,x.to);}
    @GetMapping("/sla-policies") @PreAuthorize("@organizationPermissions.isMember(authentication)") public List<PolicyView> list(Authentication a){return policies.list(permissions.organizationId(a));}
    @PostMapping("/sla-policies") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)") public ResponseEntity<PolicyView> create(Authentication a,@Valid @RequestBody PolicyRequest body){return ResponseEntity.status(HttpStatus.CREATED).body(policies.create(permissions.organizationId(a),permissions.userId(a),body));}
    @GetMapping("/sla-policies/{id}") @PreAuthorize("@organizationPermissions.isMember(authentication)") public PolicyView get(@PathVariable UUID id,Authentication a){return policies.get(permissions.organizationId(a),id);}
    @PatchMapping("/sla-policies/{id}") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)") public PolicyView update(@PathVariable UUID id,Authentication a,@Valid @RequestBody PolicyRequest body){return policies.update(permissions.organizationId(a),id,body);}
    @PostMapping("/sla-policies/{id}/{action}") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)") public PolicyView enabled(@PathVariable UUID id,@PathVariable String action,Authentication a){if(!action.equals("enable")&&!action.equals("disable"))throw new ApiException(HttpStatus.NOT_FOUND,"ROUTE_NOT_FOUND","Route was not found");return policies.enabled(permissions.organizationId(a),id,action.equals("enable"));}
    @DeleteMapping("/sla-policies/{id}") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)") public ResponseEntity<Void> delete(@PathVariable UUID id,Authentication a){policies.delete(permissions.organizationId(a),id);return ResponseEntity.noContent().build();}
    @GetMapping("/incidents/{id}/sla") @PreAuthorize("@organizationPermissions.isMember(authentication)") public IncidentSla incidentSla(@PathVariable UUID id,Authentication a){return slas.get(permissions.organizationId(a),id);}
    @GetMapping("/incidents/{id}/sla/history") @PreAuthorize("@organizationPermissions.isMember(authentication)") public List<SlaHistory> incidentSlaHistory(@PathVariable UUID id,Authentication a){return slas.history(permissions.organizationId(a),id);}
    @GetMapping(value="/reports/incidents.csv",produces="text/csv") @PreAuthorize("@organizationPermissions.canViewOperations(authentication)") public ResponseEntity<String> incidentCsv(Authentication a,@RequestParam(required=false) Instant from,@RequestParam(required=false) Instant to){Range x=range(from,to);UUID org=permissions.organizationId(a);var rows=analyticsCsvRows(org,x.from,x.to);StringBuilder csv=new StringBuilder("generated_at_utc,period_start_utc,period_end_utc,incident_number,title,status,severity,service,environment,created_at_utc,acknowledged_at_utc,resolved_at_utc\r\n");String generated=Instant.now().toString();for(var row:rows){csv.append(csv(generated)).append(',').append(csv(x.from.toString())).append(',').append(csv(x.to.toString()));for(String cell:row)csv.append(',').append(csv(cell));csv.append("\r\n");}return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/csv; charset=utf-8")).header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=sentinelops-incidents.csv").body(csv.toString());}
    private List<List<String>> analyticsCsvRows(UUID org,Instant from,Instant to){return analytics.csvRows(org,from,to);}
    private String csv(String input){String value=Objects.toString(input,"");if(value.matches("^[\\s]*[=+@\\-].*"))value="'"+value;return "\""+value.replace("\"","\"\"")+"\"";}
    private record Range(Instant from,Instant to){}
}
