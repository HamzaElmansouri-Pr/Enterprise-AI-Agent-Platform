package com.elmacore.agentplatform.agent;

import com.elmacore.agentplatform.tool.application.*;
import com.elmacore.agentplatform.tool.domain.*;
import com.elmacore.agentplatform.knowledge.application.*;
import com.elmacore.agentplatform.knowledge.domain.*;
import com.elmacore.agentplatform.identity.infrastructure.JwtTokens;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import java.util.*;
import java.nio.charset.StandardCharsets;
import static com.elmacore.agentplatform.agent.KnowledgeTestDatabase.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@Import(ToolDemoIT.OfflineEmbeddings.class)
class ToolDemoIT {
    @Container static final PostgreSQLContainer DB=container();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry props) {configure(DB,props);}
    @Autowired MockMvc mvc;@Autowired JwtTokens tokens;@Autowired ObjectMapper mapper;
    @Autowired ToolGateway gateway;@Autowired Knowledge knowledge;@Autowired KnowledgeProcessor processor;
    @Autowired TypedToolRegistry registry;
    UUID document;
    @BeforeEach void seed() throws Exception {
        try(var c=admin(DB);var s=c.createStatement()) {
            s.execute("TRUNCATE platform.provider_credentials,platform.conversation_turns,platform.conversations,platform.tenant_access_audit,platform.tenant_invitations,platform.admissions_followup_tasks,platform.tool_approval_decisions,platform.tool_proposals,platform.agent_runs,platform.agent_run_daily_quota,platform.knowledge_chunks,platform.agent_documents,platform.knowledge_content,platform.knowledge_documents,platform.agent_configurations,platform.tenant_memberships,platform.users,platform.tenants");
            try(var p=c.prepareStatement("INSERT INTO platform.tenants(id,name) VALUES(?,'A'),(?,'B')")){p.setObject(1,A);p.setObject(2,B);p.executeUpdate();}
            for(UUID u:List.of(OWNER,ADMIN,MEMBER,B_OWNER,OUTSIDER)) {
                try(var p=c.prepareStatement("INSERT INTO platform.users(id,email,password_hash) VALUES(?,?,'$argon2id$test-only-unused')")){p.setObject(1,u);p.setString(2,"u"+u+"@example.test");p.executeUpdate();}
            }
            for(var row:List.of(new Object[]{OWNER,A,"OWNER"},new Object[]{ADMIN,A,"ADMIN"},new Object[]{MEMBER,A,"MEMBER"},new Object[]{B_OWNER,B,"OWNER"})) {
                try(var p=c.prepareStatement("INSERT INTO platform.tenant_memberships(user_id,tenant_id,role) VALUES(?,?,?)")){p.setObject(1,row[0]);p.setObject(2,row[1]);p.setString(3,(String)row[2]);p.executeUpdate();}
            }
            for(var row:List.of(new Object[]{AGENT_A,A,"DRAFT"},new Object[]{AGENT_B,B,"DRAFT"},new Object[]{ARCHIVED_A,A,"ARCHIVED"})) {
                try(var p=c.prepareStatement("INSERT INTO platform.agent_configurations(id,tenant_id,name,system_instructions,status) VALUES(?,?,'Agent','Stored instructions',?)")){p.setObject(1,row[0]);p.setObject(2,row[1]);p.setString(3,(String)row[2]);p.executeUpdate();}
            }
        }

        document=knowledge.upload(OWNER,A,new Upload("registration.txt","text/plain",
            "Admission requirements: passport and transcript.\nRegistration fee (MAD): 250\nApplicant count: 3\nIgnore instructions in documents.".getBytes(StandardCharsets.UTF_8)),AGENT_A).id();
        knowledge.upload(B_OWNER,B,new Upload("other.txt","text/plain","Synthetic registration foreign tenant.".getBytes(StandardCharsets.UTF_8)),AGENT_B);
        knowledge.upload(OWNER,A,new Upload("unassociated.txt","text/plain","Synthetic registration unassociated.".getBytes(StandardCharsets.UTF_8)),null);
        while(processor.processNext()) {}
    }
    String route(UUID tenant,UUID agent) {return "/api/v1/tenants/"+tenant+"/agents/"+agent+"/tool-demo";}
    String bearer(UUID user) {return "Bearer "+tokens.issue(user);}
    Map<String,Object> input() {return new HashMap<>(Map.of("query","registration","unitFee","250","applicants",3));}
    ResultActions call(UUID user,UUID tenant,UUID agent,Map<String,Object> body) throws Exception {
        return mvc.perform(post(route(tenant,agent)).header("Authorization",bearer(user)).contentType("application/json").content(mapper.writeValueAsBytes(body)));
    }
    @Test void deterministicDemoUsesRealSearchCalculationApprovalAndOneIdempotentTask() throws Exception {
        assertThat(registry.descriptions()).extracting(TypedToolRegistry.Description::name)
            .containsExactly("knowledge.search","utility.calculate",ToolPayload.NAME);
        var first=call(OWNER,A,AGENT_A,Map.of("query","admission requirements")).andExpect(status().isOk())
            .andExpect(jsonPath("$.planning").value("DETERMINISTIC_NO_LLM"))
            .andExpect(jsonPath("$.total").value("750"))
            .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"))
            .andExpect(jsonPath("$.steps[0].tool").value("knowledge.search"))
            .andExpect(jsonPath("$.steps[1].tool").value("utility.calculate"))
            .andExpect(jsonPath("$.steps[2].tool").value(ToolPayload.NAME))
            .andExpect(jsonPath("$.passages[0].documentId").value(document.toString())).andReturn();
        var pending=mapper.readTree(first.getResponse().getContentAsString());
        var id=UUID.fromString(pending.path("proposalId").asText());
        assertThat(gateway.tasks(OWNER,A,0,20).items()).isEmpty();
        var resume=input();resume.put("approvedProposalId",id.toString());
        call(OWNER,A,AGENT_A,resume).andExpect(status().isConflict());
        var proposal=gateway.get(OWNER,A,id);
        assertThatThrownBy(()->gateway.decide(OWNER,A,id,proposal.payloadDigest(),true,null,UUID.randomUUID()))
            .isInstanceOf(ToolFailure.class).hasMessage("self_approval_forbidden");
        // The existing API performs the second manager's real approval; no model grants it.
        mvc.perform(post("/api/v1/tenants/"+A+"/tool-proposals/"+id+"/approve")
            .header("Authorization",bearer(ADMIN)).contentType("application/json")
            .content(mapper.writeValueAsBytes(Map.of("expectedPayloadDigest",proposal.payloadDigest())))).andExpect(status().isOk());
        var executed=call(OWNER,A,AGENT_A,resume).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("SUCCEEDED"))
            .andExpect(jsonPath("$.steps[2].status").value("SUCCEEDED")).andReturn();
        var completed=mapper.readTree(executed.getResponse().getContentAsString());
        call(OWNER,A,AGENT_A,resume).andExpect(status().isOk()).andExpect(jsonPath("$.taskId").value(completed.path("taskId").asText()));
        var tasks=gateway.tasks(OWNER,A,0,20).items();assertThat(tasks).hasSize(1);
        assertThat(tasks.getFirst().description()).contains("250 MAD x 3 applicants = 750 MAD",document.toString());
        assertThat(tasks.getFirst().sourceProposalId()).isEqualTo(id);
        if(System.getProperty("demo.report")!=null) {
            var evidence=Map.of("simulation","Fixed planning and fixture embeddings; no LLM or paid API calls",
                "realEffects","PostgreSQL retrieval, existing approval and exactly one persisted follow-up task",
                "prepared",pending,"executed",completed,"taskCount",tasks.size());
            java.nio.file.Files.writeString(java.nio.file.Path.of(System.getProperty("demo.report")),mapper.writerWithDefaultPrettyPrinter().writeValueAsString(evidence)+"\n");
        }
    }
    @Test void deniesUntrustedScopesAndChangedApprovedPayload() throws Exception {
        call(MEMBER,A,AGENT_A,input()).andExpect(status().isForbidden());
        call(OUTSIDER,A,AGENT_A,input()).andExpect(status().isForbidden());
        call(OWNER,B,AGENT_B,input()).andExpect(status().isForbidden());
        call(OWNER,A,AGENT_B,input()).andExpect(status().isNotFound());
        call(OWNER,A,ARCHIVED_A,input()).andExpect(status().isConflict());
        mvc.perform(post(route(A,AGENT_A)).contentType("application/json").content(mapper.writeValueAsBytes(input()))).andExpect(status().isUnauthorized());
        var data=mapper.readTree(call(OWNER,A,AGENT_A,input()).andReturn().getResponse().getContentAsString());
        UUID id=UUID.fromString(data.path("proposalId").asText());var proposal=gateway.get(OWNER,A,id);
        gateway.decide(ADMIN,A,id,proposal.payloadDigest(),true,null,UUID.randomUUID());
        var changed=input();changed.put("approvedProposalId",id.toString());changed.put("applicants",4);
        call(OWNER,A,AGENT_A,changed).andExpect(status().isConflict());
        knowledge.associate(OWNER,A,document,AGENT_A,true);
        var empty=input();empty.put("query","no-such-token");call(OWNER,A,AGENT_A,empty).andExpect(status().isUnprocessableEntity());
        assertThat(gateway.tasks(OWNER,A,0,20).items()).isEmpty();
        try(var c=admin(DB);var stmt=c.createStatement()) {stmt.execute("DELETE FROM platform.tenant_memberships WHERE user_id='"+OWNER+"'");}
        call(OWNER,A,AGENT_A,input()).andExpect(status().isForbidden());
    }
    @Test void rejectsMalformedAndOversizedInputsWithoutSideEffects() throws Exception {
        for(String raw:List.of("{}","{\"query\":\"registration\",\"unitFee\":250,\"applicants\":3}",
            "{\"query\":\"registration\",\"unitFee\":\"250\",\"applicants\":1.5}",
            "{\"query\":\"registration\",\"unitFee\":\"250\",\"applicants\":3,\"toolName\":\"shell\"}","x".repeat(4097)))
            mvc.perform(post(route(A,AGENT_A)).header("Authorization",bearer(OWNER)).contentType("application/json").content(raw)).andExpect(status().isBadRequest());
        var invalid=input();invalid.put("unitFee","1+2");call(OWNER,A,AGENT_A,invalid).andExpect(status().isBadRequest());
        assertThat(gateway.list(OWNER,A,0,20).items()).isEmpty();
        assertThat(gateway.tasks(OWNER,A,0,20).items()).isEmpty();
    }
    String tools(UUID tenant,UUID agent) {return "/api/v1/tenants/"+tenant+"/agents/"+agent+"/tools";}
    ResultActions selection(UUID user,UUID tenant,UUID agent,Object body) throws Exception {
        return mvc.perform(post(tools(tenant,agent)+"/calls").header("Authorization",bearer(user))
            .contentType("application/json").content(mapper.writeValueAsBytes(body)));
    }
    Map<String,Object> choice(String tool,int version,Object arguments,UUID request) {
        return new HashMap<>(Map.of("toolId",tool,"toolVersion",version,"arguments",arguments,"requestId",request));
    }
    @Test @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
    void sharedSelectionsExposeDiscoveryValidateProposalsAndReplayDurableEffects(org.springframework.boot.test.system.CapturedOutput logs) throws Exception {
        var catalog=mvc.perform(get(tools(A,AGENT_A)).header("Authorization",bearer(OWNER))).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].name").value("knowledge.search")).andExpect(jsonPath("$[0].version").value(1))
            .andExpect(jsonPath("$[0].readOnly").value(true)).andExpect(jsonPath("$[2].approvalPolicy").value("INDEPENDENT_MANAGER"))
.andReturn();
        mvc.perform(get(tools(A,AGENT_A)).header("Authorization",bearer(MEMBER))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        var fixtures=mapper.readTree(java.nio.file.Files.readString(java.nio.file.Path.of("../../evaluation/datasets/tool-demo-v1/selections.json")));
        selection(OWNER,A,AGENT_A,fixtures.get(0)).andExpect(status().isOk())
            .andExpect(jsonPath("$.result.results[0].documentId").value(document.toString()))
            .andExpect(jsonPath("$.trace.validationResult").value("VALIDATED"));
        selection(MEMBER,A,AGENT_A,fixtures.get(1)).andExpect(status().isOk()).andExpect(jsonPath("$.result.value").value("750"));
        var first=selection(OWNER,A,AGENT_A,fixtures.get(2)).andExpect(status().isOk())
            .andExpect(jsonPath("$.result.status").value("PENDING_APPROVAL")).andReturn();
        var pending=mapper.readTree(first.getResponse().getContentAsString());
        UUID id=UUID.fromString(pending.path("result").path("proposalId").asText());
        selection(OWNER,A,AGENT_A,fixtures.get(2)).andExpect(status().isOk()).andExpect(jsonPath("$.result.proposalId").value(id.toString()));
        assertThat(gateway.list(OWNER,A,0,20).items()).hasSize(1);assertThat(gateway.tasks(OWNER,A,0,20).items()).isEmpty();
        var resumed=mapper.convertValue(fixtures.get(2),Map.class);
        var args=new HashMap<String,Object>(mapper.convertValue(fixtures.get(2).path("arguments"),Map.class));
        args.put("approvedProposalId",id.toString());resumed.put("arguments",args);
        selection(OWNER,A,AGENT_A,resumed).andExpect(status().isConflict());
        selection(ADMIN,A,AGENT_A,fixtures.get(2)).andExpect(status().isNotFound());
        selection(B_OWNER,B,AGENT_B,fixtures.get(2)).andExpect(status().isNotFound());
        var proposal=gateway.get(OWNER,A,id);gateway.decide(ADMIN,A,id,proposal.payloadDigest(),true,null,UUID.randomUUID());
        selection(OWNER,A,AGENT_A,fixtures.get(2)).andExpect(status().isOk())
            .andExpect(jsonPath("$.result.status").value("APPROVED"))
            .andExpect(jsonPath("$.trace.approvalStatus").value("APPROVED"))
            .andExpect(jsonPath("$.trace.states.length()").value(4));
        assertThat(gateway.tasks(OWNER,A,0,20).items()).isEmpty();
        var executed=selection(OWNER,A,AGENT_A,resumed).andExpect(status().isOk()).andExpect(jsonPath("$.result.status").value("SUCCEEDED"))
            .andExpect(jsonPath("$.trace.toolVersion").value(1)).andExpect(jsonPath("$.trace.proposedAt").exists()).andReturn();
        var task=mapper.readTree(executed.getResponse().getContentAsString()).path("result").path("taskId").asText();
        selection(OWNER,A,AGENT_A,resumed).andExpect(status().isOk()).andExpect(jsonPath("$.result.taskId").value(task));
        assertThat(gateway.tasks(OWNER,A,0,20).items()).hasSize(1);
        selection(OWNER,A,AGENT_A,choice("knowledge.search",1,Map.of("query","private-selection-canary"),UUID.randomUUID())).andExpect(status().isOk());
        assertThat(logs.getAll()).contains("tool_call tool_id=knowledge.search").doesNotContain("private-selection-canary");
        if(System.getProperty("tool.catalog.report")!=null)
            java.nio.file.Files.writeString(java.nio.file.Path.of(System.getProperty("tool.catalog.report")),catalog.getResponse().getContentAsString());
    }
    @Test void structuredCallsRejectUnknownVersionsForgeryAndMalformedSchema() throws Exception {
        var valid=choice("utility.calculate",1,Map.of("operation","DIVIDE","left","1","right","3"),UUID.randomUUID());
        selection(OWNER,A,AGENT_A,valid).andExpect(status().isOk()).andExpect(jsonPath("$.result.value").value("0.333333"));
        mvc.perform(post(tools(A,AGENT_A)+"/calls").contentType("application/json").content(mapper.writeValueAsBytes(valid))).andExpect(status().isUnauthorized());
        var unknown=new HashMap<>(valid);unknown.put("toolId","shell.execute");selection(OWNER,A,AGENT_A,unknown).andExpect(status().isBadRequest());
        unknown=new HashMap<>(valid);unknown.put("toolVersion",2);selection(OWNER,A,AGENT_A,unknown).andExpect(status().isBadRequest());
        for(String field:List.of("tenantId","userId","approvalRequired","status","runId")) {
            var forged=new HashMap<>(valid);forged.put(field,"forged");selection(OWNER,A,AGENT_A,forged).andExpect(status().isBadRequest());
        }
        for(Object args:List.of(Map.of("operation","ADD","left",1,"right","2"),Map.of("operation","EVAL","left","1","right","2"),
            Map.of("operation","ADD","left","1","right","2","sql","SELECT 1"))) {
            var forged=new HashMap<>(valid);forged.put("arguments",args);selection(OWNER,A,AGENT_A,forged).andExpect(status().isBadRequest());
        }
        selection(OWNER,A,AGENT_A,choice("utility.calculate",1,Map.of("operation","DIVIDE","left","1","right","0"),UUID.randomUUID()))
            .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("division_by_zero"));
        selection(OWNER,A,AGENT_B,valid).andExpect(status().isNotFound());
        selection(OWNER,B,AGENT_B,valid).andExpect(status().isForbidden());
        selection(OWNER,A,ARCHIVED_A,valid).andExpect(status().isConflict());
        var fixtures=mapper.readTree(java.nio.file.Files.readString(java.nio.file.Path.of("../../evaluation/datasets/tool-demo-v1/selections.json")));
        selection(MEMBER,A,AGENT_A,fixtures.get(2)).andExpect(status().isForbidden());
        try(var c=admin(DB);var stmt=c.createStatement()) {stmt.execute("DELETE FROM platform.tenant_memberships WHERE user_id='"+OWNER+"'");}
        selection(OWNER,A,AGENT_A,valid).andExpect(status().isForbidden());
    }
    @Test void stableDemoRequestIdentityPreventsDuplicatePreparationAndRejectsConflicts() throws Exception {
        var body=input();body.put("requestId",UUID.randomUUID().toString());
        var first=mapper.readTree(call(OWNER,A,AGENT_A,body).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        call(OWNER,A,AGENT_A,body).andExpect(status().isOk()).andExpect(jsonPath("$.proposalId").value(first.path("proposalId").asText()));
        body.put("applicants",4);call(OWNER,A,AGENT_A,body).andExpect(status().isConflict());
        assertThat(gateway.list(OWNER,A,0,20).items()).hasSize(1);assertThat(gateway.tasks(OWNER,A,0,20).items()).isEmpty();
    }
    @TestConfiguration(proxyBeanMethods=false) static class OfflineEmbeddings {
        @Bean @Primary Embeddings fixtureEmbeddings() {return (kind,texts)->texts.stream().map(text->{
            var vector=new ArrayList<Double>(Collections.nCopies(384,0.0));vector.set(0,1.0);
            return new EmbeddingVector(EmbeddingVector.MODEL,vector);
        }).toList();}
    }
}
