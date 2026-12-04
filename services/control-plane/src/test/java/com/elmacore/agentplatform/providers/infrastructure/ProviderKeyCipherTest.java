package com.elmacore.agentplatform.providers.infrastructure;

import com.elmacore.agentplatform.providers.domain.ProviderKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class ProviderKeyCipherTest {
    @TempDir Path directory;
    @Test void randomNonceAndTenantBindingProtectCiphertext() {
        byte[] master=new byte[32];new java.security.SecureRandom().nextBytes(master);
        var cipher=new ProviderKeyCipher(master);UUID tenant=UUID.randomUUID();
        byte[] plain="synthetic-credential-123456789".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var a=cipher.encrypt(tenant,plain);var b=cipher.encrypt(tenant,plain);
        assertThat(a.nonce()).isNotEqualTo(b.nonce());assertThat(a.ciphertext()).isNotEqualTo(b.ciphertext());
        assertThat(cipher.decrypt(tenant,a)).isEqualTo(plain);
        assertThatThrownBy(()->cipher.decrypt(UUID.randomUUID(),a)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->new ProviderKeyCipher(new byte[32]).decrypt(tenant,a)).isInstanceOf(IllegalStateException.class);
        a.ciphertext()[0]^=1;
        assertThatThrownBy(()->cipher.decrypt(tenant,a)).isInstanceOf(IllegalStateException.class);
        assertThat(new ProviderKey(new String(plain)).toString()).doesNotContain(new String(plain));
    }
    @Test void missingMasterDisablesStorageAndUnsafeFilesFailClosed() throws Exception {
        assertThat(ProviderConfiguration.loadCipher("")).isNull();
        Path path=directory.resolve("master");
        Files.writeString(path,Base64.getEncoder().encodeToString(new byte[32]));
        Files.setPosixFilePermissions(path,PosixFilePermissions.fromString("rw-------"));
        assertThat(ProviderConfiguration.loadCipher(path.toString())).isNotNull();
        Files.setPosixFilePermissions(path,PosixFilePermissions.fromString("rw-r--r--"));
        assertThatThrownBy(()->ProviderConfiguration.loadCipher(path.toString())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->ProviderConfiguration.loadCipher(directory.resolve("absent").toString())).isInstanceOf(IllegalStateException.class);
    }
}
