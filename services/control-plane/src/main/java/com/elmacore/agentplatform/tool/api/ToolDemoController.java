package com.elmacore.agentplatform.tool.api;

import com.elmacore.agentplatform.tool.application.*;
import com.elmacore.agentplatform.tool.domain.Calculation;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.UUID;

@RestController
@ConditionalOnWebApplication(type=ConditionalOnWebApplication.Type.SERVLET)
public class ToolDemoController {
    private final ToolDemo demo;
    private final ObjectMapper mapper;
    public ToolDemoController(ToolDemo demo,ObjectMapper mapper) {this.demo=demo;this.mapper=mapper;}
    public record Input(String query,String unitFee,Integer applicants,UUID approvedProposalId,UUID requestId) {
        @Override public String toString() {return "ToolDemoInput[redacted]";}
    }
    @PostMapping(value="/api/v1/tenants/{tenantId}/agents/{agentId}/tool-demo",consumes=MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ToolDemo.Result> run(@PathVariable UUID tenantId,@PathVariable UUID agentId,
            @AuthenticationPrincipal Jwt jwt,HttpServletRequest request) throws IOException {
        if(!request.getParameterMap().isEmpty()) throw new IllegalArgumentException("No query parameters accepted");
        var bytes=request.getInputStream().readNBytes(4097);
        if(bytes.length>4096) throw new IllegalArgumentException("Demo request too large");
        tools.jackson.databind.JsonNode json;
        try {json=mapper.readTree(bytes);}
        catch(tools.jackson.core.JacksonException invalid) {throw new IllegalArgumentException("Invalid demo JSON");}
        if(json==null || !json.isObject() || !json.path("query").isTextual() || (json.hasNonNull("unitFee") && !json.path("unitFee").isTextual())
            || (json.hasNonNull("applicants") && (!json.path("applicants").isIntegralNumber() || !json.path("applicants").canConvertToInt()))
            || (json.hasNonNull("unitFee") != json.hasNonNull("applicants"))
            || (json.hasNonNull("approvedProposalId") && !json.path("approvedProposalId").isTextual()))
            throw new IllegalArgumentException("Invalid demo request");
        Input input;
        try {input=mapper.treeToValue(json,Input.class);}
        catch(tools.jackson.core.JacksonException invalid) {throw new IllegalArgumentException("Invalid demo fields");}
        var context=new TypedToolRegistry.Context(UUID.fromString(jwt.getSubject()),tenantId,agentId,
            UUID.fromString(org.slf4j.MDC.get("correlation_id")),input.requestId()==null?UUID.randomUUID():input.requestId());
        try {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(
                demo.run(context,input.query(),input.unitFee()==null?null:new Calculation(input.unitFee(),input.applicants()),input.approvedProposalId()));
        } catch(org.springframework.dao.DataAccessException | org.springframework.transaction.TransactionException failure) {
            throw new com.elmacore.agentplatform.tool.domain.ToolFailure("tool_persistence_failure",500);
        }
    }
}
