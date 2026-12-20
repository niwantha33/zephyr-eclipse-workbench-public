#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Experimental local ExecuTorch export and host reference verification.

Only data-only ZEW-AI-1 inputs. No torch.load, pickle, downloads or delegates.
Use an independently reviewed, isolated CPU-only environment.
"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import tempfile


def parse(raw):
    if not 0 < len(raw) <= 32768:
        raise ValueError("Invalid ZEW-AI-1 size")
    lines = raw.decode("utf-8").replace("\r\n", "\n").split("\n")
    if lines[-1] == "":
        lines.pop()
    if len(lines) != 7 or lines[0] != "ZEW-AI-1":
        raise ValueError("Invalid model format")

    def field(i, name):
        if not lines[i].startswith(name + "="):
            raise ValueError("Missing field " + name)
        return lines[i][len(name) + 1:].split(",")

    def integers(i, name, count, lo, hi):
        fields = field(i, name)
        if len(fields) != count or any(not re.fullmatch(r"-?(?:0|[1-9][0-9]{0,6})", s) for s in fields):
            raise ValueError("Invalid integer field " + name)
        values = list(map(int, fields))
        if any(not lo <= x <= hi for x in values):
            raise ValueError("Out-of-range field " + name)
        return values

    n, h, k = integers(1, "shape", 3, 1, 32)
    labels = field(2, "labels")
    if (n > 16 or not 2 <= k <= 8 or len(labels) != k or len(set(labels)) != k
            or any(not re.fullmatch(r"[A-Za-z][A-Za-z0-9_-]{0,31}", s) for s in labels)):
        raise ValueError("Invalid shape or labels")
    w1 = integers(3, "w1", n * h, -128, 127)
    b1 = integers(4, "b1", h, -1000000, 1000000)
    w2 = integers(5, "w2", h * k, -128, 127)
    b2 = integers(6, "b2", k, -1000000, 1000000)
    return n, h, k, w1, b1, w2, b2


def reference(model, x):
    n, h, k, w1, b1, w2, b2 = model
    if len(x) != n or any(type(v) is not int or not 0 <= v <= 127 for v in x):
        raise ValueError("Invalid input")
    hidden = [min(127, max(0, b1[i] + sum(w1[i*n+j]*x[j] for j in range(n)))) // 8
              for i in range(h)]
    return [b2[i] + sum(w2[i*h+j]*hidden[j] for j in range(h)) for i in range(k)]


def vectors(n):
    yield [0] * n
    yield [127] * n
    for i in range(n):
        for value in (1, 25, 50, 127):
            x = [0] * n
            x[i] = value
            yield x
    state = 0x5A17
    for _ in range(128):
        x = []
        for _ in range(n):
            state = (1664525 * state + 1013904223) & 0xffffffff
            x.append((state >> 16) & 127)
        yield x


def torch_model(model, torch):
    n, h, k, w1, b1, w2, b2 = model

    class IntegerNetwork(torch.nn.Module):
        def __init__(self):
            super().__init__()
            self.register_buffer("w1", torch.tensor(w1, dtype=torch.int32).reshape(h, n))
            self.register_buffer("b1", torch.tensor(b1, dtype=torch.int32))
            self.register_buffer("w2", torch.tensor(w2, dtype=torch.int32).reshape(k, h))
            self.register_buffer("b2", torch.tensor(b2, dtype=torch.int32))

        def forward(self, x):
            # Explicit bounded int32 operations rather than a float approximation.
            v = (self.w1 * x).sum(dim=1, dtype=torch.int32) + self.b1
            v = torch.div(torch.clamp(v, 0, 127), 8, rounding_mode="trunc")
            return (self.w2 * v).sum(dim=1, dtype=torch.int32) + self.b2

    return IntegerNetwork().eval()


def export(raw, destination):
    import torch
    from executorch.exir import to_edge_transform_and_lower
    from executorch.runtime import Runtime
    from importlib.metadata import version

    model = parse(raw)
    if torch.version.cuda is not None or torch.version.hip is not None:
        raise ValueError("Use a reviewed CPU-only PyTorch build")
    versions = {"torch_version": version("torch"), "executorch_version": version("executorch")}
    if destination.exists() or destination.is_symlink():
        raise FileExistsError("Choose a new output")
    n, _, k, *_ = model
    network = torch_model(model, torch)
    example = (torch.zeros(n, dtype=torch.int32),)
    program = to_edge_transform_and_lower(torch.export.export(network, example)).to_executorch()
    payload = bytes(program.buffer)
    if not 0 < len(payload) <= 16 * 1024**2:
        raise ValueError("Unexpected exported program size")
    checked = 0
    # Only the newly generated program is loaded; never run a user-supplied .pte.
    with tempfile.TemporaryDirectory(prefix="zew-executorch-") as tmp:
        path = Path(tmp) / "candidate.pte"
        path.write_bytes(payload)
        loaded = Runtime.get().load_program(str(path))
        method = loaded.load_method("forward")
        for x in vectors(n):
            outputs = method.execute([torch.tensor(x, dtype=torch.int32)])
            if (len(outputs) != 1 or outputs[0].dtype != torch.int32
                    or tuple(outputs[0].shape) != (k,)
                    or outputs[0].tolist() != reference(model, x)):
                raise ValueError("ExecuTorch host output differs from integer reference")
            checked += 1
        del method, loaded
    with destination.open("xb") as stream:
        stream.write(payload)
    return {"status": "HOST_REFERENCE_MATCH_ONLY", "model_sha256": hashlib.sha256(raw).hexdigest(),
            "pte_sha256": hashlib.sha256(payload).hexdigest(), "vectors_checked": checked,
            **versions,
            "target_qualified": False, "distribution_approved": False}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--model", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--reviewed-local-runtime", action="store_true")
    args = parser.parse_args()
    if not args.reviewed_local_runtime:
        parser.error("Explicit independent review of local CPU runtime and model rights is required")
    if args.model.is_symlink() or not args.model.is_file() or args.output.suffix != ".pte":
        parser.error("Choose a regular local model and a fresh .pte destination")
    with args.model.open("rb") as stream:
        raw = stream.read(32769)
    print(json.dumps(export(raw, args.output), indent=2))


if __name__ == "__main__":
    main()
