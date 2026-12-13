package com.elmacore.agentplatform.providers.application;
import com.elmacore.agentplatform.providers.domain.ProviderKey;
import java.time.Instant;
import java.util.UUID;
public interface ProviderCredentialStore {
    record Status(String provider,String model,boolean configured,boolean storageAvailable,Instant updatedAt) {}
    Status status(UUID tenant);
    void replace(UUID tenant,UUID actor,ProviderKey key);
    void delete(UUID tenant);
    ProviderKey credential(UUID tenant);
}
