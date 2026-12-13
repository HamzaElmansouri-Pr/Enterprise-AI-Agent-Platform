import { useState } from "react";
import type { TenantApi } from "../../api/tenant";
import type { MultiAgentResult } from "../../api/contracts";
import { AgentSelect } from "../../components/AgentSelect";
import { useAction } from "../../components/hooks";
import { MultiAgentOutput } from "./MultiAgentOutput";
import { ErrorNotice, Field, Heading } from "../../components/ui";

export function MultiAgentDemo({ api }: { api: TenantApi }) {
  const [agent, setAgent] = useState("");
  const [question, setQuestion] = useState("What are the admission requirements and registration costs, and what should an applicant prepare?");
  const [result, setResult] = useState<MultiAgentResult | null>(null);
  const action = useAction();
  return <>
    <Heading title="Multi-Agent Demo" description="Real LangGraph · deterministic specialist simulation · read-only" />
    <p>Researcher → Analyst → Reviewer. At most one revision. Real model collaboration is deferred.</p>
    <form className="card form-width" onSubmit={(event) => {
      event.preventDefault();
      if (!agent || !question.trim()) return;
      setResult(null);
      void action.act((signal) => api.multiAgent(agent, question, signal), setResult);
    }}>
      <fieldset disabled={action.busy}>
        <AgentSelect api={api} value={agent} onChange={(value) => { setAgent(value); setResult(null); }} />
        <Field label="Question"><textarea required maxLength={1000} value={question} onChange={(e) => setQuestion(e.target.value)} /></Field>
        <button className="primary" disabled={action.busy || !agent || !question.trim()}>{action.busy ? "Running specialists…" : "Run Demo"}</button>
      </fieldset>
    </form>
    <ErrorNotice error={action.error} />
    {result && <MultiAgentOutput result={result} />}
  </>;
}
