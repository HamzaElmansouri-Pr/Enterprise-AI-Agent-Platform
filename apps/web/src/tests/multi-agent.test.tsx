import { fireEvent, render, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { ApiClient } from "../api/client";
import { TenantApi } from "../api/tenant";
import { MultiAgentDemo } from "../features/executions/MultiAgentDemo";
import { agent, document, page, response, run, tenant } from "./fixtures";

afterEach(() => vi.unstubAllGlobals());
const finding = { text: "Passport and transcript. Registration fee: 250 MAD.", sourceIds: ["S1"] };
const result = {
  workflow: {
    requestId: run.runId, mode: "DETERMINISTIC", researcherOutput: [finding],
    analystOutput: { findings: [finding], uncertainty: ["Policy completeness unverified."] },
    reviewerFeedback: { verdict: "PASS", issues: [] }, finalAnswer: "<img src=x onerror=alert(1)> Passport required. [S1]",
    sourceIds: ["S1"], complete: true, revisionCount: 0, currentStep: "END",
    trace: [
      { role: "Researcher", revision: 0, status: "knowledge.search", sourceIds: ["S1"] },
      { role: "Analyst", revision: 0, status: "DETERMINISTIC", sourceIds: ["S1"] },
      { role: "Reviewer", revision: 0, status: "PASS", sourceIds: [] },
    ],
  },
  citations: { S1: { documentId: document.id, chunkId: document.id, filename: "admissions.txt", sourcePage: null } }, durationMs: 12,
};
function setup(output: unknown = result, status = 200) {
  const fetcher = vi.fn((path: string, init: RequestInit) => {
    if (path.includes("/agents?")) return Promise.resolve(response(page([agent])));
    expect(path).toContain(`/agents/${agent.id}/multi-agent-demo`);
    expect(Object.keys(JSON.parse(String(init.body)))).toEqual(["question"]);
    return Promise.resolve(response(output, status));
  });
  vi.stubGlobal("fetch", fetcher);
  render(<MultiAgentDemo api={new TenantApi(new ApiClient("memory-token"), tenant)} />);
  return fetcher;
}
async function start() {
  await screen.findByRole("option", { name: agent.name });
  fireEvent.change(screen.getByLabelText(/DRAFT agent/), { target: { value: agent.id } });
  fireEvent.click(screen.getByRole("button", { name: "Run Demo" }));
}
it("shows three simulated specialists, citations and a safe ordered timeline", async () => {
  setup(); await start();
  await screen.findByRole("heading", { name: "Final cited answer" });
  for (const name of ["Researcher", "Analyst", "Reviewer — PASS", "Execution timeline"]) expect(screen.getByRole("heading", { name })).toBeTruthy();
  expect(screen.getByText(/does not prove factual correctness/)).toBeTruthy();
  expect(screen.getByText(/Deterministic simulation/)).toBeTruthy();
  expect(screen.getByText(/admissions.txt/)).toBeTruthy();
  expect(screen.queryByRole("img")).toBeNull();
});
it("labels failed review incomplete after the bounded revision", async () => {
  setup({ ...result, workflow: { ...result.workflow, complete: false, revisionCount: 1, finalAnswer: "INCOMPLETE: citation review did not pass.", sourceIds: [], reviewerFeedback: { verdict: "NEEDS_REVISION", issues: ["Unknown citation"] } } });
  await start();
  await screen.findByRole("heading", { name: "Incomplete result" });
  expect(screen.getByText("Unknown citation")).toBeTruthy();
  expect(screen.getByText(/Revisions: 1 \/ 1/)).toBeTruthy();
  expect(screen.queryByRole("heading", { name: "Final cited answer" })).toBeNull();
});
it("does not fabricate specialist outputs or retry an authorization failure", async () => {
  const fetcher = setup({ code: "access_denied" }, 403); await start();
  await screen.findByRole("alert");
  expect(screen.queryByRole("heading", { name: "Researcher" })).toBeNull();
  expect(fetcher.mock.calls.filter(([path]) => path.endsWith("/multi-agent-demo"))).toHaveLength(1);
});
