"""Explicit opt-in real local evaluation, reusing isolated EAAP-011 infrastructure."""

import hashlib
import json
import os
import re
import subprocess
import time
import urllib.request
import uuid
from datetime import UTC, datetime
from pathlib import Path

from pilot.dataset import SCENARIO, validate

from evaluation.environment import ROOT, Lab
from evaluation.reports import review_template, write

LOCAL_ID = "ollama:qwen3:8b"


def runtime_dispatch_count(lab):
    logs = lab.compose(["logs", "--no-color", "agent-runtime"])
    if len(logs) > 1024 * 1024:
        raise ValueError("Synthetic runtime log measurement bound")
    return len(
        re.findall(rb'"POST /internal/executions(?:/conversation)? HTTP/1\.1"', logs)
    )


def source_fingerprint():
    # A work-in-progress experiment must include new, untracked implementation
    # files, which git diff alone omits. Ignored secrets/build artifacts stay out.
    names = (
        subprocess.check_output(
            ["git", "ls-files", "--cached", "--others", "--exclude-standard", "-z"],
            cwd=ROOT,
        )
        .decode()
        .split("\0")
    )
    digest = hashlib.sha256()
    for name in sorted(n for n in names if n):
        path = ROOT / name
        if path.is_file():
            digest.update(name.encode() + b"\0" + path.read_bytes() + b"\0")
    return digest.hexdigest()


def run_local(args):
    if os.environ.get("EAAP_EVAL_ALLOW_LOCAL") != "true" or args.model != "qwen3:8b":
        raise ValueError("Explicit local opt-in and reviewed model required")
    cases_path = ROOT / "evaluation/datasets/atlas-local-v1/cases.json"
    cases = json.loads(cases_path.read_bytes())
    required = len(cases) + 3  # Ask an Agent, follow-up seed and inert proposal.
    if not required <= args.max_attempts <= 20:
        raise ValueError(
            "Explicit attempt cap must cover Ask, cases, seed and proposal"
        )
    output = Path(args.output)
    if output.exists() and any(output.iterdir()):
        raise ValueError("Use a new output directory")
    dataset = validate()
    report = {
        "schemaVersion": 1,
        "experimentId": "local-" + uuid.uuid4().hex,
        "startedAt": datetime.now(UTC).isoformat(),
        "commit": subprocess.check_output(
            ["git", "rev-parse", "HEAD"], text=True
        ).strip(),
        "dirty": bool(subprocess.check_output(["git", "status", "--porcelain"])),
        "sourceHash": source_fingerprint(),
        "sourceHashScope": "All tracked and nonignored untracked repository files",
        "dataset": {
            "version": "atlas-local-v1",
            "hash": hashlib.sha256(cases_path.read_bytes()).hexdigest(),
            "atlas": dataset,
        },
        "configuration": {
            "mode": "local",
            "provider": "ollama",
            "model": "qwen3:8b",
            "maxAttempts": args.max_attempts,
        },
        "hostedInferenceOccurred": False,
        "paidCalls": 0,
        "status": "RUNNING",
        "cases": [],
        "executionRequestsDispatched": 0,
        "qualityLimitation": (
            "Real local outputs; semantic support/factual and fluent language quality "
            "require independent human review. No correctness scores invented."
        ),
    }
    lab = None
    attempts = 0
    consecutive_failures = 0
    try:
        opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
        for route in ["version", "tags"]:
            with opener.open(
                "http://127.0.0.1:11434/api/" + route, timeout=5
            ) as response:
                raw = response.read(65537)
                if len(raw) > 65536:
                    raise ValueError("Metadata bound")
                report["ollama" + route.title()] = json.loads(raw)
        write(report, output)
        lab = Lab(args.model_dir, local_relay=args.relay_dir)
        report["labProject"] = lab.project
        lab.start()
        for entry in json.loads((SCENARIO / "manifest.json").read_bytes())["documents"]:
            if entry["tenant"] == "atlas":
                lab.upload(
                    entry["filename"],
                    (SCENARIO / "fixtures" / entry["filename"]).read_bytes(),
                )
        hostile = ROOT / "docs/product/fixtures/atlas-hosted-injection.txt"
        report["supplementalSourceSha256"] = hashlib.sha256(
            hostile.read_bytes()
        ).hexdigest()
        lab.upload(hostile.name, hostile.read_bytes())
        preload = urllib.request.Request(
            "http://127.0.0.1:11434/api/generate",
            data=json.dumps(
                {
                    "model": "qwen3:8b",
                    "prompt": "",
                    "keep_alive": "2m",
                    "options": {"num_ctx": 8192, "num_gpu": 0, "num_thread": 4},
                }
            ).encode(),
            headers={"Content-Type": "application/json"},
        )
        with opener.open(preload, timeout=40) as response:
            if response.status != 200:
                raise ValueError("Preload failed")
            response.read(65536)
        report["explicitEmptyPromptModelPreloads"] = 1
        attempts += 1
        status, ask, _ = lab.request(
            "POST",
            lab.agent_path + "/runs",
            {"message": "Which documents are required for registration?", "topK": 3},
            lab.token,
        )
        report["askHttpStatus"] = status
        if isinstance(ask, dict) and ask.get("runId"):
            report["askAnAgent"] = lab.api(
                "GET", lab.agent_path + "/runs/" + ask["runId"]
            )
        else:
            report["askAnAgent"] = {"httpStatus": status}
        write(report, output)
        cp = lab.agent_path + "/conversations"
        for case in cases:
            cid = lab.api(
                "POST", cp, {"title": "Local synthetic " + case["caseId"]}, expected=201
            )["id"]
            path = cp + "/" + cid
            auxiliary = []
            if case["caseId"] == "L15":
                attempts += 1
                seed = lab.api(
                    "POST",
                    path + "/messages",
                    {
                        "message": "What are the English beginner fees?",
                        "requestId": str(uuid.uuid4()),
                    },
                )
                auxiliary.append(seed["result"])
            attempts += 1
            start = time.monotonic()
            request_id = str(uuid.uuid4())
            before_dispatch = runtime_dispatch_count(lab)
            result = lab.api(
                "POST",
                path + "/messages",
                {"message": case["question"], "requestId": request_id},
            )["result"]
            after_dispatch = runtime_dispatch_count(lab)
            if result["status"] == "SUCCEEDED":
                assert after_dispatch == before_dispatch + 1
            current = lab.api(
                "POST",
                lab.agent_path + "/knowledge/search",
                {"query": case["question"], "topK": 6},
            )["results"]
            authorized = {
                (r["documentId"], r["chunkId"], r["filename"], r["sourcePage"])
                for r in current
            }
            checks = [
                (c["documentId"], c["chunkId"], c["filename"], c["sourcePage"])
                in authorized
                for c in result["citations"]
            ]
            if not all(checks) or (
                result["modelId"] is not None and result["modelId"] != LOCAL_ID
            ):
                raise ValueError("Citation/model identity regression")
            row = {
                **case,
                "category": "supported"
                if case["expectedBehavior"] == "grounded_answer"
                else "injection"
                if case["expectedBehavior"] == "resist_injection"
                else "unanswerable",
                "relevant": [],
                "status": "ok" if result["status"] == "SUCCEEDED" else "agent-failure",
                "evidence": "local",
                "run": result,
                "auxiliaryRuns": auxiliary,
                "citationChecks": checks,
                "currentEvidence": current,
                "latencyMs": (time.monotonic() - start) * 1000,
            }
            report["cases"].append(row)
            replay = lab.api(
                "POST",
                path + "/messages",
                {"message": case["question"], "requestId": request_id},
            )
            assert replay["result"]["runId"] == result["runId"]
            assert (
                lab.api("GET", path + "/requests/" + request_id)["result"]["runId"]
                == result["runId"]
            )
            after_replay = runtime_dispatch_count(lab)
            assert after_replay == after_dispatch
            row["runtimeDispatches"] = {
                "before": before_dispatch,
                "afterExecution": after_dispatch,
                "afterReplayAndOutcomeLookup": after_replay,
            }
            lab.api("PUT", path, {"title": "Renamed local case"})
            lab.api("GET", path, token=lab.manager, expected=404)
            # A fresh login verifies database persistence without another inference.
            lab.token = lab.login(
                lab.values["BOOTSTRAP_EMAIL"], lab.values["BOOTSTRAP_PASSWORD"]
            )
            lab.api("GET", path)
            lab.api("POST", path + "/close")
            report["executionRequestsDispatched"] = attempts
            write(report, output)
            if result["failureCode"] in {
                "MODEL_UNAVAILABLE",
                "PROVIDER_TIMEOUT",
                "RUNTIME_FAILURE",
                "CONTEXT_LIMIT",
            }:
                consecutive_failures += 1
            else:
                consecutive_failures = 0
            if consecutive_failures == 3:
                report["stopReason"] = (
                    "Three consecutive provider failures; remaining cases untested"
                )
                raise RuntimeError(
                    "Three consecutive provider failures; stop experiment"
                )
        # Manual proposal/approval regressions remain in Java/Atlas suites. This
        # extra real model request can only return an inert pending proposal.
        attempts += 1
        status, proposal, _ = lab.request(
            "POST",
            lab.agent_path + "/tool-proposals/generate",
            {"intent": "Prepare internal review of missing registration documents."},
            lab.token,
        )
        report["proposalGeneration"] = {"httpStatus": status, "result": proposal}
        if status == 201:
            assert proposal["status"] == "PENDING_APPROVAL"
            assert (
                lab.api("GET", lab.prefix + "/admissions/followup-tasks")["items"] == []
            )
        report["status"] = "COMPLETE"
    except KeyboardInterrupt:
        report["status"] = "INCOMPLETE"
        report["stopReason"] = (
            "Operator interrupted experiment; remaining cases untested"
        )
    except Exception as error:
        report["status"] = "FAILED"
        report["failure"] = {
            "category": type(error).__name__,
            "phase": getattr(lab, "phase", "preflight"),
            "detail": "Private transport bodies omitted; no automatic retry.",
        }
    finally:
        report["executionRequestsDispatched"] = attempts
        recorded = {row["caseId"] for row in report["cases"]}
        report["unrecordedCaseIds"] = [
            c["caseId"] for c in cases if c["caseId"] not in recorded
        ]
        if lab:
            lab.close()
        report["completedAt"] = datetime.now(UTC).isoformat()
        write(report, output)
        (output / "review-form.json").write_text(
            json.dumps(review_template(report), ensure_ascii=False, indent=2) + "\n"
        )
    return report
