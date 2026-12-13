import { describe, expect, it } from "vitest";
import { defaultWorkflow, loadWorkflow, MAX_WORKFLOW_BYTES, parseWorkflow, saveWorkflow, serializeWorkflow, validateWorkflow, workflowKey } from "../features/workflows/model";

describe("bounded workflow schema", () => {
  it("accepts the template and moved/renamed nodes without changing the supported execution shape", () => {
    const graph = defaultWorkflow(); graph.nodes[0].position = { x: 365, y: -40 }; graph.nodes[1].settings.label = "Cost summary";
    expect(parseWorkflow(serializeWorkflow(graph))).toEqual(graph);
    expect(validateWorkflow(graph)).toEqual([]);
  });
  it.each([
    ["control character label", (g: ReturnType<typeof defaultWorkflow>) => ({ ...g, nodes: [{ ...g.nodes[0], settings: { label: "bad\nlabel" } }, ...g.nodes.slice(1)] })],
    ["unsupported version", (g: ReturnType<typeof defaultWorkflow>) => ({ ...g, schemaVersion: 2 })],
    ["unknown type", (g: ReturnType<typeof defaultWorkflow>) => ({ ...g, nodes: [...g.nodes.slice(1), { ...g.nodes[0], role: "Shell" }] })],
    ["missing node", (g: ReturnType<typeof defaultWorkflow>) => ({ ...g, nodes: g.nodes.slice(1) })],
    ["too many nodes", (g: ReturnType<typeof defaultWorkflow>) => ({ ...g, nodes: [...g.nodes, ...g.nodes] })],
    ["duplicate role", (g: ReturnType<typeof defaultWorkflow>) => ({ ...g, nodes: g.nodes.map((n) => ({ ...n, role: "Researcher" })) })],
    ["invalid id", (g: ReturnType<typeof defaultWorkflow>) => ({ ...g, nodes: [{ ...g.nodes[0], id: "../tenant" }, ...g.nodes.slice(1)] })],
    ["duplicate id", (g: ReturnType<typeof defaultWorkflow>) => ({ ...g, nodes: g.nodes.map((n) => ({ ...n, id: "same" })) })],
    ["non-finite position", (g: ReturnType<typeof defaultWorkflow>) => ({ ...g, nodes: [{ ...g.nodes[0], position: { x: Infinity, y: 0 } }, ...g.nodes.slice(1)] })],
    ["unbounded position", (g: ReturnType<typeof defaultWorkflow>) => ({ ...g, nodes: [{ ...g.nodes[0], position: { x: 5001, y: 0 } }, ...g.nodes.slice(1)] })],
    ["unknown setting", (g: ReturnType<typeof defaultWorkflow>) => ({ ...g, nodes: [{ ...g.nodes[0], settings: { label: "x", prompt: "override" } }, ...g.nodes.slice(1)] })],
    ["disconnected graph", (g: ReturnType<typeof defaultWorkflow>) => ({ ...g, edges: g.edges.slice(1) })],
    ["cycle", (g: ReturnType<typeof defaultWorkflow>) => ({ ...g, edges: [...g.edges, { id: "cycle", source: "reviewer", target: "researcher" }] })],
    ["editable revision", (g: ReturnType<typeof defaultWorkflow>) => ({ ...g, edges: [...g.edges, { id: "revision", source: "reviewer", target: "analyst" }] })],
    ["duplicate edge", (g: ReturnType<typeof defaultWorkflow>) => ({ ...g, edges: [g.edges[0], g.edges[0]] })],
    ["duplicate connection", (g: ReturnType<typeof defaultWorkflow>) => ({ ...g, edges: [g.edges[0], { ...g.edges[0], id: "other" }] })],
    ["unknown node", (g: ReturnType<typeof defaultWorkflow>) => ({ ...g, edges: [{ ...g.edges[0], target: "foreign" }, g.edges[1]] })],
    ["injected authority", (g: ReturnType<typeof defaultWorkflow>) => ({ ...g, tenantId: "forged" })],
  ])("rejects %s", (_, mutate) => {
    expect(validateWorkflow(mutate(defaultWorkflow())).length).toBeGreaterThan(0);
    expect(() => parseWorkflow(JSON.stringify(mutate(defaultWorkflow())))).toThrow();
  });
  it("rejects oversized, malformed and non-object JSON", () => {
    for (const raw of ["{", "[]", "null", "x".repeat(MAX_WORKFLOW_BYTES + 1), JSON.stringify({ name: "界".repeat(8000) })]) expect(() => parseWorkflow(raw)).toThrow();
  });
});

describe("validated browser-local persistence", () => {
  it("restores positions and labels under the current tenant key and never mixes tenant layouts", () => {
    localStorage.clear();
    const graph = defaultWorkflow(); graph.nodes[0].position.x = 620;
    saveWorkflow(localStorage, workflowKey("tenant-a"), graph);
    expect(loadWorkflow(localStorage, workflowKey("tenant-a"))).toEqual(graph);
    expect(() => loadWorkflow(localStorage, workflowKey("tenant-b"))).toThrow("No workflow");
    expect(JSON.stringify(localStorage)).not.toContain("question");
  });
  it("rejects corrupted saved data and refuses to persist invalid graphs", () => {
    localStorage.clear(); localStorage.setItem("bad", "{}");
    expect(() => loadWorkflow(localStorage, "bad")).toThrow();
    expect(() => saveWorkflow(localStorage, "invalid", { ...defaultWorkflow(), edges: [] })).toThrow();
    expect(localStorage.getItem("invalid")).toBeNull();
  });
  it("propagates unavailable storage so the UI can report it", () => {
    expect(() => saveWorkflow({ setItem: () => { throw new Error("Blocked storage"); } }, "key", defaultWorkflow())).toThrow("Blocked storage");
  });
});
