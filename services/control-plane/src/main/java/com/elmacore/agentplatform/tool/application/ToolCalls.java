package com.elmacore.agentplatform.tool.application;

import com.elmacore.agentplatform.knowledge.application.KnowledgeStore;
import com.elmacore.agentplatform.tool.domain.*;
import java.time.Instant;
import java.util.*;

/** Structured selection boundary; tenant, actor, agent and correlation come only from the trusted caller. */
public final class ToolCalls {
    private final TypedToolRegistry registry;
    public ToolCalls(TypedToolRegistry registry) {this.registry=registry;}
    public record Selection(String toolId,int toolVersion,UUID requestId,Object arguments) {
        public Selection {Objects.requireNonNull(requestId);Objects.requireNonNull(arguments);}
        @Override public String toString() {return "ToolSelection[redacted]";}
    }
    public sealed interface Output permits SearchOutput,NumberOutput,ActionOutput {}
    public record SearchOutput(List<KnowledgeStore.Match> results) implements Output {
        @Override public String toString() {return "SearchOutput[redacted]";}
    }
    public record NumberOutput(String value) implements Output {
        @Override public String toString() {return "NumberOutput[redacted]";}
    }
    public record ActionOutput(UUID proposalId,Proposal.Status status,UUID taskId,String failureCode) implements Output {}
    public record Trace(String tool,int toolVersion,UUID runId,UUID requestId,UUID agentId,UUID correlationId,
            Instant proposedAt,String validationResult,String approvalStatus,List<String> states,
            String status,double durationMs,String failureCode,String failureClass,String resultSummary,Object proposedArguments) {
        @Override public String toString() {return "ToolTrace[redacted]";}
    }
    public record Result(TypedToolRegistry.Description definition,Object proposedArguments,Trace trace,Output result) {
        @Override public String toString() {return "ToolCallResult[redacted]";}
    }
    public Result execute(TypedToolRegistry.Context trusted,Selection selection) {
        registry.discover(trusted); // Live membership and agent checks before resolving any proposed executable.
        var definition=registry.required(selection.toolId(),selection.toolVersion());
        var context=new TypedToolRegistry.Context(trusted.user(),trusted.tenant(),trusted.agent(),trusted.correlation(),selection.requestId());
        Instant proposedAt=Instant.now();long started=System.nanoTime();
        try {
            Output output;String status="SUCCEEDED",approval="NOT_REQUIRED",failure=null,summary;
            List<String> states=List.of("PROPOSED","VALIDATED","EXECUTING","SUCCEEDED");
            switch(selection.toolId()) {
                case "knowledge.search" -> {
                    if(!(selection.arguments() instanceof TypedToolRegistry.Search input)) throw new IllegalArgumentException("Invalid search schema");
                    var matches=registry.knowledgeSearch.execute(context,input);
                    output=new SearchOutput(matches);summary="passages="+matches.size();
                }
                case "utility.calculate" -> {
                    if(!(selection.arguments() instanceof Arithmetic input)) throw new IllegalArgumentException("Invalid arithmetic schema");
                    output=new NumberOutput(registry.arithmetic.execute(context,input));summary="bounded_decimal_result";
                }
                case ToolPayload.NAME -> {
                    if(!(selection.arguments() instanceof TypedToolRegistry.Followup input)) throw new IllegalArgumentException("Invalid action schema");
                    var proposal=registry.followup.execute(context,input);
                    proposedAt=proposal.createdAt();status=proposal.status().name();
                    approval=proposal.decision()==null?"PENDING_APPROVAL":proposal.decision().decision();failure=proposal.failureCode();
                    output=new ActionOutput(proposal.id(),proposal.status(),proposal.taskId(),failure);
                    states=switch(proposal.status()) {
                        case PENDING_APPROVAL -> List.of("PROPOSED","VALIDATED","APPROVAL_PENDING");
                        case APPROVED -> List.of("PROPOSED","VALIDATED","APPROVAL_PENDING","APPROVED");
                        case REJECTED -> List.of("PROPOSED","VALIDATED","APPROVAL_PENDING","REJECTED");
                        case EXECUTING -> List.of("PROPOSED","VALIDATED","APPROVAL_PENDING","APPROVED","EXECUTING");
                        case SUCCEEDED,FAILED -> List.of("PROPOSED","VALIDATED","APPROVAL_PENDING","APPROVED","EXECUTING",status);
                    };
                    summary=proposal.taskId()==null?"no_task_created":"task_id="+proposal.taskId();
                }
                default -> throw new ToolFailure("unsupported_tool_or_version",400);
            }
            var trace=new Trace(selection.toolId(),selection.toolVersion(),trusted.correlation(),selection.requestId(),trusted.agent(),
                trusted.correlation(),proposedAt,"VALIDATED",approval,states,status,(System.nanoTime()-started)/1_000_000.0,
                failure,failure==null?"NONE":"PERMANENT",summary,selection.arguments());
            audit(trusted,selection,trace.status(),trace.failureCode(),trace.durationMs());
            return new Result(definition,selection.arguments(),trace,output);
        } catch(RuntimeException failure) {
            audit(trusted,selection,"FAILED",failure instanceof ToolFailure known?known.code():"tool_call_failed",
                (System.nanoTime()-started)/1_000_000.0);
            throw failure;
        }
    }
    private static void audit(TypedToolRegistry.Context c,Selection s,String status,String code,double duration) {
        // No arguments, queries, operands, passages, outputs, credentials or exception bodies in telemetry.
        org.slf4j.LoggerFactory.getLogger(ToolCalls.class).info(
            "tool_call tool_id={} tool_version={} run_id={} request_id={} correlation_id={} agent_id={} status={} failure_code={} duration_ms={}",
            s.toolId(),s.toolVersion(),c.correlation(),s.requestId(),c.correlation(),c.agent(),status,code,duration);
    }
}
