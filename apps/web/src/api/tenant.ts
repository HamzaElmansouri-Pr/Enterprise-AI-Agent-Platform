import { ApiClient } from "./client";
import {
  multiAgentContract,
  toolDemoContract,
  toolDescriptionContract,
  array,
  providerStatusContract,
  memberContract,
  invitationContract,
  issuedContract,
  completedContract,
  agentContract,
  documentContract,
  pageContract,
  proposalContract,
  runContract,
  searchContract,
  taskContract,
  uuid,
} from "./contracts";
import type { RequestOptions } from "./client";
export type AgentInput = {
  name: string;
  description: string;
  systemInstructions: string;
};
export type ManualInput = {
  toolName: "admissions.create_followup_task";
  arguments: {
    title: string;
    description: string;
    priority: "LOW" | "NORMAL" | "HIGH";
  };
  rationale: string;
};
export type ToolDemoInput = {
  query: string;
  unitFee?: string;
  applicants?: number;
  approvedProposalId?: string;
  requestId?: string;
};
export class TenantApi {
  readonly client: ApiClient;
  readonly base: string;
  constructor(client: ApiClient, tenant: string) {
    this.client = client;
    this.base = `/api/v1/tenants/${uuid(tenant)}`;
  }
  providerStatus(signal?: AbortSignal) {
    return this.client.request(
      `${this.base}/settings/provider`,
      providerStatusContract,
      { signal },
    );
  }
  saveProvider(apiKey: string, signal?: AbortSignal) {
    return this.client.request(
      `${this.base}/settings/provider`,
      providerStatusContract,
      {
        method: "PUT",
        json: { apiKey },
        signal,
      },
    );
  }
  removeProvider(signal?: AbortSignal) {
    return this.client.request(
      `${this.base}/settings/provider`,
      providerStatusContract,
      { method: "DELETE", signal },
    );
  }
  agents(page = 0, status = "", signal?: AbortSignal) {
    return this.client.request(
      `${this.base}/agents?page=${page}&size=20${status ? `&status=${status}` : ""}`,
      pageContract(agentContract),
      { signal },
    );
  }
  agent(id: string, options?: RequestOptions) {
    return this.client.request(
      `${this.base}/agents/${uuid(id)}`,
      agentContract,
      options,
    );
  }
  createAgent(input: AgentInput, signal?: AbortSignal) {
    return this.client.request(`${this.base}/agents`, agentContract, {
      method: "POST",
      json: input,
      signal,
    });
  }
  archive(id: string, signal?: AbortSignal) {
    return this.client.request(
      `${this.base}/agents/${uuid(id)}/archive`,
      agentContract,
      { method: "POST", signal },
    );
  }
  documents(page = 0, signal?: AbortSignal) {
    return this.client.request(
      `${this.base}/knowledge/documents?page=${page}&size=20`,
      pageContract(documentContract),
      { signal },
    );
  }
  document(id: string, signal?: AbortSignal) {
    return this.client.request(
      `${this.base}/knowledge/documents/${uuid(id)}`,
      documentContract,
      { signal },
    );
  }
  upload(file: File, agent: string, signal?: AbortSignal) {
    const form = new FormData();
    form.append("file", file);
    form.append("agentId", uuid(agent));
    return this.client.request(
      `${this.base}/knowledge/documents`,
      documentContract,
      { method: "POST", form, signal },
    );
  }
  retry(id: string, signal?: AbortSignal) {
    return this.client.request(
      `${this.base}/knowledge/documents/${uuid(id)}/retry`,
      documentContract,
      { method: "POST", signal },
    );
  }
  association(
    document: string,
    agent: string,
    remove: boolean,
    signal?: AbortSignal,
  ) {
    return this.client.request(
      `${this.base}/knowledge/documents/${uuid(document)}/agents/${uuid(agent)}`,
      documentContract,
      { method: remove ? "DELETE" : "POST", signal },
    );
  }
  tools(agent: string, signal?: AbortSignal) {
    return this.client.request(
      `${this.base}/agents/${uuid(agent)}/tools`,
      array(toolDescriptionContract, 3),
      { signal },
    );
  }
  multiAgent(agent: string, question: string, signal?: AbortSignal) {
    return this.client.request(
      `${this.base}/agents/${uuid(agent)}/multi-agent-demo`, multiAgentContract,
      { method: "POST", json: { question }, signal },
    );
  }
  toolDemo(agent: string, input: ToolDemoInput, signal?: AbortSignal) {
    return this.client.request(
      `${this.base}/agents/${uuid(agent)}/tool-demo`,
      toolDemoContract,
      { method: "POST", json: input, signal },
    );
  }
  search(
    agent: string,
    query: string,
    signal?: AbortSignal,
    mode: "DENSE" | "LEXICAL" | "HYBRID" = "DENSE",
    rerank = false,
  ) {
    return this.client.request(
      `${this.base}/agents/${uuid(agent)}/knowledge/search`,
      searchContract,
      { method: "POST", json: { query, topK: 5, mode, rerank }, signal },
    );
  }
  run(agent: string, message: string, signal?: AbortSignal) {
    return this.client.request(
      `${this.base}/agents/${uuid(agent)}/runs`,
      runContract,
      { method: "POST", json: { message, topK: 5 }, signal },
    );
  }
  runStatus(agent: string, run: string, signal?: AbortSignal) {
    return this.client.request(
      `${this.base}/agents/${uuid(agent)}/runs/${uuid(run)}`,
      runContract,
      { signal },
    );
  }
  proposals(page = 0, signal?: AbortSignal) {
    return this.client.request(
      `${this.base}/tool-proposals?page=${page}&size=20`,
      pageContract(proposalContract),
      { signal },
    );
  }
  proposal(id: string, signal?: AbortSignal) {
    return this.client.request(
      `${this.base}/tool-proposals/${uuid(id)}`,
      proposalContract,
      { signal },
    );
  }
  submit(agent: string, input: ManualInput, signal?: AbortSignal) {
    return this.client.request(
      `${this.base}/agents/${uuid(agent)}/tool-proposals`,
      proposalContract,
      { method: "POST", json: input, signal },
    );
  }
  generate(agent: string, intent: string, signal?: AbortSignal) {
    return this.client.request(
      `${this.base}/agents/${uuid(agent)}/tool-proposals/generate`,
      proposalContract,
      { method: "POST", json: { intent }, signal },
    );
  }
  decide(
    id: string,
    digest: string,
    reason: string | null,
    signal?: AbortSignal,
  ) {
    return this.client.request(
      `${this.base}/tool-proposals/${uuid(id)}/${reason === null ? "approve" : "reject"}`,
      proposalContract,
      {
        method: "POST",
        json: {
          expectedPayloadDigest: digest,
          ...(reason === null ? {} : { reason }),
        },
        signal,
      },
    );
  }
  execute(id: string, signal?: AbortSignal) {
    return this.client.request(
      `${this.base}/tool-proposals/${uuid(id)}/execute`,
      proposalContract,
      { method: "POST", signal },
    );
  }
  tasks(page = 0, signal?: AbortSignal) {
    return this.client.request(
      `${this.base}/admissions/followup-tasks?page=${page}&size=20`,
      pageContract(taskContract),
      { signal },
    );
  }
  members(page = 0, signal?: AbortSignal) {
    return this.client.request(
      `${this.base}/members?page=${page}&size=20`,
      pageContract(memberContract),
      { signal },
    );
  }
  invitations(page = 0, signal?: AbortSignal) {
    return this.client.request(
      `${this.base}/invitations?page=${page}&size=20`,
      pageContract(invitationContract),
      { signal },
    );
  }
  invite(email: string, role: "ADMIN" | "MEMBER", signal?: AbortSignal) {
    return this.client.request(`${this.base}/invitations`, issuedContract, {
      method: "POST",
      json: { email, role },
      signal,
    });
  }
  cancelInvitation(id: string, signal?: AbortSignal) {
    return this.client.request(
      `${this.base}/invitations/${uuid(id)}/cancel`,
      invitationContract,
      { method: "POST", signal },
    );
  }
  changeRole(user: string, role: "ADMIN" | "MEMBER", signal?: AbortSignal) {
    return this.client.request(
      `${this.base}/members/${uuid(user)}/role`,
      completedContract,
      { method: "PUT", json: { role }, signal },
    );
  }
  revokeMember(user: string, signal?: AbortSignal) {
    return this.client.request(
      `${this.base}/members/${uuid(user)}`,
      completedContract,
      { method: "DELETE", signal },
    );
  }
}
