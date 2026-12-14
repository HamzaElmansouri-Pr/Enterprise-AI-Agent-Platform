import { lazy, Suspense, useEffect, useMemo, useState } from "react";
import type { ApiClient } from "../api/client";
import type { TenantContext } from "../api/contracts";
import { TenantApi } from "../api/tenant";
import { Icon } from "../components/Icon";
import { Dashboard } from "../features/dashboard/Dashboard";
import { Agents } from "../features/agents/Agents";
import { Knowledge, Search } from "../features/knowledge/Knowledge";
import { Executions } from "../features/executions/Executions";
import { Approvals } from "../features/approvals/Approvals";
import { Conversations } from "../features/conversations/Conversations";
import { Team } from "../features/team/Team";
import { MultiAgentDemo } from "../features/executions/MultiAgentDemo";
import { ToolDemo } from "../features/tools/ToolDemo";
import { Tasks } from "../features/admissions/Tasks";
import { ProviderSettings } from "../features/settings/ProviderSettings";
const WorkflowBuilder = lazy(() => import("../features/workflows/WorkflowBuilder").then((module) => ({ default: module.WorkflowBuilder })));
const pages = [
  ["dashboard", "Overview", "01"],
  ["agents", "Agents", "02"],
  ["knowledge", "Knowledge library", "03"],
  ["search", "Knowledge search", "04"],
  ["executions", "Ask an agent", "05"],
  ["approvals", "Tool proposals", "06"],
  ["tasks", "Follow-up tasks", "07"],
  ["team", "Team & Access", "08"],
  ["conversations", "Conversations", "09"],
  ["settings", "Settings", "10"],
  ["tools", "Three-tool demo", "11"],
  ["multi-agent", "Multi-Agent Demo", "12"],
  ["workflows", "Workflow Builder", "13"],
];
export function Console({
  onContext,
  client,
  context,
  workspaceName,
  onSwitch,
  onLogout,
  acknowledged,
  onAcknowledge,
}: {
  onContext: (context: TenantContext, client: ApiClient) => void;
  client: ApiClient;
  context: TenantContext;
  workspaceName?: string;
  onSwitch: () => void;
  onLogout: () => void;
  acknowledged: boolean;
  onAcknowledge: () => void;
}) {
  const [pendingTurns] = useState(() => new Map<string, string>());
  const [page, setPage] = useState("dashboard");
  const [selectedAgent, setSelectedAgent] = useState<string>();
  useEffect(() => {
    document.getElementById("workspace-main")?.focus();
  }, [page]);
  const api = useMemo(
    () => new TenantApi(client, context.tenantId),
    [client, context.tenantId],
  );
  const manager = context.role !== "MEMBER";
  return (
    <div className="console">
      <a className="skip-link" href="#workspace-main">
        Skip to content
      </a>
      <aside className="sidebar">
        <div className="wordmark">
          <span className="brand-mark"><Icon name="workflows" size={23} /></span>
          <div>
            EAAP<small>AI ENGINEERING WORKBENCH</small>
          </div>
        </div>
        <p className="nav-label">WORKSPACE</p>
        <nav aria-label="Workspace navigation">
          {pages
            .filter(([key]) => !["settings", "tools"].includes(key) || manager)
            .map(([key, label]) => (
              <button
                key={key}
                aria-current={page === key ? "page" : undefined}
                onClick={() => { setSelectedAgent(undefined); setPage(key); }}
              >
                <Icon name={key} size={18} />
                {label}
              </button>
            ))}
        </nav>
        <div className="sidebar-footer">
          <span className="live-dot" /> Controlled operations
          <p>
            Human decisions.
            <br />
            Traceable outcomes.
          </p>
        </div>
      </aside>
      <div className="workspace">
        <header className="topbar">
          <div>
            <span className="eyebrow">TENANT WORKSPACE</span>
            <strong>
              <span>{workspaceName ?? "Selected organization"}</span>{" "}
              <span className="role">{context.role}</span>
            </strong>
            <details>
              <summary>Support identifier</summary>
              <span className="identifier">{context.tenantId}</span>
            </details>
          </div>
          <div className="actions">
            <button onClick={onSwitch}>Switch tenant</button>
            <button onClick={onLogout}>Sign out</button>
          </div>
        </header>
        <main id="workspace-main" tabIndex={-1} key={page}>
          {page === "dashboard" ? (
            <Dashboard api={api} context={context} navigate={(page, agentId) => { setSelectedAgent(agentId); setPage(page); }} />
          ) : page === "agents" ? (
            <Agents key={selectedAgent ?? "list"} api={api} manager={manager} initialAgent={selectedAgent} />
          ) : page === "knowledge" ? (
            <Knowledge api={api} manager={manager} />
          ) : page === "search" ? (
            <Search api={api} />
          ) : page === "executions" ? (
            <Executions
              api={api}
              acknowledged={acknowledged}
              onAcknowledge={onAcknowledge}
            />
          ) : page === "approvals" ? (
            <Approvals
              api={api}
              context={context}
              onTasks={() => setPage("tasks")}
            />
          ) : page === "conversations" ? (
            <Conversations
              api={api}
              acknowledged={acknowledged}
              onAcknowledge={onAcknowledge}
              pending={pendingTurns}
            />
          ) : page === "workflows" ? (
            <Suspense fallback={<p role="status">Loading workflow editor…</p>}><WorkflowBuilder api={api} /></Suspense>
          ) : page === "multi-agent" ? (
            <MultiAgentDemo api={api} />
          ) : page === "tools" && manager ? (
            <ToolDemo api={api} />
          ) : page === "settings" && manager ? (
            <ProviderSettings key={context.tenantId} api={api} />
          ) : page === "team" ? (
            <Team api={api} onContext={onContext} />
          ) : (
            <Tasks api={api} />
          )}
        </main>
        <footer className="workspace-footer">
          Enterprise AI Agent Platform{" "}
          <span>Development console · tenant-scoped access</span>
        </footer>
      </div>
    </div>
  );
}
