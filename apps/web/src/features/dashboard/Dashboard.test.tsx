import { fireEvent, render, screen } from "@testing-library/react";
import { expect, it, vi } from "vitest";
import { Dashboard } from "./Dashboard";
import { TenantApi } from "../../api/tenant";
import { ApiClient } from "../../api/client";
import { agent, context, document, page, response, tenant } from "../../tests/fixtures";

it("uses bounded authorized pages, labels evidence and navigates to the exact agent", async () => {
  const fetcher = vi.fn((url: string) => Promise.resolve(response(
    url.includes("/agents?") ? page([agent], true)
      : url.includes("/knowledge/documents?") ? page([document]) : page([]),
  )));
  vi.stubGlobal("fetch", fetcher);
  const navigate = vi.fn();
  render(<Dashboard api={new TenantApi(new ApiClient("test-token"), tenant)} context={context} navigate={navigate} />);
  await screen.findByRole("button", { name: "Open Admissions Assistant" });
  expect(screen.getByText("1+")).toBeTruthy();
  expect(screen.getByText(/not a live history feed/)).toBeTruthy();
  expect(screen.getByText(/Hybrid did not improve/)).toBeTruthy();
  fireEvent.click(screen.getByRole("button", { name: "Open Admissions Assistant" }));
  expect(navigate).toHaveBeenCalledWith("agents", agent.id);
  fireEvent.click(screen.getByRole("button", { name: /Open workflow builder/ }));
  expect(navigate).toHaveBeenCalledWith("workflows");
  expect(fetcher.mock.calls.every(([url]) => url.includes(tenant) && url.includes("size=20"))).toBe(true);
  expect(fetcher).toHaveBeenCalledTimes(5);
});
it("MEMBER omits manager data and keeps unavailable live records distinct from static evidence", async () => {
  const fetcher = vi.fn(() => Promise.resolve(response({}, 503)));
  vi.stubGlobal("fetch", fetcher);
  render(<Dashboard api={new TenantApi(new ApiClient("test-token"), tenant)} context={{ ...context, role: "MEMBER" }} navigate={vi.fn()} />);
  await screen.findByText(/Live records are unavailable/);
  expect(screen.queryByText("LIVE API")).toBeNull();
  expect(screen.queryByRole("button", { name: /Tool calling/ })).toBeNull();
  expect(screen.getByText("RECORDED DEMO · NOT LIVE TELEMETRY")).toBeTruthy();
  expect(fetcher).toHaveBeenCalledTimes(4);
});
