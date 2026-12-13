import type { MultiAgentResult } from "../../api/contracts";
import { Id } from "../../components/ui";

export function MultiAgentOutput({ result }: { result: MultiAgentResult }) {
  const workflow = result.workflow;
  return (
    <div aria-live="polite">
      <p>Deterministic simulation · request <Id value={workflow.requestId} /> · {result.durationMs} ms</p>
      <section className="card"><h2>Researcher</h2>
        <p>Authorized knowledge.search evidence. Retrieved text is untrusted data.</p>
        {workflow.researcherOutput.map((finding, i) => <article key={i}>
          <p className="preserve">{finding.text}</p><small>Sources: {finding.sourceIds.join(", ")}</small>
        </article>)}
      </section>
      <section className="card"><h2>Analyst</h2>
        {workflow.analystOutput.findings.map((finding, i) => <p className="preserve" key={i}>{finding.text} [{finding.sourceIds.join(", ")}]</p>)}
        {workflow.analystOutput.uncertainty.map((text, i) => <p key={i}>Uncertainty: {text}</p>)}
      </section>
      <section className="card"><h2>Reviewer — {workflow.reviewerFeedback.verdict}</h2>
        <p>Checks cited IDs against evidence; does not prove factual correctness.</p>
        {workflow.reviewerFeedback.issues.map((issue, i) => <p key={i}>{issue}</p>)}
      </section>
      <section className="card"><h2>{workflow.complete ? "Final cited answer" : "Incomplete result"}</h2>
        <p className="preserve">{workflow.finalAnswer}</p>
        {Object.entries(result.citations).map(([id, source]) => <p key={id}>
          [{id}] {source.filename} · Document <Id value={source.documentId} /> · Chunk <Id value={source.chunkId} />
        </p>)}
      </section>
      <section className="card"><h2>Execution timeline</h2>
        <ol>{workflow.trace.map((step, i) => <li key={i}>{step.role} → {step.status} · revision {step.revision}</li>)}</ol>
        <p>Revisions: {workflow.revisionCount} / 1. Trace remains in this response/view.</p>
      </section>
    </div>
  );
}
