"""Run one real Spring → PostgreSQL → Python/LangGraph demo with simulated specialists.

Uses the existing virtualenv, Maven and Docker. No model/provider calls or browser.
"""

import argparse
import os
import secrets
import socket
import subprocess
import time
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--maven-repo")
    parser.add_argument("--offline", action="store_true")
    parser.add_argument("--report", default="/tmp/eaap-019-demo.json")
    args = parser.parse_args()
    report = Path(args.report).resolve()
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        port = listener.getsockname()[1]
    environment = {
        **os.environ,
        "APP_ENV": "test",
        "EXECUTION_INTERNAL_SECRET": secrets.token_urlsafe(40),
    }
    runtime = ROOT / "services/agent-runtime"
    with report.with_suffix(".runtime.log").open("w") as log:
        process = subprocess.Popen(
            [
                str(runtime / ".venv/bin/python"),
                "-m",
                "uvicorn",
                "agent_runtime.main:app",
                "--host",
                "127.0.0.1",
                "--port",
                str(port),
                "--no-proxy-headers",
            ],
            cwd=runtime,
            env=environment,
            stdout=log,
            stderr=subprocess.STDOUT,
        )
        try:
            address = f"http://127.0.0.1:{port}"
            for _ in range(100):
                if process.poll() is not None:
                    raise RuntimeError("Demo runtime exited; see runtime log")
                try:
                    with urllib.request.urlopen(address + "/health", timeout=1):
                        break
                except (urllib.error.URLError, TimeoutError):
                    time.sleep(0.1)
            else:
                raise RuntimeError("Demo runtime startup timed out")
            command = [
                "./mvnw",
                "-B",
                "-ntp",
                "-Dtest=MultiAgentValidationTest",
                "-Dit.test=MultiAgentDemoIT",
                f"-Dmulti.agent.runtime={address}",
                f"-Ddemo.report={report}",
            ]
            if args.offline:
                command.append("-o")
            if args.maven_repo:
                command.append("-Dmaven.repo.local=" + args.maven_repo)
            result = subprocess.run(
                [*command, "verify"],
                cwd=ROOT / "services/control-plane",
                env=environment,
                check=False,
            )
            return result.returncode
        finally:
            process.terminate()
            try:
                process.wait(timeout=5)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait(timeout=5)


if __name__ == "__main__":
    raise SystemExit(main())
