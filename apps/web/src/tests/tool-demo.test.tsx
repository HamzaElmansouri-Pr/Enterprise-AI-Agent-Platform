import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { ApiClient } from "../api/client";
import { TenantApi } from "../api/tenant";
import { ToolDemo } from "../features/tools/ToolDemo";
import { agent, document, page, proposalId, response, run, tenant } from "./fixtures";

afterEach(() => vi.unstubAllGlobals());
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
    const input = JSON.parse(String(init.body));
    expect(input.query).toBe("registration");
    expect(input.unitFee).toBe("250");
    expect(input.applicants).toBe(3);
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
  expect(screen.getByText(/No task created/)).toBeTruthy();
  expect(screen.queryByRole("img")).toBeNull();
  expect((screen.getByLabelText(/Existing proposal ID/) as HTMLInputElement).value).toBe(proposalId);
  fireEvent.click(screen.getByRole("button", { name: "Run approved follow-up" }));
  await screen.findByText(/Created task/);
  expect(fetcher.mock.calls.filter(([path]) => path.endsWith("/tool-demo"))).toHaveLength(2);
});

it("does not retry an approval denial or display a fabricated successful trace", async () => {
  const fetcher = vi.fn((path: string) => Promise.resolve(path.includes("/agents?")
    ? response(page([agent])) : response({ code: "proposal_not_approved" }, 409)));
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
