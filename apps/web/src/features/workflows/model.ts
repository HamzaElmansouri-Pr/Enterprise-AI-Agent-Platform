export const MAX_WORKFLOW_BYTES = 20_480;
export const ROLES = ["Researcher", "Analyst", "Reviewer"] as const;
export type Role = typeof ROLES[number];
export type WorkflowNode = { id: string; role: Role; position: { x: number; y: number }; settings: { label: string } };
export type WorkflowEdge = { id: string; source: string; target: string };
export type Workflow = { schemaVersion: 1; name: string; nodes: WorkflowNode[]; edges: WorkflowEdge[] };

export function defaultWorkflow(): Workflow {
  return {
    schemaVersion: 1, name: "Admissions research and review",
    nodes: ROLES.map((role, index) => ({ id: role.toLowerCase(), role, position: { x: 50 + index * 270, y: 100 }, settings: { label: role } })),
    edges: [{ id: "research-analysis", source: "researcher", target: "analyst" }, { id: "analysis-review", source: "analyst", target: "reviewer" }],
  };
}
const record = (value: unknown): value is Record<string, unknown> => !!value && typeof value === "object" && !Array.isArray(value);
const exact = (value: Record<string, unknown>, keys: string[]) => Object.keys(value).length === keys.length && Object.keys(value).every((key) => keys.includes(key));
const text = (value: unknown, max: number): value is string => typeof value === "string" && !!value.trim() && value.length <= max && !Array.from(value).some((c) => c.charCodeAt(0) < 32);
const id = (value: unknown): value is string => typeof value === "string" && /^[a-z][a-z0-9-]{0,31}$/.test(value);

export function validateWorkflow(value: unknown): string[] {
  if (!record(value) || !exact(value, ["schemaVersion", "name", "nodes", "edges"])) return ["Expected only schemaVersion, name, nodes and edges."];
  if (value.schemaVersion !== 1 || !text(value.name, 80)) return ["Use schema version 1 and a workflow name of 1–80 characters."];
  if (!Array.isArray(value.nodes) || value.nodes.length > 5 || value.nodes.length !== 3) return ["Exactly one Researcher, Analyst and Reviewer is required (maximum five nodes)."];
  for (const node of value.nodes) {
    if (!record(node) || !exact(node, ["id", "role", "position", "settings"]) || !id(node.id) || !ROLES.includes(node.role as Role)
      || !record(node.position) || !exact(node.position, ["x", "y"]) || ![node.position.x, node.position.y].every((n) => typeof n === "number" && Number.isFinite(n) && Math.abs(n) <= 5000)
      || !record(node.settings) || !exact(node.settings, ["label"]) || !text(node.settings.label, 60)) return ["Invalid node: use a stable ID, supported role, bounded position and display label only."];
  }
  const nodes = value.nodes as WorkflowNode[];
  if (new Set(nodes.map((n) => n.id)).size !== 3 || new Set(nodes.map((n) => n.role)).size !== 3) return ["Node IDs and the three specialist roles must be unique."];
  if (!Array.isArray(value.edges) || value.edges.length > 5) return ["Invalid or excessive edges."];
  const ids = new Set<string>(), pairs = new Set<string>();
  for (const edge of value.edges) {
    if (!record(edge) || !exact(edge, ["id", "source", "target"]) || !id(edge.id) || !id(edge.source) || !id(edge.target)) return ["Invalid edge schema or ID."];
    const source = nodes.find((n) => n.id === edge.source), target = nodes.find((n) => n.id === edge.target);
    if (!source || !target) return ["An edge references an unknown node."];
    const pair = `${edge.source}:${edge.target}`;
    if (ids.has(edge.id) || pairs.has(pair)) return ["Duplicate edges are not supported."];
    ids.add(edge.id); pairs.add(pair);
    if (!(source.role === "Researcher" && target.role === "Analyst") && !(source.role === "Analyst" && target.role === "Reviewer")) return ["Only Researcher → Analyst → Reviewer is executable. Cycles and the internal revision edge are not editable."];
  }
  if (value.edges.length !== 2) return ["Disconnected workflow: connect Researcher → Analyst → Reviewer before running."];
  return [];
}
export function parseWorkflow(raw: string): Workflow {
  if (raw.length > MAX_WORKFLOW_BYTES || new TextEncoder().encode(raw).length > MAX_WORKFLOW_BYTES) throw new Error("Workflow JSON exceeds 20 KiB.");
  let value: unknown;
  try { value = JSON.parse(raw); } catch { throw new Error("Invalid workflow JSON."); }
  const issues = validateWorkflow(value);
  if (issues.length) throw new Error(issues.join(" "));
  return value as Workflow;
}
export function serializeWorkflow(workflow: Workflow): string {
  const raw = JSON.stringify(workflow, null, 2);
  parseWorkflow(raw);
  return raw;
}
export const workflowKey = (tenantPath: string) => `eaap.workflow.v1:${tenantPath}`;
export function saveWorkflow(storage: Pick<Storage, "setItem">, key: string, workflow: Workflow) {
  storage.setItem(key, serializeWorkflow(workflow));
}
export function loadWorkflow(storage: Pick<Storage, "getItem">, key: string): Workflow {
  const raw = storage.getItem(key);
  if (raw === null) throw new Error("No workflow saved for this tenant in this browser.");
  return parseWorkflow(raw);
}
