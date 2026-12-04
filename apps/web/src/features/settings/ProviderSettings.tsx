import { useCallback, useState } from "react";
import type { TenantApi } from "../../api/tenant";
import { useAction, useRemote } from "../../components/hooks";
import {
  Confirm,
  ErrorNotice,
  Field,
  Heading,
  Loading,
  When,
} from "../../components/ui";

export function ProviderSettings({ api }: { api: TenantApi }) {
  const load = useCallback(
    (signal: AbortSignal) => api.providerStatus(signal),
    [api],
  );
  const remote = useRemote(load);
  const action = useAction();
  const [key, setKey] = useState("");
  const [remove, setRemove] = useState(false);
  const status = remote.data;
  return (
    <>
      <Heading
        title="Settings"
        description="Configure Gemini for this tenant. Only owners and administrators can manage the API key."
      />
      <ErrorNotice error={remote.error || action.error} />
      {remote.loading && <Loading />}
      {status && (
        <section className="panel">
          <h2>Gemini 3.1 Flash-Lite</h2>
          <p>Model: {status.model}</p>
          <p role="status">
            API key: {status.configured ? "Configured" : "Not configured"}
          </p>
          <p>
            Last changed: <When value={status.updatedAt} />
          </p>
          {!status.storageAvailable && (
            <p role="alert">
              Encrypted credential storage is unavailable. Ask the operator to
              configure the master key.
            </p>
          )}
          <p>
            Your saved key is encrypted and is never displayed again. Saving
            does not call Gemini or verify the key. Asking an agent sends
            authorized evidence and conversation context to Google and may incur
            charges on this key.
          </p>
          <form
            autoComplete="off"
            onSubmit={(event) => {
              event.preventDefault();
              const submitted = key;
              setKey("");
              void action.act(
                (signal) => api.saveProvider(submitted, signal),
                () => {
                  action.setNotice("API key saved.");
                  remote.refresh();
                },
              );
            }}
          >
            <Field
              label={
                status.configured
                  ? "Replacement Gemini API key"
                  : "Gemini API key"
              }
            >
              <input
                type="password"
                autoComplete="off"
                spellCheck={false}
                value={key}
                minLength={20}
                maxLength={256}
                required
                disabled={!status.storageAvailable || action.busy}
                onChange={(event) => setKey(event.target.value)}
              />
            </Field>
            <button
              className="primary"
              disabled={
                !status.storageAvailable || action.busy || key.length < 20
              }
            >
              Save API key
            </button>
          </form>
          {status.configured && (
            <button disabled={action.busy} onClick={() => setRemove(true)}>
              Remove API key
            </button>
          )}
        </section>
      )}
      {action.notice && <p role="status">{action.notice}</p>}
      {remove && (
        <Confirm
          title="Remove Gemini API key?"
          busy={action.busy}
          onCancel={() => setRemove(false)}
          onConfirm={() => {
            setKey("");
            void action.act(
              (signal) => api.removeProvider(signal),
              () => {
                setRemove(false);
                remote.refresh();
                action.setNotice(
                  "API key removed. New model calls are disabled for this tenant.",
                );
              },
            );
          }}
        >
          <ErrorNotice error={action.error} />
          <p>
            New model calls will be unavailable until a key is saved.
            Conversations and documents are preserved.
          </p>
        </Confirm>
      )}
    </>
  );
}
