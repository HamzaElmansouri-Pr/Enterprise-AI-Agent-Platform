import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { ApiClient } from "../api/client";
import { TenantApi } from "../api/tenant";
import { ProviderSettings } from "../features/settings/ProviderSettings";
import { Console } from "../app/Console";
import { context, response, tenant } from "./fixtures";
const status = {
  provider: "gemini",
  model: "gemini-3.1-flash-lite",
  configured: false,
  storageAvailable: true,
  updatedAt: null,
};
const key = "synthetic-test-key-123456789";
afterEach(() => vi.unstubAllGlobals());
it("saves without retaining or displaying the key and removes explicitly", async () => {
  let configured = false;
  const fetcher = vi.fn((_url: string, init: RequestInit) => {
    if (init.method === "PUT") {
      expect(JSON.parse(String(init.body))).toEqual({ apiKey: key });
      configured = true;
    }
    if (init.method === "DELETE") configured = false;
    return Promise.resolve(response({ ...status, configured }));
  });
  vi.stubGlobal("fetch", fetcher);
  render(
    <ProviderSettings
      api={new TenantApi(new ApiClient("memory-token"), tenant)}
    />,
  );
  const input = await screen.findByLabelText("Gemini API key");
  expect(input.getAttribute("type")).toBe("password");
  fireEvent.change(input, { target: { value: key } });
  fireEvent.click(screen.getByText("Save API key"));
  await screen.findByText("API key: Configured");
  expect(
    (screen.getByLabelText("Replacement Gemini API key") as HTMLInputElement)
      .value,
  ).toBe("");
  expect(document.body.textContent).not.toContain(key);
  expect(JSON.stringify(localStorage)).not.toContain(key);
  expect(JSON.stringify(sessionStorage)).not.toContain(key);
  fireEvent.click(screen.getByText("Remove API key"));
  fireEvent.click(screen.getByText("Confirm"));
  await screen.findByText("API key: Not configured");
  expect(fetcher.mock.calls.filter(([, i]) => i.method === "PUT")).toHaveLength(
    1,
  );
});
it("clears a rejected key and shows safe authorization error", async () => {
  vi.stubGlobal(
    "fetch",
    vi.fn((_url: string, init: RequestInit) =>
      Promise.resolve(
        init.method === "PUT" ? response({ code: key }, 403) : response(status),
      ),
    ),
  );
  render(
    <ProviderSettings
      api={new TenantApi(new ApiClient("memory-token"), tenant)}
    />,
  );
  const input = await screen.findByLabelText("Gemini API key");
  fireEvent.change(input, { target: { value: key } });
  fireEvent.click(screen.getByText("Save API key"));
  await screen.findByRole("alert");
  expect((input as HTMLInputElement).value).toBe("");
  expect(document.body.textContent).not.toContain(key);
});
it("does not show Settings to members", async () => {
  vi.stubGlobal(
    "fetch",
    vi.fn(() =>
      Promise.resolve(
        response({ items: [], page: 0, size: 20, hasNext: false }),
      ),
    ),
  );
  render(
    <Console
      client={new ApiClient("memory-token")}
      context={{ ...context, role: "MEMBER" }}
      onContext={vi.fn()}
      onSwitch={vi.fn()}
      onLogout={vi.fn()}
      acknowledged={false}
      onAcknowledge={vi.fn()}
    />,
  );
  expect(screen.queryByRole("button", { name: /Settings/ })).toBeNull();
  await waitFor(() =>
    expect(
      screen.getByRole("heading", { name: /Workspace overview/ }),
    ).toBeTruthy(),
  );
});
it("disables saving when the operator master key is absent", async () => {
  vi.stubGlobal(
    "fetch",
    vi.fn(() =>
      Promise.resolve(response({ ...status, storageAvailable: false })),
    ),
  );
  render(
    <ProviderSettings
      api={new TenantApi(new ApiClient("memory-token"), tenant)}
    />,
  );
  await screen.findByText(/Encrypted credential storage is unavailable/);
  expect((screen.getByText("Save API key") as HTMLButtonElement).disabled).toBe(
    true,
  );
});
