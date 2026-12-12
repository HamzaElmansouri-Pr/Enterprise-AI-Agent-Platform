package com.elmacore.agentplatform.tool.application;

import com.elmacore.agentplatform.knowledge.application.*;
import com.elmacore.agentplatform.knowledge.domain.RetrievalMode;
import com.elmacore.agentplatform.identity.application.MembershipAuthorization;
import com.elmacore.agentplatform.tool.domain.*;
import java.util.*;

/** Three fixed, compile-time typed tools over existing application services. No discovery or plugins. */
public final class TypedToolRegistry {
    public record Context(UUID user, UUID tenant, UUID agent, UUID correlation) {}
    @FunctionalInterface public interface Handler<I,O> { O call(Context context,I input); }
    public record Tool<I,O>(String name,boolean approvalRequired,Handler<I,O> handler) {
        public O execute(Context context,I input) { return handler.call(context,input); }
    }
    public record Search(String query) {
        public Search { ToolPayload.text(query,1000); }
        @Override public String toString() { return "ToolSearch[redacted]"; }
    }
    public record Followup(ToolPayload payload,UUID approvedProposalId) {
        public Followup { Objects.requireNonNull(payload); }
        @Override public String toString() { return "ToolFollowup[redacted]"; }
    }
    public record Description(String name,boolean approvalRequired) {}
    public final Tool<Search,List<KnowledgeStore.Match>> knowledgeSearch;
    public final Tool<Calculation,String> calculate;
    public final Tool<Followup,Proposal> followup;

    public TypedToolRegistry(Knowledge knowledge,ToolGateway gateway,MembershipAuthorization auth) {
        knowledgeSearch=new Tool<>("knowledge.search",false,(context,input)->
            knowledge.search(context.user(),context.tenant(),context.agent(),input.query(),3,RetrievalMode.LEXICAL,false).results());
        calculate=new Tool<>("utility.calculate",false,(context,input)-> {
            auth.authorize(context.user(),context.tenant());
            return input.total();
        });
        followup=new Tool<>(ToolPayload.NAME,true,(context,input)-> {
            if(input.approvedProposalId()==null)
                return gateway.submit(context.user(),context.tenant(),context.agent(),input.payload(),context.correlation());
            var existing=gateway.get(context.user(),context.tenant(),input.approvedProposalId());
            if(!existing.agentId().equals(context.agent())) throw new ToolFailure("proposal_not_found",404);
            // A changed calculation/source cannot silently replace the exact payload that a human approved.
            if(!existing.payload().equals(input.payload())) throw new ToolFailure("demo_inputs_changed",409);
            return gateway.execute(context.user(),context.tenant(),existing.id(),context.correlation());
        });
    }
    public List<Description> descriptions() {
        return List.of(new Description(knowledgeSearch.name(),false),new Description(calculate.name(),false),
            new Description(followup.name(),true));
    }
}
