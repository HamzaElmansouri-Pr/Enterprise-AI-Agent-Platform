package com.elmacore.agentplatform.providers.application;
import com.elmacore.agentplatform.providers.domain.ProviderKey;
import com.elmacore.agentplatform.identity.application.*;
import com.elmacore.agentplatform.identity.domain.Role;
import com.elmacore.agentplatform.tenancy.application.TenantTransactions;
import java.util.UUID;
public final class ProviderSettings {
    private final MembershipAuthorization auth;
    private final TenantTransactions tx;
    private final ProviderCredentialStore store;
    public ProviderSettings(MembershipAuthorization auth,TenantTransactions tx,ProviderCredentialStore store){this.auth=auth;this.tx=tx;this.store=store;}
    private AuthorizedTenant manager(UUID actor,UUID tenant){var s=auth.authorize(actor,tenant);if(s.role()==Role.MEMBER)throw new IdentityFailure(IdentityFailure.Reason.FORBIDDEN);return s;}
    public ProviderCredentialStore.Status status(UUID actor,UUID tenant){var s=manager(actor,tenant);return tx.execute(s,()->store.status(tenant));}
    public ProviderCredentialStore.Status save(UUID actor,UUID tenant,String value){var s=manager(actor,tenant);var key=new ProviderKey(value);return tx.execute(s,()->{store.replace(tenant,actor,key);audit(actor,tenant,"replaced");return store.status(tenant);});}
    public ProviderCredentialStore.Status remove(UUID actor,UUID tenant){var s=manager(actor,tenant);return tx.execute(s,()->{store.delete(tenant);audit(actor,tenant,"removed");return store.status(tenant);});}
    public String forExecution(UUID actor,UUID tenant){var s=auth.authorize(actor,tenant);return tx.execute(s,()->store.credential(tenant).value());}
    private static void audit(UUID actor,UUID tenant,String action){org.slf4j.LoggerFactory.getLogger(ProviderSettings.class).info("provider_credential_changed actor_id={} tenant_id={} action={} correlation_id={}",actor,tenant,action,org.slf4j.MDC.get("correlation_id"));}
}
