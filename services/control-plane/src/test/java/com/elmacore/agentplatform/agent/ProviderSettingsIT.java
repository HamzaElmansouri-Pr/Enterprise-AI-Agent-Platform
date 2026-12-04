package com.elmacore.agentplatform.agent;

import com.elmacore.agentplatform.providers.application.ProviderSettings;
import com.elmacore.agentplatform.identity.infrastructure.JwtTokens;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;
import static com.elmacore.agentplatform.agent.ProviderTestDatabase.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"logging.level.org.springframework.web=DEBUG","EXECUTION_PROVIDER=gemini"}) @AutoConfigureMockMvc @Testcontainers @ExtendWith(OutputCaptureExtension.class)
class ProviderSettingsIT {
    @Container static final PostgreSQLContainer DB=container();
    static final Path MASTER=master();
    static Path master(){try{var p=Files.createTempFile("provider-master-test-",".secret",PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));byte[] b=new byte[32];new java.security.SecureRandom().nextBytes(b);Files.writeString(p,Base64.getEncoder().encodeToString(b));return p;}catch(Exception e){throw new IllegalStateException("Test master unavailable");}}
    @DynamicPropertySource static void properties(DynamicPropertyRegistry p){configure(DB,p);p.add("PROVIDER_MASTER_KEY_FILE",MASTER::toString);}
    @Autowired MockMvc mvc;@Autowired JwtTokens tokens;@Autowired ProviderSettings settings;
    @Autowired com.elmacore.agentplatform.execution.application.ExecutionCredentials credentials;
    static final String KEY="synthetic-tenant-credential-123456789";
    String path(UUID t){return "/api/v1/tenants/"+t+"/settings/provider";}
    String bearer(UUID u){return "Bearer "+tokens.issue(u);}
    @BeforeEach void seed()throws Exception {
        try(var c=admin(DB);var s=c.createStatement()) {
            s.execute("TRUNCATE platform.provider_credentials,platform.conversation_turns,platform.conversations,platform.tenant_access_audit,platform.tenant_invitations,platform.admissions_followup_tasks,platform.tool_approval_decisions,platform.tool_proposals,platform.agent_runs,platform.agent_run_daily_quota,platform.knowledge_chunks,platform.agent_documents,platform.knowledge_content,platform.knowledge_documents,platform.agent_configurations,platform.tenant_memberships,platform.users,platform.tenants");
            try(var p=c.prepareStatement("INSERT INTO platform.tenants(id,name) VALUES(?,'A'),(?,'B')")){p.setObject(1,A);p.setObject(2,B);p.executeUpdate();}
            for(UUID u:List.of(OWNER,ADMIN,MEMBER,B_OWNER)) {
                try(var p=c.prepareStatement("INSERT INTO platform.users(id,email,password_hash) VALUES(?,?,'$argon2id$test-only-unused')")){p.setObject(1,u);p.setString(2,"u"+u+"@example.test");p.executeUpdate();}
            }
            for(var row:List.of(new Object[]{OWNER,A,"OWNER"},new Object[]{ADMIN,A,"ADMIN"},new Object[]{MEMBER,A,"MEMBER"},new Object[]{B_OWNER,B,"OWNER"})) {
                try(var p=c.prepareStatement("INSERT INTO platform.tenant_memberships(user_id,tenant_id,role) VALUES(?,?,?)")){p.setObject(1,row[0]);p.setObject(2,row[1]);p.setString(3,(String)row[2]);p.executeUpdate();}
            }
        }
    }
    @AfterAll static void cleanup()throws Exception{deleteKeys();Files.deleteIfExists(MASTER);}
    @Test void managersReplaceAndRemoveWithoutReturningOrLoggingKeys(CapturedOutput logs)throws Exception {
        mvc.perform(get(path(A)).header("Authorization",bearer(OWNER))).andExpect(status().isOk()).andExpect(jsonPath("$.configured").value(false));
        for(UUID u:List.of(OWNER,ADMIN)) {
            String body=mvc.perform(put(path(A)).header("Authorization",bearer(u)).contentType("application/json").content("{\"apiKey\":\""+KEY+"\"}")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.configured").value(true)).andExpect(jsonPath("$.storageAvailable").value(true)).andReturn().getResponse().getContentAsString();
            assertThat(body).doesNotContain(KEY,"ciphertext","nonce");
        }
        assertThat(credentials.forTenant(MEMBER,A)).isEqualTo(KEY);
        try(var c=admin(DB);var s=c.createStatement();var r=s.executeQuery("SELECT encode(ciphertext,'escape'),octet_length(nonce) FROM platform.provider_credentials")){assertThat(r.next()).isTrue();assertThat(r.getString(1)).doesNotContain(KEY);assertThat(r.getInt(2)).isEqualTo(12);}
        mvc.perform(delete(path(A)).header("Authorization",bearer(ADMIN))).andExpect(status().isOk()).andExpect(jsonPath("$.configured").value(false));
        assertThatThrownBy(()->settings.forExecution(OWNER,A)).hasMessage("MODEL_UNAVAILABLE");
        assertThat(logs.getAll()).doesNotContain(KEY);
    }
    @Test void membersOutsidersAndRevokedUsersCannotManage()throws Exception {
        for(UUID u:List.of(MEMBER,B_OWNER)) {
            mvc.perform(get(path(A)).header("Authorization",bearer(u))).andExpect(status().isForbidden());
            mvc.perform(put(path(A)).header("Authorization",bearer(u)).contentType("application/json").content("{\"apiKey\":\""+KEY+"\"}")).andExpect(status().isForbidden());
            mvc.perform(delete(path(A)).header("Authorization",bearer(u))).andExpect(status().isForbidden());
        }
        mvc.perform(get(path(A))).andExpect(status().isUnauthorized());
        String jwt=bearer(ADMIN);
        try(var c=admin(DB);var s=c.createStatement()){s.execute("DELETE FROM platform.tenant_memberships WHERE user_id='"+ADMIN+"'");}
        mvc.perform(get(path(A)).header("Authorization",jwt)).andExpect(status().isForbidden());
    }
    @Test void ciphertextRlsBlocksCrossTenantReadsAndSubstitution()throws Exception {
        settings.save(OWNER,A,KEY);settings.save(B_OWNER,B,KEY+"other");
        assertThat(credentials.forTenant(OWNER,A)).isEqualTo(KEY);
        assertThat(credentials.forTenant(B_OWNER,B)).isEqualTo(KEY+"other");
        try(var c=java.sql.DriverManager.getConnection(DB.getJdbcUrl(),"eaap_runtime",RUNTIME);var s=c.createStatement()){
            try(var r=s.executeQuery("SELECT count(*) FROM platform.provider_credentials")){r.next();assertThat(r.getInt(1)).isZero();}
            c.setAutoCommit(false);s.execute("SELECT set_config('app.tenant_id','"+A+"',true)");
            try(var r=s.executeQuery("SELECT count(*) FROM platform.provider_credentials")){r.next();assertThat(r.getInt(1)).isEqualTo(1);}
            assertThat(s.executeUpdate("UPDATE platform.provider_credentials SET ciphertext=decode('00','hex') WHERE tenant_id='"+B+"'")).isZero();c.rollback();
        }
        assertThatThrownBy(()->settings.forExecution(OWNER,B)).isInstanceOf(com.elmacore.agentplatform.identity.application.IdentityFailure.class);
        try(var c=admin(DB);var s=c.createStatement()){s.execute("UPDATE platform.provider_credentials SET ciphertext=overlay(ciphertext placing decode('00','hex') from 1 for 1) WHERE tenant_id='"+A+"'");}
        assertThatThrownBy(()->settings.forExecution(OWNER,A)).hasMessage("MODEL_UNAVAILABLE");
    }
    @Test void independentDatabaseRestoreRequiresTheSeparateMasterKey() throws Exception {
        settings.save(OWNER,A,KEY);
        var exported=DB.execInContainer("pg_dump","-U",DB.getUsername(),"-d",DB.getDatabaseName(),"-Fc","--data-only","-t","platform.provider_credentials","-f","/dev/shm/provider.dump");
        assertThat(exported.getExitCode()).isZero();
        // Docker archive-copy does not reliably expose mounted tmpfs files. Transfer
        // this synthetic ciphertext-only fixture as bounded base64 through exec.
        var encoded=DB.execInContainer("base64","/dev/shm/provider.dump");
        assertThat(encoded.getExitCode()).isZero();assertThat(encoded.getStdout().length()).isLessThan(100000);
        byte[] archive=Base64.getMimeDecoder().decode(encoded.getStdout());
        assertThat(archive.length).isLessThan(65537);
        try(var restored=container()) {
            restored.start();
            org.flywaydb.core.Flyway.configure().dataSource(restored.getJdbcUrl(),"eaap_migration",MIGRATION).schemas("platform").defaultSchema("platform").createSchemas(false).load().migrate();
            try(var c=admin(restored);var p=c.prepareStatement("INSERT INTO platform.tenants(id,name) VALUES(?,'restored synthetic tenant')")){p.setObject(1,A);p.executeUpdate();}
            try(var c=admin(restored);var p=c.prepareStatement("INSERT INTO platform.users(id,email,password_hash) VALUES(?,'restored@example.test','$argon2id$test-only-unused')")){p.setObject(1,OWNER);p.executeUpdate();}
            String transfer="printf '%s' '"+Base64.getEncoder().encodeToString(archive)+"' | base64 -d > /dev/shm/provider.dump";
            assertThat(restored.execInContainer("sh","-c",transfer).getExitCode()).isZero();
            var result=restored.execInContainer("pg_restore","--exit-on-error","-U",restored.getUsername(),"-d",restored.getDatabaseName(),"/dev/shm/provider.dump");
            assertThat(result.getExitCode()).isZero();
            try(var a=admin(DB);var b=admin(restored);var sa=a.createStatement();var sb=b.createStatement();var ra=sa.executeQuery("SELECT system_identifier FROM pg_control_system()");var rb=sb.executeQuery("SELECT system_identifier FROM pg_control_system()")){
                ra.next();rb.next();assertThat(ra.getString(1)).isNotEqualTo(rb.getString(1));
            }
            try(var connection=java.sql.DriverManager.getConnection(restored.getJdbcUrl(),"eaap_runtime",RUNTIME)) {
                connection.setAutoCommit(false);
                try(var p=connection.prepareStatement("SELECT set_config('app.tenant_id',?,true)")){p.setString(1,A.toString());p.execute();}
                var dataSource=new org.springframework.jdbc.datasource.SingleConnectionDataSource(connection,true);
                byte[] master=Base64.getDecoder().decode(Files.readString(MASTER).strip());
                var recovered=new com.elmacore.agentplatform.providers.infrastructure.JdbcProviderCredentialStore(dataSource,new com.elmacore.agentplatform.providers.infrastructure.ProviderKeyCipher(master));
                assertThat(recovered.credential(A).value()).isEqualTo(KEY);
                var lost=new com.elmacore.agentplatform.providers.infrastructure.JdbcProviderCredentialStore(dataSource,null);
                assertThatThrownBy(()->lost.credential(A)).hasMessage("PROVIDER_SETTINGS_UNAVAILABLE");
                Arrays.fill(master,(byte)0);connection.rollback();
            }
        } finally {Arrays.fill(archive,(byte)0);DB.execInContainer("rm","-f","/dev/shm/provider.dump");}
    }
    @Test void malformedInputsNeverEchoCredentials(CapturedOutput logs)throws Exception {
        for(String body:List.of("{}","{\"apiKey\":\"short\"}","{\"apiKey\":\""+KEY+"\",\"tenantId\":\""+B+"\"}","{\"apiKey\":\""+KEY+"\",\"apiKey\":\"other\"}",KEY)) {
            var r=mvc.perform(put(path(A)).header("Authorization",bearer(OWNER)).contentType("application/json").content(body)).andExpect(status().isBadRequest()).andReturn();assertThat(r.getResponse().getContentAsString()).doesNotContain(KEY);
        }
        assertThat(logs.getAll()).doesNotContain(KEY);
    }
}
