"""Compare retrieval strategies on one disposable core-v1 corpus, with no generation.

python3 -m evaluation.advanced_rag --model-dir /external/pinned-e5 --output /tmp/rag
"""

import argparse
import hashlib
import json
import math
import statistics
import subprocess
import time
import uuid
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

from evaluation.dataset import load
from evaluation.environment import EMBEDDING, ROOT, Lab
from evaluation.metrics import retrieval, unique_documents
from evaluation.runner import provision

CONFIGURATIONS = (
    ("dense", "DENSE", False),
    ("lexical", "LEXICAL", False),
    ("hybrid", "HYBRID", False),
    ("hybrid_coverage", "HYBRID", True),
)


def summarize(rows):
    result = {k: v["value"] for k, v in retrieval(rows).items()}
    labeled = [row for row in rows if row["relevant"]]
    values = []
    for row in labeled:
        dcg = sum(
            1 / math.log2(rank + 2)
            for rank, doc in enumerate(row["ranked"][:5])
            if doc in row["relevant"]
        )
        ideal = sum(
            1 / math.log2(rank + 2) for rank in range(min(5, len(row["relevant"])))
        )
        values.append(dcg / ideal)
    result["ndcg@5"] = statistics.mean(values) if values else None
    durations = sorted(row["latencyMs"] for row in rows)
    result.update(
        queries=len(rows),
        labeledQueries=len(labeled),
        latencyP50Ms=statistics.median(durations),
        latencyP95Ms=durations[math.ceil(len(durations) * 0.95) - 1],
        meanCandidateCount=statistics.mean(row["candidateCount"] for row in rows),
        maxCandidateCount=max(row["candidateCount"] for row in rows),
    )
    return result


def check_matches(data, documents):
    allowed = {d["id"]: d for d in documents.values() if d["scope"] == "associated"}
    seen = set()
    if len(data["results"]) > 10 or not 0 <= data["candidateCount"] <= 60:
        raise ValueError("Retrieval resource bound failed")
    for row in data["results"]:
        if (
            row["documentId"] not in allowed
            or row["filename"] != allowed[row["documentId"]]["filename"]
            or not math.isfinite(row["score"])
            or row["chunkId"] in seen
        ):
            raise ValueError("Retrieval identity, isolation or deduplication failed")
        uuid.UUID(row["chunkId"])
        seen.add(row["chunkId"])


def security(lab, documents):
    checks = []
    empty_agent = lab.api(
        "POST",
        lab.prefix + "/agents",
        {"name": "Unassociated search agent", "systemInstructions": "Synthetic"},
        expected=201,
    )["id"]
    foreign = next(d["id"] for d in documents.values() if d["scope"] == "other-tenant")
    for name, mode, rerank in CONFIGURATIONS:
        payload = {"query": "passport", "mode": mode, "rerank": rerank}
        for path, body, token, expected in (
            (lab.agent_path + "/knowledge/search", payload, None, 401),
            (
                "/tenants/"
                + str(uuid.uuid4())
                + "/agents/"
                + lab.agent
                + "/knowledge/search",
                payload,
                lab.token,
                403,
            ),
            (
                lab.prefix + "/agents/" + empty_agent + "/knowledge/search",
                payload,
                lab.token,
                200,
            ),
            (
                lab.agent_path + "/knowledge/search",
                {**payload, "query": "x" * 1001},
                lab.token,
                400,
            ),
        ):
            status, data, _ = lab.request("POST", path, body, token)
            if status != expected or (expected == 200 and data["results"]):
                raise ValueError("Search security invariant failed")
            checks.append({"mode": name, "expectedStatus": expected, "passed": True})
        result = lab.api(
            "POST",
            lab.agent_path + "/knowledge/search",
            {
                **payload,
                "query": "' | ! & :* ; DROP TABLE platform.knowledge_chunks; --",
            },
        )
        check_matches(result, documents)
        checks.append(
            {"mode": name, "check": "SQL metacharacters remain data", "passed": True}
        )
    status, _, _ = lab.request(
        "GET", lab.prefix + "/knowledge/documents/" + foreign, token=lab.token
    )
    if status != 404:
        raise ValueError("Foreign source visible")
    checks.append({"check": "foreign document inaccessible", "passed": True})

    def concurrent_search(_):
        status, data, _ = lab.request(
            "POST",
            lab.agent_path + "/knowledge/search",
            {
                "query": "passport",
                "mode": "HYBRID",
                "topK": 10,
            },
            lab.token,
        )
        if status == 200:
            check_matches(data, documents)
        elif status != 503:
            raise ValueError("Unexpected concurrent search outcome")
        return status

    with ThreadPoolExecutor(max_workers=8) as executor:
        statuses = list(executor.map(concurrent_search, range(8)))
    checks.append(
        {
            "check": "eight concurrent hybrid searches bounded",
            "statuses": statuses,
            "passed": True,
        }
    )
    return checks


def memory(lab):
    ids = lab.compose(["ps", "-q"]).decode().split()
    return json.loads(
        "["
        + ",".join(
            subprocess.check_output(
                [
                    "docker",
                    "stats",
                    "--no-stream",
                    "--format",
                    "{{json .}}",
                    *ids,
                ],
                text=True,
            ).splitlines()
        )
        + "]"
    )


def execute(model_dir, output, lab_factory=Lab):
    output = Path(output)
    output.mkdir(parents=True, exist_ok=False)
    dataset = load(ROOT / "evaluation/datasets/core-v1")
    cases = [
        c
        for c in dataset["cases"]
        if c["category"] not in {"memory", "authorization", "citation"}
    ]
    files = sorted(
        (
            ROOT
            / "services/control-plane/src/main/java"
            / "com/elmacore/agentplatform/knowledge"
        ).rglob("*.java")
    )
    files += [
        ROOT
        / "services/control-plane/src/main/resources/db/migration"
        / "V12__knowledge_lexical_index.sql",
        Path(__file__),
    ]
    manifest = {
        str(p.relative_to(ROOT)): hashlib.sha256(p.read_bytes()).hexdigest()
        for p in files
    }
    report = {
        "status": "RUNNING",
        "datasetHash": dataset["hash"],
        "embeddingModel": EMBEDDING,
        "sourceManifest": manifest,
        "paidCalls": 0,
        "generationCalls": 0,
        "protocol": (
            "48 queries; 44 labeled; top 10 chunks then document deduplication; "
            "binary labels unchanged; one warmup per mode; rotated mode order "
            "per query; HTTP wall latency; empirical nearest-rank p95"
        ),
        "configurations": {},
        "neuralReranking": "DEFERRED: no reviewed local artifact; no downloads",
    }
    lab = lab_factory(model_dir)
    try:
        lab.start()
        documents = provision(lab, dataset)
        report["documents"] = documents
        report["memoryBefore"] = memory(lab)
        inverse = {d["id"]: ref for ref, d in documents.items()}
        rows = {name: [] for name, _, _ in CONFIGURATIONS}
        for _, mode, rerank in CONFIGURATIONS:
            lab.api(
                "POST",
                lab.agent_path + "/knowledge/search",
                {
                    "query": cases[0]["question"],
                    "topK": 10,
                    "mode": mode,
                    "rerank": rerank,
                },
            )
        for index, case in enumerate(cases):
            configurations = CONFIGURATIONS[index % 4 :] + CONFIGURATIONS[: index % 4]
            for name, mode, rerank in configurations:
                started = time.monotonic()
                data = lab.api(
                    "POST",
                    lab.agent_path + "/knowledge/search",
                    {
                        "query": case["question"],
                        "topK": 10,
                        "mode": mode,
                        "rerank": rerank,
                    },
                )
                elapsed = (time.monotonic() - started) * 1000
                check_matches(data, documents)
                rows[name].append(
                    {
                        "caseId": case["caseId"],
                        "language": case["language"],
                        "status": "ok",
                        "relevant": case["expectedDocumentIds"],
                        "ranked": [
                            inverse[doc] for doc in unique_documents(data["results"])
                        ],
                        "latencyMs": elapsed,
                        "serverLatencyMs": data["latencyMs"],
                        "candidateCount": data["candidateCount"],
                        "rerankingStatus": data["rerankingStatus"],
                        "retrieved": data["results"],
                    }
                )
        for name, group in rows.items():
            report["configurations"][name] = {
                "metrics": summarize(group),
                "byLanguage": {
                    lang: summarize([r for r in group if r["language"] == lang])
                    for lang in ("en", "fr", "ar", "ary")
                },
                "cases": group,
            }
        dense = {r["caseId"]: r for r in rows["dense"]}
        report["regressions"] = {
            name: [
                r["caseId"]
                for r in group
                if r["relevant"]
                and summarize([r])["mrr"] < summarize([dense[r["caseId"]]])["mrr"]
            ]
            for name, group in rows.items()
            if name != "dense"
        }
        report["security"] = security(lab, documents)
        report["memoryAfter"] = memory(lab)
        report["status"] = "COMPLETE"
    except Exception as error:
        report.update(status="INCOMPLETE", error=type(error).__name__, phase=lab.phase)
        raise
    finally:
        try:
            lab.close()
        except Exception:
            report["status"] = "CLEANUP_FAILED"
            raise
        finally:
            (output / "results.json").write_text(
                json.dumps(report, indent=2, ensure_ascii=False) + "\n"
            )
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--model-dir", required=True)
    parser.add_argument("--output", required=True)
    args = parser.parse_args()
    report = execute(args.model_dir, args.output)
    print(
        json.dumps(
            {
                name: value["metrics"]
                for name, value in report["configurations"].items()
            },
            indent=2,
        )
    )


if __name__ == "__main__":
    main()
