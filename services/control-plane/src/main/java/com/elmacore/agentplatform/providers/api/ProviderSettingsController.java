package com.elmacore.agentplatform.providers.api;

import com.elmacore.agentplatform.providers.application.*;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;

@RestController
@ConditionalOnWebApplication(type=ConditionalOnWebApplication.Type.SERVLET)
@RequestMapping("/api/v1/tenants/{tenantId}/settings/provider")
public class ProviderSettingsController {
    private final ProviderSettings settings;
    private final ObjectMapper mapper;
    public ProviderSettingsController(ProviderSettings settings,ObjectMapper mapper){this.settings=settings;this.mapper=mapper;}
    private ResponseEntity<ProviderCredentialStore.Status> response(ProviderCredentialStore.Status value){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);}
    @GetMapping public ResponseEntity<ProviderCredentialStore.Status> status(@PathVariable UUID tenantId,@AuthenticationPrincipal Jwt jwt){return response(settings.status(UUID.fromString(jwt.getSubject()),tenantId));}
    @PutMapping(consumes=MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ProviderCredentialStore.Status> save(@PathVariable UUID tenantId,@AuthenticationPrincipal Jwt jwt,HttpServletRequest request) throws IOException {
        // Authorize before parsing credentials. No endpoint returns the saved key.
        UUID actor=UUID.fromString(jwt.getSubject());settings.status(actor,tenantId);
        byte[] bytes=request.getInputStream().readNBytes(2049);
        try {
            if(bytes.length>2048)throw new IllegalArgumentException("Invalid provider settings");
            var json=mapper.readTree(bytes);
            if(json==null || !json.isObject() || json.size()!=1 || !json.path("apiKey").isTextual())throw new IllegalArgumentException("Invalid provider settings");
            return response(settings.save(actor,tenantId,json.path("apiKey").asText()));
        } catch(tools.jackson.core.JacksonException e){throw new IllegalArgumentException("Invalid provider settings");}
        finally {java.util.Arrays.fill(bytes,(byte)0);}
    }
    @DeleteMapping public ResponseEntity<ProviderCredentialStore.Status> remove(@PathVariable UUID tenantId,@AuthenticationPrincipal Jwt jwt){return response(settings.remove(UUID.fromString(jwt.getSubject()),tenantId));}
}
