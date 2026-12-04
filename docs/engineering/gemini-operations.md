# Tenant Gemini operations

The approved model is `gemini-3.1-flash-lite` under
[ADR 0016](../architecture/decisions/0016-tenant-gemini-credentials.md).
API keys are entered in the application's **Settings** page for the selected
tenant by OWNER/ADMIN. A saved key is never returned. Replacement and removal
require current membership. Save does not verify the key or make a paid request.
An invalid key becomes a safe model-unavailable response on deliberate execution.

Spring requires `EXECUTION_PROVIDER=gemini` and `PROVIDER_MASTER_KEY_FILE` pointing
to a protected external regular file containing base64-encoded 32 random bytes.
Never put this key, a Gemini key, or a database archive in the repository, images
or command arguments. Restrict the containing directory and file to the operator
and Spring's service identity. World-readable files and group-writable files are
rejected. The external file is mounted read-only only into Spring. Missing file
configuration disables credential storage; a configured but unreadable/invalid file
fails startup. Preserve the master across restarts; regenerating it makes saved
credentials unusable. There is no automatic master-key rotation.

After preparing the external master file and the existing signing/embedding
configuration, merge the development overlays in this order:

```sh
docker compose --env-file .env -f compose.yaml -f compose.auth.yaml \
  -f compose.knowledge.yaml -f compose.execution.yaml -f compose.gemini.yaml config --quiet
```

Set `PROVIDER_KEYS_DIR` to its external directory (containing `master.key`).
Apply forward migrations using the existing one-shot migration profile before
starting new application images. V11 adds credential ciphertext and the exact
Gemini run identity. Do not edit applied migrations or reset development volumes.
The runtime has no published port; no Ollama service or socket is required.
OpenAI remains the default when no Gemini overlay is selected; saved tenant keys
do not silently change the operator's selected provider.

Open the console, sign in with an existing account, select its tenant, then choose
**Settings → Gemini API key → Save API key**. Use **Ask an agent** with READY,
associated knowledge or create a conversation. Each deliberate generation may
incur Google charges and transmits authorized evidence/history. The existing
confirmation, daily quotas and approval separation remain in force. Removing a
key disables future calls; it cannot cancel a call already dispatched. Credential
replacement does not retry failed or replayed requests.

Metadata API: `GET`, `PUT {"apiKey":"..."}` and `DELETE`
`/api/v1/tenants/{tenantId}/settings/provider`. Responses contain only provider,
model, configured/storageAvailable and updatedAt. No online key-test endpoint or
arbitrary model/base-URL selector exists.

Back up the master separately under operator access controls. Database backups
contain ciphertext; restoring a database does not restore the master. Verify both
restore and decryption in an isolated environment with a synthetic credential.
Loss of the master requires each tenant manager to replace its key. Compromise
requires provider-key revocation and a reviewed re-encryption/replacement process.
Never copy the master into an evidence report or database backup archive.

Live Gemini acceptance and multilingual human review remain pending until a key
has been entered through Settings and bounded real requests have been authorized.
Mock transport results demonstrate contracts, not factual model quality.

Credentials necessarily exist briefly in browser, JVM and Python memory during
authorized submission or inference. Clearing mutable buffers does not erase
immutable string copies. Protect process access, crash dumps and operator HTTP
debug logging; application telemetry deliberately excludes credential headers
and request bodies.
