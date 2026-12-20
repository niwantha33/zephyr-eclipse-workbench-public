#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Strict ONNX opset-13 integer graph to ZEW-AI-1, no approximating unsupported graphs."""
import argparse
import hashlib
from pathlib import Path
import re

MAX_BYTES = 1024 * 1024


def read_bounded(path):
    if path.is_symlink() or not path.is_file():
        raise ValueError("Select a regular local ONNX model")
    with path.open("rb") as stream:
        raw = stream.read(MAX_BYTES + 1)
    if not 0 < len(raw) <= MAX_BYTES:
        raise ValueError("ONNX model exceeds the 1 MiB input bound")
    return raw


def convert(raw, labels):
    # Optional, independently reviewed local ONNX/numpy environment only.
    import onnx
    from onnx import TensorProto as T, numpy_helper
    if not 0 < len(raw) <= MAX_BYTES:
        raise ValueError("Invalid model size")
    model = onnx.load_model_from_string(raw)
    if (model.ir_version not in (7, 8, 9, 10)
            or [(o.domain, o.version) for o in model.opset_import] != [("", 13)]
            or model.functions or model.training_info):
        raise ValueError("Only static ONNX opset 13, IR 7–10 inference is supported")
    graph = model.graph
    if (len(graph.input) != 1 or len(graph.output) != 1 or len(graph.node) != 7
            or len(graph.initializer) != 7 or graph.sparse_initializer or graph.quantization_annotation):
        raise ValueError("Unsupported graph structure")
    init = {}
    for tensor in graph.initializer:
        if (tensor.name in init or tensor.data_location != T.DEFAULT or tensor.external_data
                or tensor.HasField("segment") or tensor.data_type not in (T.INT8, T.INT32)
                or len(tensor.dims) > 2 or any(not 1 <= d <= 32 for d in tensor.dims)):
            raise ValueError("Unsupported initializer or external tensor data")
        init[tensor.name] = tensor
    # No custom nodes, optional zero points, subgraphs, external references,
    # or unsupported attributes. Compare the entire ordered chain.
    nodes = list(graph.node)
    expected = ["MatMulInteger", "Add", "Clip", "Div", "Cast", "MatMulInteger", "Add"]
    source = graph.input[0].name
    used = set()
    seen = set(init) | {source}
    if not source or source in init:
        raise ValueError("Input must be independent")
    constants = []
    for i, (node, op) in enumerate(zip(nodes, expected)):
        count = 3 if op == "Clip" else 1 if op == "Cast" else 2
        if (node.domain or node.op_type != op or len(node.input) != count
                or node.input[0] != source or len(node.output) != 1
                or not node.output[0] or node.output[0] in seen):
            raise ValueError("Unsupported node or data flow at index " + str(i))
        if op == "Cast":
            if (len(node.attribute) != 1 or node.attribute[0].name != "to"
                    or node.attribute[0].type != onnx.AttributeProto.INT
                    or node.attribute[0].i != T.UINT8):
                raise ValueError("Hidden activation must cast to UINT8")
        elif node.attribute:
            raise ValueError("Unexpected node attributes")
        for name in node.input[1:]:
            if name not in init or name in used:
                raise ValueError("Expected distinct constant initializer")
            used.add(name)
            constants.append(init[name])
        source = node.output[0]
        seen.add(source)
    if source != graph.output[0].name or used != set(init):
        raise ValueError("Unexpected output or unused initializer")
    w1, b1, lo, hi, divisor, w2, b2 = constants

    def shape(value, dtype):
        t = value.type.tensor_type
        if t.elem_type != dtype or not t.HasField("shape"):
            raise ValueError("Expected exact tensor dtype and static shape")
        dims = []
        for d in t.shape.dim:
            if not d.HasField("dim_value"):
                raise ValueError("Dynamic tensor dimensions unsupported")
            dims.append(d.dim_value)
        return dims

    xshape = shape(graph.input[0], T.UINT8)
    yshape = shape(graph.output[0], T.INT32)
    if len(xshape) != 2 or xshape[0] != 1 or len(yshape) != 2 or yshape[0] != 1:
        raise ValueError("Only batch-one rank-two inputs and outputs supported")
    n, k = xshape[1], yshape[1]
    if len(w1.dims) != 2:
        raise ValueError("Expected first weight matrix")
    h = w1.dims[1]
    if not 1 <= n <= 16 or not 1 <= h <= 32 or not 2 <= k <= 8:
        raise ValueError("Model exceeds ZEW-AI-1 shape bounds")
    if (len(labels) != k or len(set(labels)) != k
            or any(not re.fullmatch(r"[A-Za-z][A-Za-z0-9_-]{0,31}", label) for label in labels)):
        raise ValueError("Provide exact unique output labels")

    def array(tensor, dtype, dims):
        if tensor.data_type != dtype or list(tensor.dims) != dims:
            raise ValueError("Incorrect initializer dtype or dimensions")
        value = numpy_helper.to_array(tensor)
        if list(value.shape) != dims:
            raise ValueError("Invalid initializer storage")
        return value

    for tensor, expected_value in ((lo, 0), (hi, 127), (divisor, 8)):
        if int(array(tensor, T.INT32, []).item()) != expected_value:
            raise ValueError("Graph does not implement the exact integer activation")
    a = array(w1, T.INT8, [n, h]).T.ravel().tolist()
    b = array(b1, T.INT32, [h]).tolist()
    c = array(w2, T.INT8, [h, k]).T.ravel().tolist()
    d = array(b2, T.INT32, [k]).tolist()
    if any(abs(v) > 1000000 for v in b + d):
        raise ValueError("Bias exceeds bounded accumulator policy")
    onnx.checker.check_model(model, full_check=True)
    def csv(values):
        return ",".join(map(str, values))
    result = "\n".join(["ZEW-AI-1", "shape=" + csv([n, h, k]),
                        "labels=" + csv(labels), "w1=" + csv(a), "b1=" + csv(b),
                        "w2=" + csv(c), "b2=" + csv(d)]) + "\n"
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--model", required=True, type=Path)
    parser.add_argument("--labels", required=True, help="Comma-separated output identifiers")
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--reviewed-local-runtime", action="store_true",
                        help="Confirm independent review of exact optional host environment and model rights")
    args = parser.parse_args()
    if not args.reviewed_local_runtime:
        parser.error("Use an independently reviewed local ONNX environment; no automatic installation")
    if args.output.suffix != ".zewai":
        parser.error("Select a fresh .zewai output")
    raw = read_bounded(args.model)
    text = convert(raw, args.labels.split(","))
    with args.output.open("x", encoding="utf-8", newline="\n") as stream:
        stream.write(text)
    print("ONNX source SHA-256:", hashlib.sha256(raw).hexdigest())
    print("ZEW-AI-1 SHA-256:", hashlib.sha256(text.encode("utf-8")).hexdigest())
    print("CONVERTED_ONLY; no independent licence or runtime qualification")


if __name__ == "__main__":
    main()
