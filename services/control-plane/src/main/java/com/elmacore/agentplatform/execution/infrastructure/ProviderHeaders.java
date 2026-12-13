package com.elmacore.agentplatform.execution.infrastructure;

import com.elmacore.agentplatform.execution.application.ExecutionModels;
import com.elmacore.agentplatform.execution.domain.RunFailure;
import com.elmacore.agentplatform.providers.domain.ProviderKey;
import java.net.http.HttpRequest;

/** Private transport metadata, deliberately excluded from request DTOs and graph state. */
public final class ProviderHeaders {
    private ProviderHeaders() {}
    public static void validate(String model,String credential) {
        if(ExecutionModels.GEMINI.equals(model)) {
            try {new ProviderKey(credential);} catch(IllegalArgumentException e){throw new RunFailure("MODEL_UNAVAILABLE",503);}
        } else if(!credential.isEmpty())throw new RunFailure("MODEL_UNAVAILABLE",503);
    }
    public static void apply(HttpRequest.Builder builder,String credential) {
        if(!credential.isEmpty())builder.header("X-Gemini-API-Key",credential);
    }
}
