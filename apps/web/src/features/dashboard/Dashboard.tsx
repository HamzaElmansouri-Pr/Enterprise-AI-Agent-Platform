import { useCallback } from "react";
import type { TenantContext } from "../../api/contracts";
import type { TenantApi } from "../../api/tenant";
import { useRemote } from "../../components/hooks";
import { Empty, ErrorNotice, Heading, Loading, Status } from "../../components/ui";
import { Icon } from "../../components/Icon";
import { FirstUseGuide } from "./FirstUseGuide";
import { BenchmarkEvidence, CapturedActivity, DemoEvidence } from "./Evidence";

const capabilities = [
  { page: "search", title: "Knowledge search", description: "Cited evidence from authorized documents", icon: "search", tag: "RAG" },
  { page: "tools", title: "Tool calling", description: "Typed tools with independent approval", icon: "tools", tag: "CONTROLLED" },
  { page: "multi-agent", title: "Multi-agent demo", description: "Research → analyze → review, bounded", icon: "multi-agent", tag: "SIMULATED ROLES" },
  { page: "workflows", title: "Workflow builder", description: "Visual layout, real fixed-graph execution", icon: "workflows", tag: "LANGGRAPH" },
];
export function Dashboard({ api, context, navigate }: { api: TenantApi; context: TenantContext; navigate: (page: string, agentId?: string) => void }) {
  const remote = useRemote(useCallback(async (signal: AbortSignal) => {
    const [agents, documents, proposals, tasks, invitations] = await Promise.all([
      api.agents(0, "", signal), api.documents(0, signal), api.proposals(0, signal), api.tasks(0, signal),
      context.role === "MEMBER" ? Promise.resolve(null) : api.invitations(0, signal),
    ]);
    return { agents, documents, proposals, tasks, invitations };
  }, [api, context.role]));
  const data = remote.data;
  return <>
    <Heading title="Workspace overview" description="Your AI engineering workbench. Evidence first. Actions under control."
      action={<button onClick={remote.refresh}>↻ Refresh overview</button>} />
    <div className="workbench-banner"><div><span className="data-tag">PORTFOLIO WORKBENCH</span><h2>Build with evidence. Execute with confidence.</h2><p>Explore authorized RAG, structured tools and a bounded three-role graph. Specialist responses are deterministic simulations.</p></div><button className="primary" onClick={() => navigate("workflows")}><Icon name="workflows" /> Open workflow builder</button></div>
    <p className="data-note">Current role: <strong>{context.role}</strong></p>
    <ErrorNotice error={remote.error} />{remote.error && <p className="muted">Live records are unavailable. Offline evidence below remains a labeled snapshot.</p>}
    {remote.loading && <Loading />}
    {data && <>
      <div className="metrics-grid">
        {[{ label: "Accessible agents", page: "agents", value: data.agents.items.length, more: data.agents.hasNext, note: "Current configurations", icon: "agents" },
          { label: "Knowledge documents", page: "knowledge", value: data.documents.items.length, more: data.documents.hasNext, note: `${data.documents.items.filter((d) => d.status === "READY").length} READY on this page`, icon: "knowledge" },
          { label: "Visible proposals", page: "approvals", value: data.proposals.items.length, more: data.proposals.hasNext, note: `${data.proposals.items.filter((p) => p.status === "PENDING_APPROVAL").length} awaiting human review`, icon: "approvals" },
          { label: "Follow-up tasks", page: "tasks", value: data.tasks.items.length, more: data.tasks.hasNext, note: "Approved internal actions", icon: "tasks" }].map((metric) => <section className="card metric-card" key={metric.page}><div className="panel-title"><Icon name={metric.icon} /><span className="data-tag live">LIVE API</span></div><p>{metric.label}</p><strong className="metric">{metric.value}{metric.more ? "+" : ""}</strong><small>{metric.note}</small>{metric.more && <small>Shown on the first page; more available.</small>}<button className="text-button" onClick={() => navigate(metric.page)}>Open {metric.page} →</button></section>)}
      </div>
      <p className="data-note">Live counts reflect authorized pages of up to 20 records; “+” means more exist. Seeded records are synthetic. Execution totals and workflow-run history have no aggregate API and are not invented here.</p>
    </>}
    <div className="capability-grid">{capabilities.filter((c) => context.role !== "MEMBER" || c.page !== "tools").map((capability) => <button className="capability-card" key={capability.page} onClick={() => navigate(capability.page)}><Icon name={capability.icon} size={24} /><span className="eyebrow">{capability.tag}</span><strong>{capability.title} <span>↗</span></strong><small>{capability.description}</small></button>)}</div>
    <DemoEvidence />
    <div className="overview-lower">
      <section className="card"><div className="panel-title"><div><p className="eyebrow">LIVE CONFIGURATIONS</p><h2>Agent overview</h2></div><button className="text-button" onClick={() => navigate("agents")}>Manage agents →</button></div>
        {!data ? <p className="muted">Agent records load from the current tenant.</p> : !data.agents.items.length ? <Empty>No agents yet. Create a configuration to begin.</Empty> : <div className="agent-overview">{data.agents.items.slice(0, 5).map((agent) => <div key={agent.id}><span className="agent-avatar"><Icon name="agents" /></span><div><strong>{agent.name}</strong><small>{data.documents.items.filter((d) => d.agentIds.includes(agent.id)).length}{data.documents.hasNext ? "+" : ""} associated documents on this page</small></div><Status value={agent.status} /><button className="text-button" aria-label={`Open ${agent.name}`} onClick={() => navigate("agents", agent.id)}>View →</button></div>)}</div>}
      </section><BenchmarkEvidence />
    </div>
    <CapturedActivity />
    {data && <details className="onboarding-details"><summary>Getting started · workspace readiness checklist</summary><FirstUseGuide context={context} agents={data.agents.items} documents={data.documents.items} invitationFound={data.invitations ? data.invitations.items.length > 0 : null} navigate={navigate} /></details>}
  </>;
}
