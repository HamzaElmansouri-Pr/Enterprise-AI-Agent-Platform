import { useCallback, useState } from "react";
import type { TenantApi } from "../../api/tenant";
import type { ToolDemoResult } from "../../api/contracts";
import { isUuid } from "../../api/contracts";
import { AgentSelect } from "../../components/AgentSelect";
import { useAction, useRemote } from "../../components/hooks";
import { ErrorNotice, Field, Heading, Id } from "../../components/ui";

export function ToolDemo({ api }: { api: TenantApi }) {
  const [agent, setAgent] = useState("");
  const [query, setQuery] = useState("admission requirements");
  const [proposal, setProposal] = useState("");
  const [result, setResult] = useState<ToolDemoResult | null>(null);
  const action = useAction();
  const [requestId, setRequestId] = useState(() => crypto.randomUUID());
  const catalog = useRemote(useCallback((signal: AbortSignal) =>
    agent ? api.tools(agent, signal) : Promise.resolve([]), [api, agent]));
  const valid = agent && query.trim() && (!proposal || isUuid(proposal));
  return (
    <>
      <Heading title="Three-tool demo" description="Fixed deterministic plan. No LLM or paid API calls." />
      <p>User request: “Search the admission requirements, calculate the total registration cost, and create a follow-up task.”</p>
      <p>
        Search your agent’s knowledge, calculate an estimate, then prepare a follow-up.
        Fee and applicant count are parsed from the synthetic document’s labeled numeric fields.
        A different manager must approve the proposal in Tool proposals before execution.
      </p>
      <form className="card form-width" onSubmit={(event) => {
        event.preventDefault();
        if (!valid) return;
        setResult(null);
        void action.act((signal) => api.toolDemo(agent, {
          query, requestId,
          ...(proposal ? { approvedProposalId: proposal } : {}),
        }, signal), (data) => {
          setResult(data);
          setProposal(data.proposalId);
        });
      }}>
        <fieldset disabled={action.busy}>
          <AgentSelect api={api} value={agent} onChange={(value) => { setAgent(value); setProposal(""); setResult(null); setRequestId(crypto.randomUUID()); }} />
          <Field label="Knowledge query"><input required maxLength={1000} value={query} onChange={(e) => setQuery(e.target.value)} /></Field>
          <Field label="Existing proposal ID (optional)" hint="After approval, use the same agent, inputs and proposal ID. Changed inputs are rejected.">
            <input value={proposal} onChange={(e) => setProposal(e.target.value)} />
          </Field>
          <button type="button" onClick={() => {
            setProposal(""); setResult(null); setRequestId(crypto.randomUUID());
          }}>Start new proposal</button>
          <button className="primary" disabled={action.busy || !valid}>
            {action.busy ? "Running tools…" : proposal ? "Run approved follow-up" : "Prepare follow-up"}
          </button>
        </fieldset>
      </form>
      <ErrorNotice error={action.error} />
      <ErrorNotice error={catalog.error} />
      {!!catalog.data?.length && <section className="card">
        <h2>Available tools</h2>
        {catalog.data.map((tool) => <article key={tool.name}>
          <strong>{tool.name} v{tool.version}</strong>
          <p>{tool.description}</p>
          <p>{tool.readOnly ? "Read-only" : "State-changing action"} · {tool.approvalRequired
            ? "Independent manager approval required" : "No approval required"}</p>
        </article>)}
      </section>}
      {result && <section className="card" aria-live="polite">
        <h2>Tool execution trace</h2>
        <p>Deterministic planning · real tool calls · total {result.total} MAD</p>
        <ol>{result.steps.map((step) => <li key={step.tool}>
          {step.tool} v{step.toolVersion} — {step.status} · {step.durationMs.toFixed(1)} ms
          {!!step.states.length && <p>{step.states.join(" → ")}</p>}
          {step.proposedArguments !== null && <details>
            <summary>Proposed arguments</summary>
            <pre>{JSON.stringify(step.proposedArguments, null, 2)}</pre>
          </details>}
        </li>)}</ol>
        <p>Trace: <Id value={result.traceId} /></p>
        {result.passages.map((passage) => <article key={passage.chunkId}>
          <strong>{passage.filename}</strong>
          <p className="preserve">{passage.text}</p>
          <small>Document: <Id value={passage.documentId} /> · Chunk: <Id value={passage.chunkId} /></small>
        </article>)}
        <p>Proposal: <Id value={result.proposalId} /></p>
        {result.taskId ? <p>Created task: <Id value={result.taskId} /></p>
          : result.status === "FAILED" ? <p>Tool execution failed. No automatic retry was attempted.</p>
          : result.status === "REJECTED" ? <p>The proposal was rejected. No task was created.</p>
          : result.status === "APPROVED" ? <p>Approved. Run the follow-up here with this proposal ID.</p>
          : <p>No task created. Ask another manager to review this proposal in Tool proposals, then run it here with this ID.</p>}
        <p>Traces remain in this view only. Existing proposals and tasks keep their normal persistence.</p>
      </section>}
    </>
  );
}
