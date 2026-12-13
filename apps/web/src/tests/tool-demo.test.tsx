import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { ApiClient } from "../api/client";
import { TenantApi } from "../api/tenant";
import { ToolDemo } from "../features/tools/ToolDemo";
import { Executions } from "../features/executions/Executions";
import { agent, document, page, proposalId, response, run, tenant } from "./fixtures";

afterEach(() => vi.unstubAllGlobals());
const catalog = [
  { name: "knowledge.search", version: 1, description: "Search authorized knowledge", readOnly: true,
    approvalRequired: false, approvalPolicy: "NONE", timeoutMs: 5000 },
  { name: "utility.calculate", version: 1, description: "Bounded arithmetic", readOnly: true,
    approvalRequired: false, approvalPolicy: "NONE", timeoutMs: 5000 },
  { name: "admissions.create_followup_task", version: 1, description: "Follow-up task", readOnly: false,
    approvalRequired: true, approvalPolicy: "INDEPENDENT_MANAGER", timeoutMs: 5000 },
];
const trace = {
  planning: "DETERMINISTIC_NO_LLM",
  traceId: run.runId,
  steps: [
    { tool: "knowledge.search", status: "SUCCEEDED", durationMs: 2 },
    { tool: "utility.calculate", status: "SUCCEEDED", durationMs: 0.1 },
    { tool: "admissions.create_followup_task", status: "PENDING_APPROVAL", durationMs: 4 },
  ],
  passages: [{
    documentId: document.id, chunkId: document.id, filename: "registration.txt",
    text: "<img src=x onerror=alert(1)> Synthetic registration fee: 250 MAD.",
    score: 0.5, sourcePage: null,
  }],
  total: "750", proposalId, taskId: null, status: "PENDING_APPROVAL",
};

it("shows deterministic trace and preserves the proposal ID for approved execution", async () => {
  const fetcher = vi.fn((path: string, init: RequestInit) => {
    if (path.includes("/agents?")) return Promise.resolve(response(page([agent])));
    if (path.endsWith("/tools")) return Promise.resolve(response(catalog));
    const input = JSON.parse(String(init.body));
    expect(input.query).toBe("admission requirements");
    expect(input.unitFee).toBeUndefined();
    expect(input.applicants).toBeUndefined();
    return Promise.resolve(response(input.approvedProposalId
      ? { ...trace, taskId: document.id, status: "SUCCEEDED" }
      : trace));
  });
  vi.stubGlobal("fetch", fetcher);
  render(<ToolDemo api={new TenantApi(new ApiClient("memory-token"), tenant)} />);
  await screen.findByRole("option", { name: agent.name });
  fireEvent.change(screen.getByLabelText(/DRAFT agent/), { target: { value: agent.id } });
  fireEvent.click(screen.getByRole("button", { name: "Prepare follow-up" }));
  await screen.findByRole("heading", { name: "Tool execution trace" });
  expect(screen.getByText(/total 750 MAD/)).toBeTruthy();
  expect(await screen.findByText("Independent manager approval required", { exact: false })).toBeTruthy();
  expect(screen.getByText("knowledge.search v1")).toBeTruthy();
  expect(screen.getByText(/No task created/)).toBeTruthy();
  expect(screen.queryByRole("img")).toBeNull();
  expect((screen.getByLabelText(/Existing proposal ID/) as HTMLInputElement).value).toBe(proposalId);
  fireEvent.click(screen.getByRole("button", { name: "Run approved follow-up" }));
  await screen.findByText(/Created task/);
  const attempts = fetcher.mock.calls.filter(([path]) => path.endsWith("/tool-demo"));
  expect(attempts).toHaveLength(2);
  expect(JSON.parse(String(attempts[0][1].body)).requestId).toBe(JSON.parse(String(attempts[1][1].body)).requestId);
});

it("does not retry an approval denial or display a fabricated successful trace", async () => {
  const fetcher = vi.fn((path: string) => Promise.resolve(path.includes("/agents?")
    ? response(page([agent])) : path.endsWith("/tools") ? response(catalog) : response({ code: "proposal_not_approved" }, 409)));
  vi.stubGlobal("fetch", fetcher);
  render(<ToolDemo api={new TenantApi(new ApiClient("memory-token"), tenant)} />);
  await screen.findByRole("option", { name: agent.name });
  fireEvent.change(screen.getByLabelText(/DRAFT agent/), { target: { value: agent.id } });
  fireEvent.change(screen.getByLabelText(/Existing proposal ID/), { target: { value: proposalId } });
  fireEvent.click(screen.getByRole("button", { name: "Run approved follow-up" }));
  await screen.findByRole("alert");
  expect(screen.queryByRole("heading", { name: "Tool execution trace" })).toBeNull();
  await waitFor(() => expect(fetcher.mock.calls.filter(([path]) => path.endsWith("/tool-demo"))).toHaveLength(1));
});

it("offers the simulated workflow from the existing agent execution screen", async () => {
  vi.stubGlobal("fetch", vi.fn(() => Promise.resolve(response(page([agent])))));
  render(<Executions api={new TenantApi(new ApiClient("memory-token"), tenant)} acknowledged onAcknowledge={() => {}} />);
  expect(screen.queryByRole("heading", { name: "Three-tool demo" })).toBeNull();
  fireEvent.click(screen.getByRole("button", { name: "Show simulated tool workflow" }));
  expect(await screen.findByRole("heading", { name: "Three-tool demo" })).toBeTruthy();
  expect(screen.getByText(/Fee and applicant count are parsed/)).toBeTruthy();
  fireEvent.click(screen.getByRole("button", { name: "Hide tool demo" }));
  expect(screen.queryByRole("heading", { name: "Three-tool demo" })).toBeNull();
});
