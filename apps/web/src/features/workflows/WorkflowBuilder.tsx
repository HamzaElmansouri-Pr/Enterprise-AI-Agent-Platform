import { useState } from "react";
import { Background, Controls, Handle, MarkerType, Position, ReactFlow, type Edge, type Node, type NodeProps } from "@xyflow/react";
import "@xyflow/react/dist/style.css";
import type { TenantApi } from "../../api/tenant";
import type { MultiAgentResult } from "../../api/contracts";
import { AgentSelect } from "../../components/AgentSelect";
import { useAction } from "../../components/hooks";
import { ErrorNotice, Field, Heading } from "../../components/ui";
import { MultiAgentOutput } from "../executions/MultiAgentOutput";
import { defaultWorkflow, loadWorkflow, MAX_WORKFLOW_BYTES, parseWorkflow, saveWorkflow, serializeWorkflow, validateWorkflow, workflowKey, type Role, type Workflow } from "./model";

type Specialist = Node<{ role: Role; label: string; executed: boolean }, Role>;
function SpecialistNode({ data, selected }: NodeProps<Specialist>) {
  return <div className={`workflow-specialist ${data.executed ? "workflow-executed" : ""} ${selected ? "workflow-selected" : ""}`}>
    <Handle type="target" position={Position.Left} />
    <strong>{data.role}</strong><span>{data.label}</span>
    {data.executed && <small>Executed in returned trace</small>}
    <Handle type="source" position={Position.Right} />
  </div>;
}
const nodeTypes = { Researcher: SpecialistNode, Analyst: SpecialistNode, Reviewer: SpecialistNode };

export function WorkflowBuilder({ api }: { api: TenantApi }) {
  const [workflow, setWorkflow] = useState<Workflow>(defaultWorkflow);
  const [selected, setSelected] = useState("researcher");
  const [selectedEdge, setSelectedEdge] = useState("");
  const [agent, setAgent] = useState("");
  const [question, setQuestion] = useState("What are the admission requirements and registration costs, and what should an applicant prepare?");
  const [result, setResult] = useState<MultiAgentResult | null>(null);
  const [notice, setNotice] = useState("");
  const [fileError, setFileError] = useState("");
  const [json, setJson] = useState("");
  const action = useAction();
  const issues = validateWorkflow(workflow);
  const current = workflow.nodes.find((node) => node.id === selected);
  const executed = new Set(result?.workflow.trace.map((step) => step.role));
  const nodes: Specialist[] = workflow.nodes.map((node) => ({ id: node.id, type: node.role, position: node.position, deletable: false, selected: node.id === selected, data: { role: node.role, label: node.settings.label, executed: executed.has(node.role) } }));
  const edges: Edge[] = workflow.edges.map((edge) => ({ ...edge, selected: edge.id === selectedEdge, markerEnd: { type: MarkerType.ArrowClosed } }));
  function change(next: Workflow) { setWorkflow(next); setResult(null); setNotice(""); }
  function editNode(update: Partial<Workflow["nodes"][number]>) {
    change({ ...workflow, nodes: workflow.nodes.map((node) => node.id === selected ? { ...node, ...update } : node) });
  }
  function local(work: () => void) {
    setFileError(""); setNotice("");
    try { work(); } catch (error) { setFileError(error instanceof Error ? error.message : "Browser storage is unavailable."); }
  }
  return <>
    <Heading title="Visual Workflow Builder" description="Three-role template · local-only layout · actual EAAP-019 LangGraph execution" />
    <p>Drag nodes and connect handles. Select an edge and press Delete/Backspace, or use Remove below. Only Researcher → Analyst → Reviewer is executable.</p>
    <p>Positions, workflow name and display labels affect presentation only. The backend runs the fixed deterministic graph, with at most one internal revision. No live LLM reasoning or node streaming.</p>
    <fieldset disabled={action.busy} className="card">
      <Field label="Workflow name"><input maxLength={80} value={workflow.name} onChange={(e) => change({ ...workflow, name: e.target.value })} /></Field>
      <div className="actions">
        <button disabled={!!issues.length} onClick={() => local(() => { saveWorkflow(localStorage, workflowKey(api.base), workflow); setNotice("Saved layout locally for this tenant. Questions, results and credentials are not saved."); })}>Save workflow</button>
        <button onClick={() => local(() => { const restored = loadWorkflow(localStorage, workflowKey(api.base)); change(restored); setSelected(restored.nodes[0].id); setNotice("Loaded saved local layout."); })}>Load saved workflow</button>
        <button onClick={() => { change(defaultWorkflow()); setSelected("researcher"); setFileError(""); }}>Reset template</button>
      </div>
    </fieldset>
    <div className="workflow-canvas" aria-label="Workflow canvas">
      <ReactFlow<Specialist> nodes={nodes} edges={edges} nodeTypes={nodeTypes} fitView nodesDraggable={!action.busy} nodesConnectable={!action.busy} deleteKeyCode={["Backspace", "Delete"]}
        onNodeClick={(_, node) => { setSelected(node.id); setSelectedEdge(""); }}
        onEdgeClick={(_, edge) => setSelectedEdge(edge.id)}
        onNodesChange={(changes) => {
          if (action.busy) return;
          const updated = changes.applyTo(nodes);
          if (updated.some((node, i) => node.position.x !== nodes[i].position.x || node.position.y !== nodes[i].position.y))
            change({ ...workflow, nodes: workflow.nodes.map((node) => ({ ...node, position: updated.find((n) => n.id === node.id)?.position ?? node.position })) });
        }}
        onEdgesChange={(changes) => {
          if (action.busy) return;
          const updated = changes.applyTo(edges);
          setSelectedEdge(updated.find((edge) => edge.selected)?.id ?? "");
          if (updated.length !== edges.length) change({ ...workflow, edges: updated.map(({ id, source, target }) => ({ id, source, target })) });
        }}
        onConnect={(connection) => { if (!action.busy && workflow.edges.length < 5) change({ ...workflow, edges: [...workflow.edges, { id: `e-${crypto.randomUUID().slice(0, 8)}`, source: connection.source, target: connection.target }] }); }}>
        <Background /><Controls />
      </ReactFlow>
    </div>
    {current && <fieldset className="card" disabled={action.busy}>
      <h2>Selected node: {current.role}</h2>
      <Field label="Display label (presentation only)"><input maxLength={60} value={current.settings.label} onChange={(e) => editNode({ settings: { label: e.target.value } })} /></Field>
      <div className="actions">{(["x", "y"] as const).map((axis) => <Field key={axis} label={`Position ${axis}`}><input type="number" min={-5000} max={5000} value={current.position[axis]} onChange={(e) => { const value = e.target.valueAsNumber; if (Number.isFinite(value)) editNode({ position: { ...current.position, [axis]: value } }); }} /></Field>)}</div>
    </fieldset>}
    <section className="card"><h2>Connections</h2>
      {workflow.edges.map((edge) => <p key={edge.id}>{edge.source} → {edge.target} <button disabled={action.busy} onClick={() => change({ ...workflow, edges: workflow.edges.filter((e) => e.id !== edge.id) })}>Remove {edge.source} → {edge.target}</button></p>)}
      <p>The Reviewer → Analyst revision path is internal to EAAP-019 and cannot be configured here.</p>
    </section>
    {issues.length ? <div role="alert" className="alert error">{issues.join(" ")}</div> : <p>Valid template: Researcher → Analyst → Reviewer.</p>}
    <details className="card"><summary>Export / import workflow JSON (local layout only)</summary>
      <fieldset disabled={action.busy}>
        <button disabled={!!issues.length} onClick={() => local(() => { setJson(serializeWorkflow(workflow)); setNotice("JSON ready to copy or save. It contains layout and display labels only."); })}>Export JSON</button>
        <Field label="Workflow JSON"><textarea maxLength={MAX_WORKFLOW_BYTES} value={json} onChange={(e) => setJson(e.target.value)} /></Field>
        <button onClick={() => local(() => { const imported = parseWorkflow(json); change(imported); setSelected(imported.nodes[0].id); setNotice("Imported validated workflow layout."); })}>Import JSON</button>
        <Field label="Import JSON file"><input type="file" accept=".json,application/json" onChange={(event) => {
          const file = event.target.files?.[0]; if (!file) return;
          if (file.size > MAX_WORKFLOW_BYTES) { setFileError("Workflow JSON exceeds 20 KiB."); return; }
          void file.text().then((raw) => local(() => { const imported = parseWorkflow(raw); change(imported); setSelected(imported.nodes[0].id); setJson(raw); setNotice("Imported validated workflow file."); }), () => setFileError("Could not read workflow file."));
        }} /></Field>
      </fieldset>
    </details>
    {notice && <p role="status">{notice}</p>}{fileError && <p role="alert">{fileError}</p>}
    <form className="card form-width" onSubmit={(event) => {
      event.preventDefault(); if (validateWorkflow(workflow).length || !agent || !question.trim() || action.busy) return;
      setResult(null); void action.act((signal) => api.multiAgent(agent, question, signal), setResult);
    }}><fieldset disabled={action.busy}>
      <AgentSelect api={api} value={agent} onChange={(value) => { setAgent(value); setResult(null); }} />
      <Field label="Question"><textarea required maxLength={1000} value={question} onChange={(e) => { setQuestion(e.target.value); setResult(null); }} /></Field>
      <button className="primary" disabled={action.busy || !!issues.length || !agent || !question.trim()}>Run workflow</button>
    </fieldset></form>
    <p role="status">Workflow status: {action.busy ? "Running fixed workflow; waiting for completed response" : result ? result.workflow.complete ? "Completed" : "Incomplete" : action.error ? "Failed" : issues.length ? "Invalid graph — execution blocked" : "Ready"}.</p>
    <ErrorNotice error={action.error} />
    {result && <MultiAgentOutput result={result} />}
  </>;
}
