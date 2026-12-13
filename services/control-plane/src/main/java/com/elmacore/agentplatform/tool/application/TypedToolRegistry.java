package com.elmacore.agentplatform.tool.application;

import com.elmacore.agentplatform.knowledge.application.*;
import com.elmacore.agentplatform.knowledge.domain.RetrievalMode;
import com.elmacore.agentplatform.identity.application.*;
import com.elmacore.agentplatform.identity.domain.Role;
import com.elmacore.agentplatform.agent.application.*;
import com.elmacore.agentplatform.agent.domain.AgentStatus;
import com.elmacore.agentplatform.tenancy.application.TenantTransactions;
import com.elmacore.agentplatform.tool.domain.*;
import java.util.*;

/** Three fixed, versioned registrations. Discovery cannot register code or confer permissions. */
public final class TypedToolRegistry {
    public record Context(UUID user,UUID tenant,UUID agent,UUID correlation,UUID requestId) {
        public Context(UUID user,UUID tenant,UUID agent,UUID correlation) {this(user,tenant,agent,correlation,correlation);}
    }
    @FunctionalInterface public interface Handler<I,O> { O call(Context context,I input); }
    public record Description(String name,int version,String description,Map<String,Object> inputSchema,
            boolean readOnly,boolean approvalRequired,String approvalPolicy,int timeoutMs) {}
    public final class Tool<I,O> {
        private final Description definition;
        private final Handler<I,O> handler;
        private Tool(Description definition,Handler<I,O> handler) {this.definition=definition;this.handler=handler;}
        public String name() {return definition.name();}
        public Description definition() {return definition;}
        public O execute(Context context,I input) {
            return limits.execute(definition.timeoutMs(),definition.readOnly(),
                ()->authorize(context,!definition.readOnly()),()->handler.call(context,input));
        }
    }
    public record Search(String query) {
        public Search {ToolPayload.text(query,1000);}
        @Override public String toString() {return "ToolSearch[redacted]";}
    }
    public record Followup(ToolPayload payload,UUID approvedProposalId) {
        public Followup {Objects.requireNonNull(payload);}
        @Override public String toString() {return "ToolFollowup[redacted]";}
    }
    private final MembershipAuthorization auth;
    private final TenantTransactions tx;
    private final AgentStore agents;
    private final ToolCallLimits limits;
    public final Tool<Search,List<KnowledgeStore.Match>> knowledgeSearch;
    public final Tool<Calculation,String> calculate;
    public final Tool<Arithmetic,String> arithmetic;
    public final Tool<Followup,Proposal> followup;
    public TypedToolRegistry(Knowledge knowledge,ToolGateway gateway,MembershipAuthorization auth,
            TenantTransactions tx,AgentStore agents,ToolCallLimits limits) {
        this.auth=auth;this.tx=tx;this.agents=agents;this.limits=limits;
        knowledgeSearch=new Tool<>(definition("knowledge.search","Search the current agent's associated READY knowledge.",
            schema(Map.of("query",Map.of("type","string","minLength",1,"maxLength",1000)),List.of("query")),
            true),(context,input)-> {
                var matches=knowledge.search(context.user(),context.tenant(),context.agent(),input.query(),3,RetrievalMode.DENSE,false).results();
                validateSearchOutput(matches);
                return matches;
            });
        var numeric=Map.<String,Object>of("type","string","pattern","^-?[0-9]{1,9}(\\.[0-9]{1,6})?$");
        var calculator=definition("utility.calculate","Bounded ADD, SUBTRACT, MULTIPLY or DIVIDE; six decimal places, half-even rounding.",
            schema(Map.of("operation",Map.of("type","string","enum",List.of("ADD","SUBTRACT","MULTIPLY","DIVIDE")),"left",numeric,"right",numeric),List.of("operation","left","right")),
            true);
        arithmetic=new Tool<>(calculator,(context,input)->input.value());
        // Backward-compatible demo multiplication uses the same guarded tool/policy.
        calculate=new Tool<>(calculator,(context,input)->new Arithmetic(Arithmetic.Operation.MULTIPLY,input.unitFee(),Integer.toString(input.applicants())).value());
        var args=schema(Map.of("title",Map.of("type","string","minLength",1,"maxLength",120),
            "description",Map.of("type","string","minLength",1,"maxLength",1000),
            "priority",Map.of("type","string","enum",List.of("LOW","NORMAL","HIGH"))),List.of("title","description","priority"));
        var payload=schema(Map.of("toolName",Map.of("const",ToolPayload.NAME),"arguments",args,
            "rationale",Map.of("type","string","minLength",1,"maxLength",500)),List.of("toolName","arguments","rationale"));
        followup=new Tool<>(definition(ToolPayload.NAME,"Prepare a follow-up; execution requires an existing independent manager approval.",
            schema(Map.of("payload",payload,"approvedProposalId",Map.of("type",List.of("string","null"),"format","uuid")),List.of("payload")),
            false),(context,input)-> {
                if(input.approvedProposalId()==null)
                    return gateway.submitOnce(context.user(),context.tenant(),context.agent(),context.requestId(),input.payload(),context.correlation());
                var existing=gateway.get(context.user(),context.tenant(),input.approvedProposalId());
                if(!existing.agentId().equals(context.agent())) throw new ToolFailure("proposal_not_found",404);
                if(!existing.payload().equals(input.payload())) throw new ToolFailure("demo_inputs_changed",409);
                return gateway.execute(context.user(),context.tenant(),existing.id(),context.correlation());
            });
    }
    public static void validateSearchOutput(List<KnowledgeStore.Match> matches) {
        if(matches.size()>3 || matches.stream().anyMatch(m->m.text().codePointCount(0,m.text().length())>1200)
            || matches.stream().mapToInt(m->jsonStringBound(m.text())+jsonStringBound(m.filename())+400).sum()>16000)
            throw new ToolFailure("tool_output_limit",502);
    }
    private static int jsonStringBound(String value) {
        return value.codePoints().map(c->c<32?6:(c==34 || c==92)?2:c<=0x7f?1:c<=0x7ff?2:c<=0xffff?3:4).sum();
    }
    private void authorize(Context context,boolean action) {
        var scope=auth.authorize(context.user(),context.tenant());
        if(action && scope.role()==Role.MEMBER) throw new IdentityFailure(IdentityFailure.Reason.FORBIDDEN);
        tx.execute(scope,()-> {
            var agent=agents.find(context.tenant(),context.agent()).orElseThrow(AgentNotFound::new);
            // Platform policy: these three tools are enabled for DRAFT agents only, no tenant-editable executable registry.
            if(agent.status()!=AgentStatus.DRAFT) throw new ToolFailure("tool_disabled_for_agent",409);
            return null;
        });
    }
    public List<Description> discover(Context context) {
        authorize(context,false);
        var scope=auth.authorize(context.user(),context.tenant());
        return descriptions().stream().filter(d->d.readOnly() || scope.role()!=Role.MEMBER).toList();
    }
    public Description required(String name,int version) {
        return descriptions().stream().filter(d->d.name().equals(name) && d.version()==version)
            .findFirst().orElseThrow(()->new ToolFailure("unsupported_tool_or_version",400));
    }
    public List<Description> descriptions() {return List.of(knowledgeSearch.definition(),arithmetic.definition(),followup.definition());}
    private static Map<String,Object> schema(Map<String,?> properties,List<String> required) {
        return Map.of("type","object","additionalProperties",false,"properties",properties,"required",required);
    }
    private static Description definition(String id,String description,Map<String,Object> input,boolean readOnly) {
        return new Description(id,1,description,input,readOnly,!readOnly,
            readOnly?"NONE":"INDEPENDENT_MANAGER",id.equals("knowledge.search")?45000:5000);
    }
}
