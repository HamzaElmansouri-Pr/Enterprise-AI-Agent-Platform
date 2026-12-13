package com.elmacore.agentplatform.execution.application;

import java.util.*;

/** Read-only orchestration port. No credentials or business actions in the graph state. */
public interface MultiAgentRuntime {
    record Request(UUID runId,UUID correlationId,String question,String mode,List<ExecutionRuntime.Passage> passages) {
        @Override public String toString(){return "MultiAgentRequest[redacted]";}
    }
    record Finding(String text,List<String> sourceIds) {
        @Override public String toString(){return "Finding[redacted]";}
    }
    record Draft(List<Finding> findings,List<String> uncertainty) {
        @Override public String toString(){return "Draft[redacted]";}
    }
    record Feedback(String verdict,List<String> issues) {}
    record Step(String role,int revision,String status,List<String> sourceIds) {}
    record Response(UUID requestId,String mode,List<Finding> researcherOutput,Draft analystOutput,
        Feedback reviewerFeedback,String finalAnswer,List<String> sourceIds,boolean complete,int revisionCount,
        String currentStep,List<Step> trace) {
        @Override public String toString(){return "MultiAgentResponse[redacted]";}
    }
    Response orchestrate(Request request);
}
