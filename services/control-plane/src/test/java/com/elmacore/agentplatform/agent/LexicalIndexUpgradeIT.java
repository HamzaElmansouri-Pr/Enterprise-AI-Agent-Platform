package com.elmacore.agentplatform.agent;

import com.elmacore.agentplatform.knowledge.domain.EmbeddingVector;
import com.elmacore.agentplatform.infrastructure.persistence.PostgresTenantContext;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import java.util.*;
import java.sql.*;
import static com.elmacore.agentplatform.agent.KnowledgeTestDatabase.*;
import static org.assertj.core.api.Assertions.*;

@Testcontainers
class LexicalIndexUpgradeIT {
    @Container static final PostgreSQLContainer DB=container();
    @Test void existingReadyRowsRemainByteForByteStableAndMigrationIsRestartSafe() throws Exception {
        var previous=Flyway.configure().dataSource(DB.getJdbcUrl(),"eaap_migration",MIGRATION)
            .schemas("platform").defaultSchema("platform").createSchemas(false).target("11").load();
        assertThat(previous.migrate().migrationsExecuted).isEqualTo(11);
        UUID document=UUID.randomUUID(),chunk=UUID.randomUUID();
        var vector=new ArrayList<Double>(Collections.nCopies(384,0.0));vector.set(0,1.0);
        try(var c=admin(DB);var stmt=c.createStatement()) {
            c.setAutoCommit(false);PostgresTenantContext.apply(c,A);
            stmt.execute("INSERT INTO platform.tenants(id,name) VALUES('"+A+"','Synthetic upgrade')");
            try(var p=c.prepareStatement("INSERT INTO platform.knowledge_documents(id,tenant_id,filename,content_type,byte_size,sha256,status,embedding_model,chunk_count) VALUES(?,?,'original.txt','text/plain',8,?,'READY',?,1)")) {
                p.setObject(1,document);p.setObject(2,A);p.setString(3,"a".repeat(64));p.setString(4,EmbeddingVector.MODEL);p.executeUpdate();
            }
            try(var p=c.prepareStatement("INSERT INTO platform.knowledge_content VALUES(?,?,?)")) {
                p.setObject(1,A);p.setObject(2,document);p.setBytes(3,"passport".getBytes(java.nio.charset.StandardCharsets.UTF_8));p.executeUpdate();
            }
            try(var p=c.prepareStatement("INSERT INTO platform.knowledge_chunks(id,tenant_id,document_id,ordinal,text,embedding,embedding_model) VALUES(?,?,?,0,'passport',?::extensions.vector,?)")) {
                p.setObject(1,chunk);p.setObject(2,A);p.setObject(3,document);p.setString(4,new EmbeddingVector(EmbeddingVector.MODEL,vector).sql());p.setString(5,EmbeddingVector.MODEL);p.executeUpdate();
            }
            c.commit();
        }
        var before=snapshot();
        var latest=Flyway.configure().dataSource(DB.getJdbcUrl(),"eaap_migration",MIGRATION)
            .schemas("platform").defaultSchema("platform").createSchemas(false).load();
        assertThat(latest.migrate().migrationsExecuted).isEqualTo(1);
        assertThat(snapshot()).isEqualTo(before);
        latest.validate();assertThat(latest.migrate().migrationsExecuted).isZero();
        assertThat(snapshot()).isEqualTo(before);
        try(var c=admin(DB);var stmt=c.createStatement();var r=stmt.executeQuery("SELECT indexdef FROM pg_indexes WHERE schemaname='platform' AND indexname='knowledge_chunks_lexical_idx'")) {
            assertThat(r.next()).isTrue();assertThat(r.getString(1)).contains("USING gin", "to_tsvector");
        }
    }
    List<String> snapshot() throws Exception {
        var rows=new ArrayList<String>();
        try(var c=admin(DB);var stmt=c.createStatement()) {
            for(String table:List.of("knowledge_documents","knowledge_content","knowledge_chunks"))
                try(var r=stmt.executeQuery("SELECT row_to_json(t)::text FROM platform."+table+" t ORDER BY 1")) {while(r.next()) rows.add(r.getString(1));}
        }
        return rows;
    }
}
