import snapshot from "./showcase.json";
import benchmark from "./benchmark.json";

export function DemoEvidence() {
  const events = snapshot.events;
  const max = Math.max(1, ...events.map((event) => event.durationMs));
  const good = events.filter((event) => event.status === "SUCCEEDED").length;
  const bad = events.length - good;
  const start = Date.parse(events[0].at);
  const span = Math.max(1, Date.parse(events.at(-1)!.at) - start);
  const x = (at: string) => 42 + (Date.parse(at) - start) / span * 490;
  const points = events.map((event) => `${x(event.at)},${150 - event.durationMs / max * 120}`).join(" ");
  return <div className="evidence-grid">
    <section className="card activity-chart">
      <div className="panel-title"><div><p className="eyebrow">RECORDED DEMO · NOT LIVE TELEMETRY</p><h2>Execution activity</h2></div><span className="data-tag recorded">{events.length} observed operations</span></div>
      <p className="chart-caption">Actual API durations from the synthetic seed session · {snapshot.capturedAt.slice(0, 10)}</p>
      <svg viewBox="0 0 570 188" role="img" aria-label="Recorded synthetic API duration over the captured session">
        {[30, 90, 150].map((y, i) => <g key={y}><line x1="40" y1={y} x2="540" y2={y} stroke="#e6ebf2" /><text x="0" y={y + 4}>{Math.round(max * (1 - i / 2))}</text></g>)}
        <polyline points={points} fill="none" stroke="#5368de" strokeWidth="2.5" />
        {events.map((event) => <circle key={event.label} cx={x(event.at)} cy={150 - event.durationMs / max * 120} r="5" fill={event.status === "FAILED" ? "#d76b4b" : "#5368de"}><title>{event.label}: {event.durationMs} ms · {event.at}</title></circle>)}
        <text x="40" y="181">{events[0]?.at.slice(11, 19)} UTC</text><text x="444" y="181">{events.at(-1)?.at.slice(11, 19)} UTC</text>
      </svg>
      <div className="chart-legend"><span><i className="legend-dot" /> Completed operation</span><span><i className="legend-dot failure" /> Expected empty-evidence failure</span><span>Duration (ms)</span></div>
    </section>
    <section className="card outcome-card"><p className="eyebrow">CAPTURED OPERATIONS</p><h2>Demo outcomes</h2>
      <div className="outcome-ring" style={{ background: `conic-gradient(#5368de 0 ${good / events.length * 100}%, #e7a27f 0)` }}><div><strong>{events.length}</strong><small>recorded calls</small></div></div>
      <div className="outcome-key"><span>Completed <strong>{good}</strong></span><span>Expected failure <strong>{bad}</strong></span></div>
      <small>Deterministic tools and workflow; no paid LLM calls. A citation PASS is not factual verification.</small>
    </section>
  </div>;
}

export function BenchmarkEvidence() {
  return <section className="card retrieval-panel"><div className="panel-title"><div><p className="eyebrow">OFFLINE BENCHMARK · E5 + PGVECTOR</p><h2>Retrieval quality, measured</h2></div><a href={benchmark.report} target="_blank" rel="noreferrer">Read evaluation ↗</a></div>
    <p className="chart-caption">{benchmark.source} · MRR (higher is better). This is published evidence, not current tenant latency.</p>
    <div className="benchmark-bars">{benchmark.rows.map((row) => <div key={row.mode}><span>{row.mode.replaceAll("_", " ")}</span><div><i style={{ width: `${row.mrr * 100}%` }} /></div><strong>{row.mrr.toFixed(3)}</strong></div>)}</div>
    <small>Dense remains default. Hybrid did not improve aggregate MRR on this corpus. Synthetic multilingual dataset; quality generalization is unverified.</small>
  </section>;
}
export function CapturedActivity() {
  return <section className="card"><div className="panel-title"><div><p className="eyebrow">SYNTHETIC SEED SNAPSHOT</p><h2>Recorded activity</h2></div><span className="data-tag recorded">{snapshot.workflowMode}</span></div>
    <div className="activity-list">{snapshot.events.map((event) => <div key={event.label}><span className={`activity-dot ${event.status === "FAILED" ? "failed" : ""}`} /><div><strong>{event.label}</strong><small>{event.at.slice(11, 19)} UTC · synthetic fixture</small></div><span className={`status status-${event.status.toLowerCase()}`}>{event.status}</span><span className="duration">{event.durationMs} ms</span></div>)}</div>
    <small>This read-only snapshot is bundled portfolio evidence. It is not a live history feed or persisted workflow-run table.</small>
  </section>;
}
