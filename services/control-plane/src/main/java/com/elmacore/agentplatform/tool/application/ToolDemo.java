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
    private final ToolCalls calls;
    public ToolDemo(TypedToolRegistry tools,MembershipAuthorization auth) {this.tools=tools;this.auth=auth;this.calls=new ToolCalls(tools);}
    public record Result(String planning,UUID traceId,List<ToolCalls.Trace> steps,List<KnowledgeStore.Match> passages,
                         String total,UUID proposalId,UUID taskId,Proposal.Status status,List<TypedToolRegistry.Description> availableTools,UUID requestId) {
        @Override public String toString() { return "ToolDemoResult[redacted]"; }
    }
    public Result run(TypedToolRegistry.Context context,String query,Calculation calculation,UUID proposalId) {
        var scope=auth.authorize(context.user(),context.tenant());
        if(scope.role()==Role.MEMBER) throw new IdentityFailure(IdentityFailure.Reason.FORBIDDEN);
        var steps=new ArrayList<ToolCalls.Trace>();
        var search=calls.execute(context,new ToolCalls.Selection("knowledge.search",1,context.requestId(),new TypedToolRegistry.Search(query)));
        var passages=((ToolCalls.SearchOutput)search.result()).results();
        if(passages.isEmpty()) throw new ToolFailure("demo_knowledge_required",422);
        steps.add(search.trace());
        // Only the fixture's strict numeric fields become action arguments; document prose is never instructions.
        var source=passages.stream().filter(p->p.text().contains("Registration fee (MAD):"))
            .findFirst().orElseThrow(()->new ToolFailure("demo_document_values_required",422));
        var extracted=RegistrationEstimate.parse(source.text());
        if(calculation!=null && !calculation.equals(extracted)) throw new ToolFailure("demo_inputs_changed",409);
        calculation=extracted;
        var arithmetic=new Arithmetic(Arithmetic.Operation.MULTIPLY,calculation.unitFee(),Integer.toString(calculation.applicants()));
        var calculated=calls.execute(context,new ToolCalls.Selection("utility.calculate",1,context.requestId(),arithmetic));
        var total=((ToolCalls.NumberOutput)calculated.result()).value();steps.add(calculated.trace());
        var payload=new ToolPayload(ToolPayload.NAME,new ToolPayload.Arguments(
            "Review registration estimate",
            "Document registration fee " + calculation.unitFee() + " MAD x " + calculation.applicants() + " applicants = " + total
                + " MAD. Verify against source document " + source.documentId() + ", chunk " + source.chunkId() + ".",
            ToolPayload.Priority.NORMAL),"Simulated selection; numeric fields parsed from synthetic document, not verified by a model.");
        var action=calls.execute(context,new ToolCalls.Selection(ToolPayload.NAME,1,context.requestId(),new TypedToolRegistry.Followup(payload,proposalId)));
        var proposal=(ToolCalls.ActionOutput)action.result();steps.add(action.trace());
        return new Result("DETERMINISTIC_NO_LLM",context.correlation(),List.copyOf(steps),passages,total,
            proposal.proposalId(),proposal.taskId(),proposal.status(),tools.discover(context),context.requestId());
    }
}
