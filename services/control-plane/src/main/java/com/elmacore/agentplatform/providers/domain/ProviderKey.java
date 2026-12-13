package com.elmacore.agentplatform.providers.domain;

/** A write-only credential; never include it in JSON responses or audit text. */
public record ProviderKey(String value) {
    public ProviderKey {
        if(value==null || value.length()<20 || value.length()>256 || value.chars().anyMatch(c->c<33 || c>126))
            throw new IllegalArgumentException("Invalid provider credential");
    }
    @Override public String toString(){return "ProviderKey[redacted]";}
}
