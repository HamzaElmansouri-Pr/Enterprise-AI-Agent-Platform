package com.elmacore.agentplatform;

import com.elmacore.agentplatform.execution.application.*;
import com.elmacore.agentplatform.execution.domain.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class LocalModelIdentityTest {
    @Test void providerSelectionIsExplicitAndUnknownModelsFailClosed() {
        assertThat(ExecutionModels.configured("openai", "")).isEqualTo(ExecutionRuntime.MODEL);
        assertThat(ExecutionModels.configured("ollama", "qwen3:8b")).isEqualTo("ollama:qwen3:8b");
        assertThatThrownBy(()->ExecutionModels.configured("ollama", "http://arbitrary")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->ExecutionModels.configured("other", "qwen3:8b")).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void localIdentityNeverPermitsUnknownCitationsOrFabricatedUsage() {
        var usage=new RunResult.Usage(60,20);
        GroundedAnswer.validate(new ExecutionRuntime.Response("A passport.",List.of("S1"),ExecutionModels.OLLAMA,usage),Set.of("S1"));
        assertThatThrownBy(()->GroundedAnswer.validate(new ExecutionRuntime.Response("Invented",List.of("S999"),ExecutionModels.OLLAMA,usage),Set.of("S1"))).isInstanceOf(RunFailure.class);
        assertThatThrownBy(()->GroundedAnswer.validate(new ExecutionRuntime.Response("x",List.of("S1"),"ollama:unknown",usage),Set.of("S1"))).isInstanceOf(RunFailure.class);
        assertThatThrownBy(()->GroundedAnswer.validate(new ExecutionRuntime.Response("x",List.of("S1"),ExecutionModels.OLLAMA,new RunResult.Usage(60,801)),Set.of("S1"))).isInstanceOf(RunFailure.class);
    }
    @org.junit.jupiter.api.Test void legacyPortsCannotSilentlyIgnoreTenantCredentials() {
        com.elmacore.agentplatform.execution.application.ExecutionRuntime answer=request->{throw new AssertionError("must not dispatch");};
        com.elmacore.agentplatform.conversation.application.ConversationRuntime conversation=request->{throw new AssertionError("must not dispatch");};
        com.elmacore.agentplatform.tool.application.ProposalRuntime proposal=request->{throw new AssertionError("must not dispatch");};
        org.assertj.core.api.Assertions.assertThatThrownBy(()->answer.execute(null,"synthetic-credential-123456")).hasMessage("MODEL_UNAVAILABLE");
        org.assertj.core.api.Assertions.assertThatThrownBy(()->conversation.converse(null,"synthetic-credential-123456")).hasMessage("MODEL_UNAVAILABLE");
        org.assertj.core.api.Assertions.assertThatThrownBy(()->proposal.generate(null,"synthetic-credential-123456")).hasMessage("MODEL_UNAVAILABLE");
    }
}
