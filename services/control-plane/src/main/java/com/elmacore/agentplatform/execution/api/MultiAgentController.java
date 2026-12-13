package com.elmacore.agentplatform.execution.api;

import com.elmacore.agentplatform.execution.application.MultiAgentDemo;
import com.elmacore.agentplatform.execution.domain.RunInput;
import com.elmacore.agentplatform.tool.application.TypedToolRegistry;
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
public class MultiAgentController {
    private final MultiAgentDemo demo;private final ObjectMapper mapper;
    public MultiAgentController(MultiAgentDemo demo,ObjectMapper mapper){this.demo=demo;this.mapper=mapper;}
    public record Input(String question) {
        @Override public String toString(){return "MultiAgentInput[redacted]";}
    }
    @PostMapping(value="/api/v1/tenants/{tenantId}/agents/{agentId}/multi-agent-demo",consumes=MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<MultiAgentDemo.Result> run(@PathVariable UUID tenantId,@PathVariable UUID agentId,
        @AuthenticationPrincipal Jwt jwt,HttpServletRequest request)throws IOException {
        if(request.getQueryString()!=null)throw new IllegalArgumentException("No query parameters");
        byte[] bytes=request.getInputStream().readNBytes(4097);
        if(bytes.length>4096)throw new IllegalArgumentException("Request too large");
        Input input;
        try {
            var json=mapper.readTree(bytes);
            if(json==null || !json.isObject() || !json.path("question").isTextual())throw new IllegalArgumentException("Invalid question");
            input=mapper.treeToValue(json,Input.class);
        }catch(tools.jackson.core.JacksonException invalid){throw new IllegalArgumentException("Invalid request");}
        var question=new RunInput(input.question(),3).message();
        var correlation=UUID.fromString(org.slf4j.MDC.get("correlation_id"));
        var context=new TypedToolRegistry.Context(UUID.fromString(jwt.getSubject()),tenantId,agentId,correlation,UUID.randomUUID());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(demo.run(context,question));
    }
}
