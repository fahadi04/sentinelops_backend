package com.sentinelops.ai;

import com.sentinelops.ai.AiDtos.*;
import com.sentinelops.security.OrganizationPermissions;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.UUID;

@RestController @Validated
public class AiController {
    private final AiAnalysisService analyses;private final AiChatService chat;private final IncidentSimilarityService similarity;private final AiUsageService usage;private final OrganizationPermissions permissions;
    public AiController(AiAnalysisService analyses,AiChatService chat,IncidentSimilarityService similarity,AiUsageService usage,OrganizationPermissions permissions){this.analyses=analyses;this.chat=chat;this.similarity=similarity;this.usage=usage;this.permissions=permissions;}
    @PostMapping("/api/v1/incidents/{incidentId}/ai-analysis") @PreAuthorize("@organizationPermissions.canViewOperations(authentication)")
    ResponseEntity<AnalysisView> start(@PathVariable UUID incidentId,Authentication a){return ResponseEntity.accepted().body(analyses.start(permissions.organizationId(a),permissions.userId(a),incidentId,false));}
    @GetMapping("/api/v1/incidents/{incidentId}/ai-analysis") @PreAuthorize("@organizationPermissions.canViewOperations(authentication)")
    AnalysisView latest(@PathVariable UUID incidentId,Authentication a){return analyses.latest(permissions.organizationId(a),incidentId);}
    @GetMapping("/api/v1/incidents/{incidentId}/ai-analysis/history") @PreAuthorize("@organizationPermissions.canViewOperations(authentication)")
    List<AnalysisView> history(@PathVariable UUID incidentId,Authentication a,@RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size){return analyses.history(permissions.organizationId(a),incidentId,page,size);}
    @PostMapping("/api/v1/incidents/{incidentId}/ai-analysis/retry") @PreAuthorize("@organizationPermissions.canViewOperations(authentication)")
    ResponseEntity<AnalysisView> retry(@PathVariable UUID incidentId,Authentication a){return ResponseEntity.accepted().body(analyses.retryLatest(permissions.organizationId(a),permissions.userId(a),incidentId));}
    @PostMapping("/api/v1/ai-analysis/{analysisId}/cancel") @PreAuthorize("@organizationPermissions.canViewOperations(authentication)")
    AnalysisView cancel(@PathVariable UUID analysisId,Authentication a){return analyses.cancel(permissions.organizationId(a),analysisId);}
    @GetMapping("/api/v1/ai-analysis/{analysisId}") @PreAuthorize("@organizationPermissions.canViewOperations(authentication)")
    AnalysisView get(@PathVariable UUID analysisId,Authentication a){return analyses.get(permissions.organizationId(a),analysisId);}
    @PostMapping("/api/v1/incidents/{incidentId}/ai-chat") @PreAuthorize("@organizationPermissions.canViewOperations(authentication)")
    ResponseEntity<ChatMessage> ask(@PathVariable UUID incidentId,@Valid @RequestBody ChatRequest request,Authentication a){return ResponseEntity.status(HttpStatus.CREATED).body(chat.ask(permissions.organizationId(a),permissions.userId(a),incidentId,request.message()));}
    @GetMapping("/api/v1/incidents/{incidentId}/ai-chat") @PreAuthorize("@organizationPermissions.canViewOperations(authentication)")
    List<ChatMessage> chatHistory(@PathVariable UUID incidentId,Authentication a,@RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="50") @Min(1) @Max(100) int size){return chat.history(permissions.organizationId(a),incidentId,page,size);}
    @GetMapping("/api/v1/incidents/{incidentId}/ai-chat/history") @PreAuthorize("@organizationPermissions.canViewOperations(authentication)")
    List<ChatMessage> chatHistoryAlias(@PathVariable UUID incidentId,Authentication a,@RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="50") @Min(1) @Max(100) int size){return chat.history(permissions.organizationId(a),incidentId,page,size);}
    @GetMapping("/api/v1/incidents/{incidentId}/similar") @PreAuthorize("@organizationPermissions.canViewOperations(authentication)")
    List<SimilarIncident> similar(@PathVariable UUID incidentId,Authentication a,@RequestParam(defaultValue="10") @Min(1) @Max(50) int limit){return similarity.find(permissions.organizationId(a),incidentId,limit);}
    @GetMapping("/api/v1/ai/usage") @PreAuthorize("@organizationPermissions.canManageSettings(authentication)")
    UsageView usage(Authentication a){return usage.get(permissions.organizationId(a));}
}
