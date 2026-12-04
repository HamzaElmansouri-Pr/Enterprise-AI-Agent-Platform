package com.elmacore.agentplatform.providers.infrastructure;
import com.elmacore.agentplatform.providers.application.ProviderCredentialStore;
import com.elmacore.agentplatform.providers.domain.ProviderKey;
import com.elmacore.agentplatform.execution.domain.RunFailure;
import org.springframework.jdbc.core.JdbcTemplate;
import javax.sql.DataSource;
import java.util.*;
import java.nio.charset.StandardCharsets;
public final class JdbcProviderCredentialStore implements ProviderCredentialStore {
    private final JdbcTemplate jdbc;
    private final ProviderKeyCipher cipher;
    public JdbcProviderCredentialStore(DataSource source,ProviderKeyCipher cipher){this.jdbc=new JdbcTemplate(source);this.cipher=cipher;}
    @Override public Status status(UUID tenant){var rows=jdbc.query("SELECT updated_at FROM platform.provider_credentials WHERE tenant_id=?",(rs,n)->rs.getTimestamp(1).toInstant(),tenant);return new Status("gemini","gemini-3.1-flash-lite",!rows.isEmpty(),cipher!=null,rows.isEmpty()?null:rows.getFirst());}
    private void requireCipher(){if(cipher==null)throw new RunFailure("PROVIDER_SETTINGS_UNAVAILABLE",503);}
    @Override public void replace(UUID tenant,UUID actor,ProviderKey key){requireCipher();byte[] plain=key.value().getBytes(StandardCharsets.UTF_8);ProviderKeyCipher.Sealed sealed;try{sealed=cipher.encrypt(tenant,plain);}finally{Arrays.fill(plain,(byte)0);}jdbc.update("INSERT INTO platform.provider_credentials(tenant_id,nonce,ciphertext,updated_by) VALUES(?,?,?,?) ON CONFLICT(tenant_id) DO UPDATE SET nonce=EXCLUDED.nonce,ciphertext=EXCLUDED.ciphertext,updated_by=EXCLUDED.updated_by,updated_at=clock_timestamp()",tenant,sealed.nonce(),sealed.ciphertext(),actor);}
    @Override public void delete(UUID tenant){jdbc.update("DELETE FROM platform.provider_credentials WHERE tenant_id=?",tenant);}
    @Override public ProviderKey credential(UUID tenant){requireCipher();var rows=jdbc.query("SELECT nonce,ciphertext FROM platform.provider_credentials WHERE tenant_id=?",(rs,n)->new ProviderKeyCipher.Sealed(rs.getBytes(1),rs.getBytes(2)),tenant);if(rows.isEmpty())throw new RunFailure("MODEL_UNAVAILABLE",503);byte[] plain;try{plain=cipher.decrypt(tenant,rows.getFirst());}catch(IllegalStateException e){throw new RunFailure("MODEL_UNAVAILABLE",503);}try{return new ProviderKey(new String(plain,StandardCharsets.UTF_8));}finally{Arrays.fill(plain,(byte)0);}}
}
