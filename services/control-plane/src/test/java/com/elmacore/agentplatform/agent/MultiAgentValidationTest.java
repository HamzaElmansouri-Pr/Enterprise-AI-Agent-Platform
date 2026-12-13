package com.elmacore.agentplatform.agent;

import com.elmacore.agentplatform.execution.application.*;
import com.elmacore.agentplatform.execution.domain.RunFailure;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class MultiAgentValidationTest {
    final UUID request=UUID.randomUUID();
    MultiAgentRuntime.Response response(String source,boolean complete,int revision){
        var finding=new MultiAgentRuntime.Finding("Synthetic finding",List.of(source));
        return new MultiAgentRuntime.Response(request,"DETERMINISTIC",List.of(new MultiAgentRuntime.Finding("Evidence",List.of("S1"))),
            new MultiAgentRuntime.Draft(List.of(finding),List.of("Unverified facts")),
            new MultiAgentRuntime.Feedback(complete?"PASS":"NEEDS_REVISION",List.of()),complete?"Finding ["+source+"]":"INCOMPLETE: unknown source",
            complete?List.of(source):List.of(),complete,revision,"END",List.of(
                new MultiAgentRuntime.Step("Researcher",0,"knowledge.search",List.of("S1")),
                new MultiAgentRuntime.Step("Analyst",0,"DETERMINISTIC",List.of(source)),
                new MultiAgentRuntime.Step("Reviewer",0,complete?"PASS":"NEEDS_REVISION",List.of())));
    }
    @Test void validReferencesPassButUnknownFinalCitationsAndRequestMismatchFailClosed(){
        MultiAgentDemo.validate(response("S1",true,0),request,Set.of("S1"));
        assertThatThrownBy(()->MultiAgentDemo.validate(response("S99",true,0),request,Set.of("S1"))).isInstanceOf(RunFailure.class);
        assertThatThrownBy(()->MultiAgentDemo.validate(response("S1",true,0),UUID.randomUUID(),Set.of("S1"))).isInstanceOf(RunFailure.class);
    }
    @Test void revisionAndTraceBoundsAreEnforced(){
        assertThatThrownBy(()->MultiAgentDemo.validate(response("S1",true,2),request,Set.of("S1"))).isInstanceOf(RunFailure.class);
        assertThatThrownBy(()->MultiAgentDemo.validate(response("S99",false,0),request,Set.of("S1"))).isInstanceOf(RunFailure.class);
        assertThatThrownBy(()->MultiAgentDemo.validate(response("S99",false,1),request,Set.of("S1"))).isInstanceOf(RunFailure.class);
    }
}
