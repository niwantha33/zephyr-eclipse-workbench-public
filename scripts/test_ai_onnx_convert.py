#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Opt-in real ONNX conversion regression; requires reviewed local ONNX/numpy."""
from pathlib import Path
import sys
import unittest

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "firmware/ai/cpu_demo"))
import train
import ai_onnx_convert as converter


def fixture():
    import numpy as np
    import onnx
    from onnx import TensorProto as T, helper as H, numpy_helper as N
    w, b = train.train()
    arrays = [
        ("w1", np.asarray(train.W1, dtype=np.int8).T.copy()),
        ("b1", np.asarray(train.B1, dtype=np.int32)),
        ("lo", np.asarray(0, dtype=np.int32)), ("hi", np.asarray(127, dtype=np.int32)),
        ("divisor", np.asarray(8, dtype=np.int32)),
        ("w2", np.asarray(w, dtype=np.int8).T.copy()), ("b2", np.asarray(b, dtype=np.int32)),
    ]
    nodes = [
        H.make_node("MatMulInteger", ["x", "w1"], ["a"]),
        H.make_node("Add", ["a", "b1"], ["b"]),
        H.make_node("Clip", ["b", "lo", "hi"], ["c"]),
        H.make_node("Div", ["c", "divisor"], ["d"]),
        H.make_node("Cast", ["d"], ["e"], to=T.UINT8),
        H.make_node("MatMulInteger", ["e", "w2"], ["f"]),
        H.make_node("Add", ["f", "b2"], ["y"]),
    ]
    graph = H.make_graph(nodes, "original-synthetic",
        [H.make_tensor_value_info("x", T.UINT8, [1, 4])],
        [H.make_tensor_value_info("y", T.INT32, [1, 3])],
        initializer=[N.from_array(a, name) for name, a in arrays])
    return H.make_model(graph, ir_version=8, opset_imports=[H.make_opsetid("", 13)])


class OnnxConversionTests(unittest.TestCase):
    def test_exact_original_model(self):
        expected = (ROOT / "firmware/ai/cpu_demo/synthetic.zewai").read_text(encoding="utf-8")
        self.assertEqual(converter.convert(fixture().SerializeToString(), ["idle", "normal", "anomaly"]),
                         expected)

    def test_unsupported_graphs(self):
        import onnx
        from onnx import numpy_helper
        import numpy as np
        labels = ["idle", "normal", "anomaly"]
        model = fixture()
        model.graph.initializer[4].CopyFrom(numpy_helper.from_array(np.asarray(7, dtype=np.int32), "divisor"))
        with self.assertRaises(ValueError):
            converter.convert(model.SerializeToString(), labels)
        model = fixture()
        model.graph.node[0].domain = "custom"
        with self.assertRaises(ValueError):
            converter.convert(model.SerializeToString(), labels)
        model = fixture()
        tensor = model.graph.initializer[0]
        tensor.data_location = onnx.TensorProto.EXTERNAL
        tensor.external_data.add(key="location", value="external.bin")
        with self.assertRaises(ValueError):
            converter.convert(model.SerializeToString(), labels)
        with self.assertRaises(ValueError):
            converter.convert(fixture().SerializeToString(), ["x", "x", "z"])


if __name__ == "__main__":
    unittest.main()
