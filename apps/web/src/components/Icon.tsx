export function Icon({ name, size = 20 }: { name: string; size?: number }) {
  const paths: Record<string, string> = {
    dashboard: "M3 3h7v7H3z M14 3h7v4h-7z M14 11h7v10h-7z M3 14h7v7H3z",
    agents: "M8 4h8v3H8z M5 7h14v13H5z M9 11v2 M15 11v2 M9 16h6 M12 2v2",
    knowledge: "M4 4h6l2 2 2-2h6v15h-6l-2 2-2-2H4z M12 6v15",
    search: "M10 17a7 7 0 1 0 0-14 7 7 0 0 0 0 14 M15 15l6 6",
    executions: "M9 3L4 13h7l-1 8 10-12h-8l2-6z",
    approvals: "M12 3l8 3v6c0 4-4 7-8 9-4-2-8-5-8-9V6z M8 12l3 3 5-6",
    tasks: "M8 5H4v16h16V5h-4 M8 3h8v4H8z M8 13l2 2 5-5",
    team: "M9 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8 M2 21v-3a6 6 0 0 1 12 0v3 M17 4a4 4 0 0 1 0 8 M18 15a5 5 0 0 1 4 5",
    conversations: "M3 3h18v14H9l-6 4z M7 8h10 M7 12h6",
    settings: "M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8 M12 2v3 M12 19v3 M2 12h3 M19 12h3 M5 5l2 2 M17 17l2 2 M5 19l2-2 M17 7l2-2",
    tools: "M4 3v5l4 4 4-4V3 M8 12v9 M16 3v18 M13 6h6 M13 17h6",
    "multi-agent": "M3 3h6v6H3z M15 3h6v6h-6z M9 15h6v6H9z M6 9v3h12V9 M12 12v3",
    workflows: "M3 4h5v5H3z M16 4h5v5h-5z M10 16h5v5h-5z M8 6h8 M18 9v4H12v3",
    reports: "M4 3h16v18H4z M8 17v-4 M12 17V7 M16 17v-7",
  };
  return <svg width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d={paths[name] ?? paths.executions} /></svg>;
}
