import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { ApiClient } from "../api/client";
import { TenantApi } from "../api/tenant";
import { WorkflowBuilder } from "../features/workflows/WorkflowBuilder";
import { defaultWorkflow } from "../features/workflows/model";
import { agent, page, response, tenant } from "./fixtures";
import recordedRevision from "../../../../docs/tasks/evidence/eaap-019/revision.json";
import recordedDemo from "../../../../docs/tasks/evidence/eaap-019/demo.json";

beforeEach(() => {
  localStorage.clear();
  vi.stubGlobal("ResizeObserver", class { observe() {} unobserve() {} disconnect() {} });
});
afterEach(() => vi.unstubAllGlobals());
function setup(output: unknown = recordedDemo) {
  const fetcher = vi.fn((path: string, init: RequestInit) => {
    if (path.includes("/agents?")) return Promise.resolve(response(page([agent])));
    expect(path).toContain(`/agents/${agent.id}/multi-agent-demo`);
    expect(Object.keys(JSON.parse(String(init.body)))).toEqual(["question"]);
    return Promise.resolve(response(output));
  });
  vi.stubGlobal("fetch", fetcher);
  const rendered = render(<WorkflowBuilder api={new TenantApi(new ApiClient("memory-token"), tenant)} />);
  return { fetcher, ...rendered };
}
async function selectAgent() {
  await screen.findByRole("option", { name: agent.name });
  fireEvent.change(screen.getByLabelText(/DRAFT agent/), { target: { value: agent.id } });
}
it("renders the real graph library, restores moved positions and runs the existing API with only the question", async () => {
  const { container, fetcher, unmount } = setup();
  expect(container.querySelector(".react-flow")).toBeTruthy();
  fireEvent.change(screen.getByLabelText("Position x"), { target: { value: "430" } });
  fireEvent.change(screen.getByLabelText(/Display label/), { target: { value: "Admissions evidence" } });
  fireEvent.click(screen.getByRole("button", { name: "Save workflow" }));
  expect(screen.getByText(/Saved layout locally/)).toBeTruthy();
  unmount();
  const second = render(<WorkflowBuilder api={new TenantApi(new ApiClient("memory-token"), tenant)} />);
  fireEvent.click(screen.getByRole("button", { name: "Load saved workflow" }));
  expect((screen.getByLabelText("Position x") as HTMLInputElement).value).toBe("430");
  expect((screen.getByLabelText(/Display label/) as HTMLInputElement).value).toBe("Admissions evidence");
  await selectAgent(); fireEvent.click(screen.getByRole("button", { name: "Run workflow" }));
  await screen.findByRole("heading", { name: "Final cited answer" });
  expect(screen.getByRole("heading", { name: "Reviewer — PASS" })).toBeTruthy();
  expect(second.container.querySelectorAll(".workflow-executed")).toHaveLength(3);
  expect(fetcher.mock.calls.filter(([path]) => path.endsWith("/multi-agent-demo"))).toHaveLength(1);
  expect(JSON.stringify(localStorage)).not.toContain("question");
});
it("blocks the API after disconnecting a node, then resets to an executable template", async () => {
  const { fetcher } = setup(); await selectAgent();
  fireEvent.click(screen.getByRole("button", { name: "Remove analyst → reviewer" }));
  expect(screen.getByRole("alert").textContent).toContain("Disconnected workflow");
  expect((screen.getByRole("button", { name: "Run workflow" }) as HTMLButtonElement).disabled).toBe(true);
  fireEvent.submit(screen.getByRole("button", { name: "Run workflow" }).closest("form")!);
  expect(fetcher.mock.calls.filter(([path]) => path.endsWith("/multi-agent-demo"))).toHaveLength(0);
  fireEvent.click(screen.getByRole("button", { name: "Reset template" }));
  expect((screen.getByRole("button", { name: "Run workflow" }) as HTMLButtonElement).disabled).toBe(false);
});
it("imports only valid bounded layouts, rejects authority fields, and exports JSON", async () => {
  setup(); const graph = defaultWorkflow(); graph.nodes[0].position.x = 355;
  fireEvent.change(screen.getByLabelText("Workflow JSON"), { target: { value: JSON.stringify(graph) } });
  fireEvent.click(screen.getByRole("button", { name: "Import JSON" }));
  expect((screen.getByLabelText("Position x") as HTMLInputElement).value).toBe("355");
  fireEvent.change(screen.getByLabelText("Workflow JSON"), { target: { value: JSON.stringify({ ...graph, tenantId: "forged" }) } });
  fireEvent.click(screen.getByRole("button", { name: "Import JSON" }));
  await waitFor(() => expect(screen.getByRole("alert").textContent).toContain("Expected only"));
  expect((screen.getByLabelText("Position x") as HTMLInputElement).value).toBe("355");
  fireEvent.click(screen.getByRole("button", { name: "Export JSON" }));
  expect(JSON.parse((screen.getByLabelText("Workflow JSON") as HTMLTextAreaElement).value)).toEqual(graph);
});
it("displays the returned revision path without inventing live progress", async () => {
  setup({ ...recordedDemo, workflow: { ...recordedDemo.workflow, trace: recordedRevision.trace, revisionCount: recordedRevision.revisionCount } });
  await selectAgent(); fireEvent.click(screen.getByRole("button", { name: "Run workflow" }));
  await screen.findByRole("heading", { name: "Execution timeline" });
  expect(screen.getAllByText(/Analyst → DETERMINISTIC/)).toHaveLength(2);
  expect(screen.getByText(/Reviewer → NEEDS_REVISION/)).toBeTruthy();
  expect(screen.getByText(/Revisions: 1 \/ 1/)).toBeTruthy();
  expect(screen.getByText(/Workflow status: Completed/)).toBeTruthy();
});
