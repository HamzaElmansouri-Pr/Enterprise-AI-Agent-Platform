package com.elmacore.agentplatform.execution.application;
import java.util.UUID;
/** Resolves a credential after current membership authorization; never model data. */
@FunctionalInterface public interface ExecutionCredentials {
    String forTenant(UUID actor,UUID tenant);
    ExecutionCredentials NONE=(actor,tenant)->"";
}
