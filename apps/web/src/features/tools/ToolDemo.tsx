import { useState } from "react";
import type { TenantApi } from "../../api/tenant";
import type { ToolDemoResult } from "../../api/contracts";
import { isUuid } from "../../api/contracts";
import { AgentSelect } from "../../components/AgentSelect";
import { useAction } from "../../components/hooks";
import { ErrorNotice, Field, Heading, Id } from "../../components/ui";

export function ToolDemo({ api }: { api: TenantApi }) {
  const [agent, setAgent] = useState("");
  const [query, setQuery] = useState("registration");
  const [fee, setFee] = useState("250");
  const [applicants, setApplicants] = useState("3");
  const [proposal, setProposal] = useState("");
  const [result, setResult] = useState<ToolDemoResult | null>(null);
  const action = useAction();
  const valid = agent && query.trim() && /^[0-9]{1,9}(\.[0-9]{1,2})?$/.test(fee)
    && Number.isInteger(Number(applicants)) && Number(applicants) >= 1
    && Number(applicants) <= 100 && (!proposal || isUuid(proposal));
  return (
    <>
      <Heading title="Three-tool demo" description="Fixed deterministic plan. No LLM or paid API calls." />
      <p>
        Search your agent’s knowledge, calculate an estimate, then prepare a follow-up.
        Fees are your inputs, not automatically extracted or verified from documents.
        A different manager must approve the proposal in Tool proposals before execution.
      </p>
      <form className="card form-width" onSubmit={(event) => {
        event.preventDefault();
        if (!valid) return;
        setResult(null);
        void action.act((signal) => api.toolDemo(agent, {
          query, unitFee: fee, applicants: Number(applicants),
          ...(proposal ? { approvedProposalId: proposal } : {}),
        }, signal), (data) => {
          setResult(data);
          setProposal(data.proposalId);
        });
      }}>
        <fieldset disabled={action.busy}>
          <AgentSelect api={api} value={agent} onChange={(value) => { setAgent(value); setProposal(""); setResult(null); }} />
          <Field label="Knowledge query"><input required maxLength={1000} value={query} onChange={(e) => setQuery(e.target.value)} /></Field>
          <Field label="Fee per applicant (MAD)"><input required inputMode="decimal" maxLength={12} value={fee} onChange={(e) => setFee(e.target.value)} /></Field>
          <Field label="Applicants"><input required type="number" min={1} max={100} step={1} value={applicants} onChange={(e) => setApplicants(e.target.value)} /></Field>
          <Field label="Existing proposal ID (optional)" hint="After approval, use the same agent, inputs and proposal ID. Changed inputs are rejected.">
            <input value={proposal} onChange={(e) => setProposal(e.target.value)} />
          </Field>
          <button className="primary" disabled={action.busy || !valid}>
            {action.busy ? "Running tools…" : proposal ? "Run approved follow-up" : "Prepare follow-up"}
          </button>
        </fieldset>
      </form>
      <ErrorNotice error={action.error} />
      {result && <section className="card" aria-live="polite">
        <h2>Tool execution trace</h2>
        <p>Deterministic planning · real tool calls · total {result.total} MAD</p>
        <ol>{result.steps.map((step) => <li key={step.tool}>
          {step.tool} — {step.status} · {step.durationMs.toFixed(1)} ms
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
          : <p>No task created. Ask another manager to review this proposal in Tool proposals, then run it here with this ID.</p>}
        <p>Traces remain in this view only. Existing proposals and tasks keep their normal persistence.</p>
      </section>}
    </>
  );
}
