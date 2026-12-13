package com.elmacore.agentplatform.tool.api;

import com.elmacore.agentplatform.tool.application.*;
import com.elmacore.agentplatform.tool.domain.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.*;
import java.io.IOException;
import java.util.*;

@RestController
@ConditionalOnWebApplication(type=ConditionalOnWebApplication.Type.SERVLET)
@RequestMapping("/api/v1/tenants/{tenantId}/agents/{agentId}/tools")
public class ToolCallsController {
    private final TypedToolRegistry registry;private final ToolCalls calls;private final ObjectMapper mapper;
    public ToolCallsController(TypedToolRegistry registry,ToolCalls calls,ObjectMapper mapper) {this.registry=registry;this.calls=calls;this.mapper=mapper;}
    private TypedToolRegistry.Context context(Jwt jwt,UUID tenant,UUID agent) {
        UUID correlation=UUID.fromString(org.slf4j.MDC.get("correlation_id"));
        return new TypedToolRegistry.Context(UUID.fromString(jwt.getSubject()),tenant,agent,correlation);
    }
    @GetMapping
    public ResponseEntity<List<TypedToolRegistry.Description>> discover(@PathVariable UUID tenantId,@PathVariable UUID agentId,
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(registry.discover(context(jwt,tenantId,agentId)));
    }
    public record Envelope(String toolId,int toolVersion,UUID requestId,JsonNode arguments) {
        @Override public String toString() {return "ToolCallEnvelope[redacted]";}
    }
    private static void strings(JsonNode args,String... fields) {
        if(!args.isObject()) throw new IllegalArgumentException("Invalid tool arguments");
        for(String field:fields) if(!args.path(field).isTextual()) throw new IllegalArgumentException("Invalid tool argument type");
    }
    @PostMapping(value="/calls",consumes=MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<byte[]> call(@PathVariable UUID tenantId,@PathVariable UUID agentId,@AuthenticationPrincipal Jwt jwt,
            HttpServletRequest request) throws IOException {
        var context=context(jwt,tenantId,agentId);registry.discover(context);
        if(!request.getParameterMap().isEmpty()) throw new IllegalArgumentException("No tool query parameters");
        byte[] bytes=request.getInputStream().readNBytes(8193);
        if(bytes.length>8192) throw new IllegalArgumentException("Tool call too large");
        try {
            var json=mapper.readTree(bytes);
            if(json==null || !json.isObject() || !json.path("toolId").isTextual()
                || !json.path("toolVersion").isIntegralNumber() || !json.path("toolVersion").canConvertToInt()
                || !json.path("requestId").isTextual() || !json.path("arguments").isObject())
                throw new IllegalArgumentException("Invalid tool selection");
            var envelope=mapper.treeToValue(json,Envelope.class);
            registry.required(envelope.toolId(),envelope.toolVersion());
            var args=envelope.arguments();
            switch(envelope.toolId()) {
                case "knowledge.search" -> strings(args,"query");
                case "utility.calculate" -> strings(args,"operation","left","right");
                case ToolPayload.NAME -> {
                    var payload=args.path("payload");strings(payload,"toolName","rationale");
                    strings(payload.path("arguments"),"title","description","priority");
                    if(args.hasNonNull("approvedProposalId") && !args.path("approvedProposalId").isTextual())
                        throw new IllegalArgumentException("Invalid proposal identity");
                }
                default -> throw new ToolFailure("unsupported_tool_or_version",400);
            }
            Object input=switch(envelope.toolId()) {
                case "knowledge.search" -> mapper.treeToValue(envelope.arguments(),TypedToolRegistry.Search.class);
                case "utility.calculate" -> mapper.treeToValue(envelope.arguments(),Arithmetic.class);
                case ToolPayload.NAME -> mapper.treeToValue(envelope.arguments(),TypedToolRegistry.Followup.class);
                default -> throw new ToolFailure("unsupported_tool_or_version",400);
            };
            var result=calls.execute(context,new ToolCalls.Selection(envelope.toolId(),envelope.toolVersion(),envelope.requestId(),input));
            // Fixed handlers have bounded outputs; also cap the encoded metadata/arguments/result envelope.
            if(mapper.writeValueAsBytes(result.result()).length>16384) throw new ToolFailure("tool_output_limit",502);
            byte[] encoded=mapper.writeValueAsBytes(result);
            if(encoded.length>32768) throw new ToolFailure("tool_output_limit",502);
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore()).body(encoded);
        } catch(tools.jackson.core.JacksonException invalid) {throw new IllegalArgumentException("Invalid tool schema");}
        catch(org.springframework.dao.QueryTimeoutException | org.springframework.transaction.TransactionTimedOutException timeout) {
            throw new ToolFailure("tool_timeout",504);
        } catch(org.springframework.dao.DataAccessException | org.springframework.transaction.TransactionException failure) {
            throw new ToolFailure("tool_persistence_failure",500);
        }
    }
}
