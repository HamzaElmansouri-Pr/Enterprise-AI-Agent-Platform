package com.elmacore.agentplatform.providers.infrastructure;

import com.elmacore.agentplatform.providers.application.*;
import com.elmacore.agentplatform.execution.application.ExecutionCredentials;
import com.elmacore.agentplatform.identity.application.MembershipAuthorization;
import com.elmacore.agentplatform.tenancy.application.TenantTransactions;
import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermission;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;

@Configuration(proxyBeanMethods=false)
@ConditionalOnWebApplication(type=ConditionalOnWebApplication.Type.SERVLET)
public class ProviderConfiguration {
    @Bean ProviderCredentialStore providerCredentialStore(DataSource source,Environment env) {
        return new JdbcProviderCredentialStore(source,loadCipher(env.getProperty("PROVIDER_MASTER_KEY_FILE","")));
    }
    @Bean ProviderSettings providerSettings(MembershipAuthorization auth,TenantTransactions tx,ProviderCredentialStore store) {
        return new ProviderSettings(auth,tx,store);
    }
    @Bean ExecutionCredentials executionCredentials(Environment env,ProviderSettings settings) {
        return "gemini".equals(env.getProperty("EXECUTION_PROVIDER","openai"))?settings::forExecution:ExecutionCredentials.NONE;
    }
    static ProviderKeyCipher loadCipher(String filename) {
        if(filename.isBlank())return null;
        byte[] encoded=null,decoded=null;
        try {
            Path path=Path.of(filename);
            if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))throw new IOException();
            var permissions=Files.getPosixFilePermissions(path);
            if(permissions.contains(PosixFilePermission.OTHERS_READ) || permissions.contains(PosixFilePermission.OTHERS_WRITE)
                || permissions.contains(PosixFilePermission.GROUP_WRITE))throw new IOException();
            try(var input=Files.newInputStream(path)){encoded=input.readNBytes(129);}
            if(encoded.length>128)throw new IOException();
            decoded=Base64.getDecoder().decode(new String(encoded,java.nio.charset.StandardCharsets.US_ASCII).strip());
            return new ProviderKeyCipher(decoded);
        } catch(IOException|IllegalArgumentException e) {
            throw new IllegalStateException("Provider master key file unavailable or invalid");
        } finally {if(encoded!=null)Arrays.fill(encoded,(byte)0);if(decoded!=null)Arrays.fill(decoded,(byte)0);}
    }
}
