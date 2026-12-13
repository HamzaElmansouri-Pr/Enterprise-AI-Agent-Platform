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

// The demo runner supplies a temporary real Python runtime; ordinary Java CI has no Python venv.
@org.junit.jupiter.api.condition.EnabledIfSystemProperty(named="multi.agent.runtime",matches="http://127[.]0[.]0[.]1:[0-9]+")
@Testcontainers
@SpringBootTest
@AutoConfigureMockMvc
@Import(MultiAgentDemoIT.OfflineEmbeddings.class)
class MultiAgentDemoIT {
    @Container static final PostgreSQLContainer DB=container();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry props) {configure(DB,props);props.add("EXECUTION_RUNTIME_URL",()->System.getProperty("multi.agent.runtime","http://127.0.0.1:8000"));props.add("EXECUTION_INTERNAL_SECRET",()->System.getenv("EXECUTION_INTERNAL_SECRET"));}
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
            mapper.readTree(java.nio.file.Files.readString(java.nio.file.Path.of("../../evaluation/datasets/multi-agent-v1/admissions.json"))).path("text").asText().getBytes(StandardCharsets.UTF_8)),AGENT_A).id();
        knowledge.upload(B_OWNER,B,new Upload("other.txt","text/plain","Synthetic registration foreign tenant.".getBytes(StandardCharsets.UTF_8)),AGENT_B);
        knowledge.upload(OWNER,A,new Upload("unassociated.txt","text/plain","Synthetic registration unassociated.".getBytes(StandardCharsets.UTF_8)),null);
        while(processor.processNext()) {}
    }
    String route(UUID tenant,UUID agent){return "/api/v1/tenants/"+tenant+"/agents/"+agent+"/multi-agent-demo";}
    ResultActions call(UUID user,UUID tenant,UUID agent,Object body)throws Exception {
        return mvc.perform(post(route(tenant,agent)).header("Authorization","Bearer "+tokens.issue(user))
            .contentType("application/json").content(mapper.writeValueAsBytes(body)));
    }
    Map<String,Object> input(){return Map.of("question","What are the admission requirements and registration costs, and what should an applicant prepare?");}
    @Test void realPythonGraphConsumesAuthorizedDenseToolResultsAndReturnsCitedReadOnlyAnswer()throws Exception {
        var response=call(MEMBER,A,AGENT_A,input()).andExpect(status().isOk())
            .andExpect(jsonPath("$.workflow.mode").value("DETERMINISTIC"))
            .andExpect(jsonPath("$.workflow.complete").value(true))
            .andExpect(jsonPath("$.workflow.reviewerFeedback.verdict").value("PASS"))
            .andExpect(jsonPath("$.workflow.revisionCount").value(0))
            .andExpect(jsonPath("$.workflow.trace[0].role").value("Researcher"))
            .andExpect(jsonPath("$.workflow.trace[1].role").value("Analyst"))
            .andExpect(jsonPath("$.workflow.trace[2].role").value("Reviewer"))
            .andExpect(jsonPath("$.workflow.sourceIds[0]").value("S1"))
            .andExpect(jsonPath("$.citations.S1.documentId").value(document.toString())).andReturn().getResponse().getContentAsString();
        var answer=mapper.readTree(response).path("workflow").path("finalAnswer").asText();
        assertThat(answer).contains("passport","250 per applicant","original documents","[S1]")
            .doesNotContain("execute a business action","foreign tenant","unassociated");
        assertThat(gateway.list(OWNER,A,0,20).items()).isEmpty();
        assertThat(gateway.tasks(OWNER,A,0,20).items()).isEmpty();
        if(System.getProperty("demo.report")!=null)java.nio.file.Files.writeString(java.nio.file.Path.of(System.getProperty("demo.report")),
            mapper.writerWithDefaultPrettyPrinter().writeValueAsString(mapper.readTree(response))+"\n");
    }
    @Test void rejectsUnauthorizedScopesAndForgedInputs()throws Exception {
        mvc.perform(post(route(A,AGENT_A)).contentType("application/json").content(mapper.writeValueAsBytes(input()))).andExpect(status().isUnauthorized());
        call(OUTSIDER,A,AGENT_A,input()).andExpect(status().isForbidden());
        call(OWNER,B,AGENT_B,input()).andExpect(status().isForbidden());
        call(OWNER,A,AGENT_B,input()).andExpect(status().isNotFound());
        call(OWNER,A,ARCHIVED_A,input()).andExpect(status().isConflict());
        for(var forged:List.of(Map.of("question","x","passages",List.of()),Map.of("question","x","mode","REAL_MODEL"),Map.of("question","x","tenantId",B.toString()),Map.of("question",42),Map.of("question"," "),Map.of("question","x".repeat(4097))))
            call(OWNER,A,AGENT_A,forged).andExpect(status().isBadRequest());
        try(var c=admin(DB);var st=c.createStatement()){st.execute("DELETE FROM platform.tenant_memberships WHERE user_id='"+OWNER+"'");}
        call(OWNER,A,AGENT_A,input()).andExpect(status().isForbidden());
    }
    @Test void noAssociatedEvidenceReturnsIncompleteAfterOneRevision()throws Exception {
        knowledge.associate(OWNER,A,document,AGENT_A,true);
        call(OWNER,A,AGENT_A,input()).andExpect(status().isOk())
            .andExpect(jsonPath("$.workflow.complete").value(false))
            .andExpect(jsonPath("$.workflow.reviewerFeedback.verdict").value("NEEDS_REVISION"))
            .andExpect(jsonPath("$.workflow.revisionCount").value(1))
            .andExpect(jsonPath("$.workflow.trace.length()").value(5))
            .andExpect(jsonPath("$.workflow.sourceIds.length()").value(0));
        assertThat(gateway.tasks(OWNER,A,0,20).items()).isEmpty();
    }
    @TestConfiguration(proxyBeanMethods=false) static class OfflineEmbeddings {
        @Bean @Primary Embeddings fixtureEmbeddings(){return (kind,texts)->texts.stream().map(text->{
            var vector=new ArrayList<Double>(Collections.nCopies(384,0.0));vector.set(0,1.0);
            return new EmbeddingVector(EmbeddingVector.MODEL,vector);
        }).toList();}
    }
}
