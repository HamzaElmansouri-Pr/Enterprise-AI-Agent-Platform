package com.elmacore.agentplatform.tool.application;

import com.elmacore.agentplatform.identity.application.*;
import com.elmacore.agentplatform.identity.domain.Role;
import com.elmacore.agentplatform.knowledge.application.KnowledgeStore;
import com.elmacore.agentplatform.tool.domain.*;
import java.util.*;

/** Fixed demonstration plan. No LLM decision or automatic approval is implied. */
public final class ToolDemo {
    private final TypedToolRegistry tools;
    private final MembershipAuthorization auth;
    public ToolDemo(TypedToolRegistry tools,MembershipAuthorization auth) {this.tools=tools;this.auth=auth;}
    public record Step(String tool,String status,double durationMs) {}
    public record Result(String planning,UUID traceId,List<Step> steps,List<KnowledgeStore.Match> passages,
                         String total,UUID proposalId,UUID taskId,Proposal.Status status) {
        @Override public String toString() { return "ToolDemoResult[redacted]"; }
    }
    public Result run(TypedToolRegistry.Context context,String query,Calculation calculation,UUID proposalId) {
        var scope=auth.authorize(context.user(),context.tenant());
        if(scope.role()==Role.MEMBER) throw new IdentityFailure(IdentityFailure.Reason.FORBIDDEN);
        var steps=new ArrayList<Step>();
        long started=System.nanoTime();
        var passages=tools.knowledgeSearch.execute(context,new TypedToolRegistry.Search(query));
        if(passages.isEmpty()) throw new ToolFailure("demo_knowledge_required",422);
        steps.add(new Step(tools.knowledgeSearch.name(),"SUCCEEDED",elapsed(started)));
        started=System.nanoTime();
        var total=tools.calculate.execute(context,calculation);
        steps.add(new Step(tools.calculate.name(),"SUCCEEDED",elapsed(started)));
        var source=passages.getFirst();
        var payload=new ToolPayload(ToolPayload.NAME,new ToolPayload.Arguments(
            "Review registration estimate",
            "User-entered fee " + calculation.unitFee() + " MAD x " + calculation.applicants() + " applicants = " + total
                + " MAD. Verify against source document " + source.documentId() + ", chunk " + source.chunkId() + ".",
            ToolPayload.Priority.NORMAL),"Deterministic portfolio demo; amounts are user inputs, not extracted or verified by a model.");
        started=System.nanoTime();
        var proposal=tools.followup.execute(context,new TypedToolRegistry.Followup(payload,proposalId));
        steps.add(new Step(tools.followup.name(),proposal.status().name(),elapsed(started)));
        return new Result("DETERMINISTIC_NO_LLM",context.correlation(),List.copyOf(steps),passages,total,
            proposal.id(),proposal.taskId(),proposal.status());
    }
    private static double elapsed(long started) {return (System.nanoTime()-started)/1_000_000.0;}
}
