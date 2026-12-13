package com.elmacore.agentplatform.execution.application;

import com.elmacore.agentplatform.tool.application.TypedToolRegistry;
import com.elmacore.agentplatform.execution.domain.RunFailure;
import com.elmacore.agentplatform.execution.domain.RunResult;
import java.util.*;

/** Researcher's trusted retrieval adapter, followed by the bounded Python specialist graph. */
public final class MultiAgentDemo {
    private final TypedToolRegistry tools;
    private final MultiAgentRuntime runtime;
    private final ExecutionAdmission admission;
    public MultiAgentDemo(TypedToolRegistry tools,MultiAgentRuntime runtime,ExecutionAdmission admission) {
        this.tools=tools;this.runtime=runtime;this.admission=admission;
    }
    public record Result(MultiAgentRuntime.Response workflow,Map<String,RunResult.Citation> citations,long durationMs) {
        @Override public String toString(){return "MultiAgentDemo[redacted]";}
    }
    public Result run(TypedToolRegistry.Context context,String question) {
        admission.acquire();long start=System.nanoTime();
        try {
            var matches=tools.knowledgeSearch.execute(context,new TypedToolRegistry.Search(question));
            var evidence=GroundedAnswer.prepare(matches);
            var output=runtime.orchestrate(new MultiAgentRuntime.Request(context.requestId(),context.correlation(),question,
                "DETERMINISTIC",evidence.passages()));
            validate(output,context.requestId(),evidence.sources().keySet());
            // Recheck access before returning private evidence after the runtime handoff.
            tools.discover(context);
            return new Result(output,evidence.sources(),(System.nanoTime()-start)/1_000_000);
        } finally {admission.release();}
    }
    public static void validate(MultiAgentRuntime.Response r,UUID request,Set<String> allowed) {
        if(r==null || !request.equals(r.requestId()) || !"DETERMINISTIC".equals(r.mode())
            || !"END".equals(r.currentStep()) || r.revisionCount()<0 || r.revisionCount()>1
            || r.finalAnswer()==null || r.finalAnswer().isBlank() || r.finalAnswer().length()>6000
            || r.sourceIds()==null || r.sourceIds().size()>3 || !allowed.containsAll(r.sourceIds())
            || r.researcherOutput()==null || r.researcherOutput().size()>3 || r.analystOutput()==null
            || r.analystOutput().findings()==null || r.analystOutput().findings().size()>3
            || r.analystOutput().uncertainty()==null || r.analystOutput().uncertainty().size()>3
            || r.reviewerFeedback()==null || r.reviewerFeedback().issues()==null || r.reviewerFeedback().issues().size()>6
            || r.trace()==null || r.trace().size()!=(r.revisionCount()==0?3:5)) invalid();
        if(r.complete()) {
            if(!"PASS".equals(r.reviewerFeedback().verdict()) || r.sourceIds().isEmpty() || r.analystOutput().findings().isEmpty()) invalid();
            for(var f:r.analystOutput().findings()) if(f.sourceIds()==null || f.sourceIds().isEmpty() || !allowed.containsAll(f.sourceIds())) invalid();
        } else if(!"NEEDS_REVISION".equals(r.reviewerFeedback().verdict()) || !r.sourceIds().isEmpty()
            || r.revisionCount()!=1 || !r.finalAnswer().startsWith("INCOMPLETE:")) invalid();
        for(var f:r.researcherOutput()) if(f.text()==null || f.text().length()>1200 || f.sourceIds()==null || !allowed.containsAll(f.sourceIds())) invalid();
        var roles=r.trace().stream().map(MultiAgentRuntime.Step::role).toList();
        if(!roles.equals(r.revisionCount()==0?List.of("Researcher","Analyst","Reviewer"):
            List.of("Researcher","Analyst","Reviewer","Analyst","Reviewer"))) invalid();
    }
    private static void invalid(){throw new RunFailure("INVALID_MODEL_OUTPUT",502);}
}
