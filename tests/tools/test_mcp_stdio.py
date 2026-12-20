# SPDX-License-Identifier: Apache-2.0
import io
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from zew_evidence.bundle import write, inspect
from zew_evidence.collector import collect, InputError
from zew_evidence.mcp_stdio import MAX_LINE, serve


def request(method, ident=1, **params):
    return {"jsonrpc": "2.0", "id": ident, "method": method, "params": params}


def frames(*requests):
    return b"".join(json.dumps(r).encode() + b"\n" for r in requests)


HANDSHAKE = (request("initialize", protocolVersion="2025-06-18"),
             {"jsonrpc": "2.0", "method": "notifications/initialized"})


class McpStdioTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        root = Path(self.tmp.name)
        build = root / "build"
        (build / "zephyr").mkdir(parents=True)
        (build / "zephyr/.config").write_text(
            "CONFIG_GPIO=y\nCONFIG_SECRET_TOKEN=1234\n", encoding="utf-8")
        self.bundle = root / "reviewed.zip"
        write(collect(build), self.bundle)

    def exchange(self, *messages):
        output = io.BytesIO()
        code = serve(self.bundle, True, io.BytesIO(frames(*messages)), output)
        self.assertEqual(code, 0)
        return [json.loads(line) for line in output.getvalue().splitlines()]

    def test_handshake_and_discovery(self):
        replies = self.exchange(*HANDSHAKE, request("tools/list", 2))
        self.assertEqual(len(replies), 2)
        self.assertEqual(replies[0]["result"]["protocolVersion"], "2025-06-18")
        tools = replies[1]["result"]["tools"]
        self.assertEqual({t["name"] for t in tools},
                         {"zew_build_summary", "zew_diagnose", "zew_symbol_observation"})

    def test_symbol_provenance_and_no_causality(self):
        reply = self.exchange(*HANDSHAKE, request("tools/call", name="zew_symbol_observation",
                              arguments={"symbol": "CONFIG_GPIO"}))[-1]
        data = json.loads(reply["result"]["content"][0]["text"])
        self.assertEqual(data["data"]["observations"][0]["observed_value"], "y")
        self.assertEqual(data["data"]["why_enabled"], "unknown")
        self.assertIn("sha256", data["data"]["observations"][0]["provenance"])

    def test_no_arbitrary_commands_files_or_private_symbols(self):
        for name, args in [("flash", {}), ("shell", {"command": "anything"}),
                           ("zew_build_summary", {"path": "/etc/passwd"}),
                           ("zew_symbol_observation", {"symbol": "CONFIG_SECRET_TOKEN"})]:
            reply = self.exchange(*HANDSHAKE, request("tools/call", name=name, arguments=args))[-1]
            self.assertEqual(reply["error"]["code"], -32602)

    def test_diagnose_and_summary(self):
        replies = self.exchange(*HANDSHAKE, request("tools/call", name="zew_diagnose"),
                                request("tools/call", name="zew_build_summary"))
        self.assertEqual(len(replies), 3)
        self.assertNotIn("SECRET_TOKEN", json.dumps(replies))
        self.assertIn("missing", json.dumps(replies).lower())

    def test_requires_disclosure_authorization_and_handshake(self):
        with self.assertRaises(InputError):
            serve(self.bundle, False, io.BytesIO(), io.BytesIO())
        self.assertEqual(self.exchange(request("tools/list"))[0]["error"]["code"], -32002)

    def test_malformed_and_oversized_frame(self):
        output = io.BytesIO()
        self.assertEqual(serve(self.bundle, True, io.BytesIO(b"not json\n"), output), 0)
        self.assertEqual(json.loads(output.getvalue())["error"]["code"], -32700)
        self.assertEqual(serve(self.bundle, True, io.BytesIO(b"x" * (MAX_LINE + 1)), io.BytesIO()), 2)

    def test_real_stdio_cli(self):
        script = Path(__file__).resolve().parents[2] / "zew.py"
        command = [sys.executable, str(script), "serve", "--mcp", "--bundle",
                   str(self.bundle), "--allow-client-read"]
        result = subprocess.run(command, input=frames(*HANDSHAKE, request("tools/list")),
                                capture_output=True, timeout=10)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(len(result.stdout.splitlines()), 2)
        denied = subprocess.run(command[:-1], input=b"", capture_output=True, timeout=10)
        self.assertNotEqual(denied.returncode, 0)
        self.assertEqual(denied.stdout, b"")

    def test_graph_pin_rejects_replaced_snapshot_before_handshake(self):
        expected = inspect(self.bundle)["graph_sha256"]
        output = io.BytesIO()
        self.assertEqual(serve(self.bundle, True, io.BytesIO(frames(*HANDSHAKE)),
                               output, expected_graph_sha256=expected), 0)
        self.assertTrue(output.getvalue())
        # Replace the archive with another valid snapshot, not corrupt bytes.
        other = self.bundle.parent / "other-build"
        (other / "zephyr").mkdir(parents=True)
        (other / "zephyr/.config").write_text("CONFIG_GPIO=n", encoding="utf-8")
        self.bundle.unlink()
        write(collect(other), self.bundle)
        for pin in (expected, "invalid"):
            denied = io.BytesIO()
            with self.assertRaises(InputError):
                serve(self.bundle, True, io.BytesIO(frames(*HANDSHAKE)), denied,
                      expected_graph_sha256=pin)
            self.assertEqual(denied.getvalue(), b"")

    def test_cli_graph_pin(self):
        script = Path(__file__).resolve().parents[2] / "zew.py"
        command = [sys.executable, "-I", "-X", "utf8", str(script),
                   "serve", "--mcp", "--bundle", str(self.bundle),
                   "--allow-client-read", "--expected-graph-sha256"]
        ok = subprocess.run(command + [inspect(self.bundle)["graph_sha256"]],
                            input=frames(*HANDSHAKE), capture_output=True, timeout=10)
        self.assertEqual(ok.returncode, 0, ok.stderr)
        self.assertTrue(ok.stdout)
        denied = subprocess.run(command + ["0" * 64], input=frames(*HANDSHAKE),
                                capture_output=True, timeout=10)
        self.assertNotEqual(denied.returncode, 0)
        self.assertEqual(denied.stdout, b"")

    def test_packaged_cli_matches_source_and_refuses_wrong_pin(self):
        from scripts.package_cli import build
        root = Path(__file__).resolve().parents[2]
        packaged = self.bundle.parent / "zew packaged.pyz"
        build(packaged)
        pin = inspect(self.bundle)["graph_sha256"]
        args = ["serve", "--mcp", "--bundle", str(self.bundle),
                "--allow-client-read", "--expected-graph-sha256", pin]
        messages = frames(*HANDSHAKE, request("tools/list", 2),
                          request("tools/call", 3, name="zew_build_summary"),
                          request("tools/call", 4, name="zew_symbol_observation",
                                  arguments={"symbol": "CONFIG_GPIO"}),
                          request("tools/call", 5, name="zew_symbol_observation",
                                  arguments={"symbol": "CONFIG_SECRET_TOKEN"}),
                          request("tools/call", 6, name="shell",
                                  arguments={"command": "not permitted"}))
        replies = []
        for script in (root / "zew.py", packaged):
            command = [sys.executable, "-I", "-X", "utf8", str(script), *args]
            result = subprocess.run(command, input=messages, capture_output=True,
                                    cwd=self.bundle.parent, timeout=15)
            self.assertEqual(result.returncode, 0, result.stderr)
            decoded = [json.loads(line) for line in result.stdout.splitlines()]
            self.assertEqual(len(decoded), 6)
            self.assertEqual(decoded[4]["error"]["code"], -32602)
            self.assertEqual(decoded[5]["error"]["code"], -32602)
            self.assertNotIn(b"SECRET_TOKEN", result.stdout)
            self.assertNotIn('"observed_value": "1234"', json.dumps(decoded))
            summary = json.loads(decoded[2]["result"]["content"][0]["text"])
            self.assertEqual(summary["bundle_graph_sha256"], pin)
            replies.append(decoded)
            denied = subprocess.run(command[:-1] + ["0" * 64], input=messages,
                                    capture_output=True, cwd=self.bundle.parent, timeout=15)
            self.assertNotEqual(denied.returncode, 0)
            self.assertEqual(denied.stdout, b"")
        self.assertEqual(replies[0], replies[1])
