"""YuNet (OpenCV zoo, face_detection_yunet_2023mar.onnx, MIT) -> TFLite, rebuilt layer by layer for NHWC.
In: 1 x 640 x 640 x 3, BGR 0..255. Out: 1 x 8400 x 15 = score, box (dx, dy, log w, log h), five points (dx, dy),
all in cells: 80 x 80 of 8 px, then 40 x 40 of 16 px, then 20 x 20 of 32 px, row by row.
usage: convert_yunet.py <in.onnx> <out.tflite>   (needs onnx, tensorflow)"""
import sys

import numpy as np
import onnx
import tensorflow as tf
from onnx import helper, numpy_helper

graph = onnx.load(sys.argv[1]).graph
weights = {t.name: numpy_helper.to_array(t) for t in graph.initializer}


class YuNet(tf.Module):
    @tf.function(input_signature=[tf.TensorSpec([1, 640, 640, 3], tf.float32)])
    def __call__(self, picture):
        t = {graph.input[0].name: picture}
        for n in graph.node:
            a = {x.name: helper.get_attribute_value(x) for x in n.attribute}
            x = t.get(n.input[0]) if n.input else None
            if n.op_type == "Conv":
                w = weights[n.input[1]]
                p, s = a["pads"], a["strides"]
                if any(p):
                    x = tf.pad(x, [[0, 0], [p[0], p[2]], [p[1], p[3]], [0, 0]])
                if a.get("group", 1) == 1:
                    y = tf.nn.conv2d(x, w.transpose(2, 3, 1, 0), s, "VALID")
                else:
                    assert a["group"] == w.shape[0] and w.shape[1] == 1
                    y = tf.nn.depthwise_conv2d(x, w.transpose(2, 3, 0, 1), [1, *s, 1], "VALID")
                y = tf.nn.bias_add(y, weights[n.input[2]]) if len(n.input) > 2 else y
            elif n.op_type == "Relu":
                y = tf.nn.relu(x)
            elif n.op_type == "Sigmoid":
                y = tf.sigmoid(x)
            elif n.op_type == "MaxPool":
                y = tf.nn.max_pool2d(x, 2, 2, "VALID")
            elif n.op_type == "Resize":
                y = tf.compat.v1.image.resize_nearest_neighbor(x, [x.shape[1] * 2, x.shape[2] * 2])
            elif n.op_type == "Add":
                y = x + t[n.input[1]]
            elif n.op_type == "Transpose":
                y = x  # already channels last
            elif n.op_type == "Reshape":
                y = tf.reshape(x, [1, -1, x.shape[-1]])
            elif n.op_type in ("Constant", "Identity"):
                continue
            else:
                raise ValueError(n.op_type)
            t[n.output[0]] = y
        all_of = lambda name: tf.concat([t[f"{name}_{s}"] for s in (8, 16, 32)], 1)
        return tf.concat([tf.sqrt(all_of("cls") * all_of("obj")), all_of("bbox"), all_of("kps")], 2)


net = YuNet()
made = tf.lite.TFLiteConverter.from_concrete_functions([net.__call__.get_concrete_function()], net).convert()
open(sys.argv[2], "wb").write(made)

# Same answers as the original?
import onnxruntime as ort

x = np.random.RandomState(0).rand(1, 640, 640, 3).astype(np.float32) * 255
o = dict(zip([v.name for v in graph.output], ort.InferenceSession(sys.argv[1]).run(None, {graph.input[0].name: x.transpose(0, 3, 1, 2)})))
cat = lambda n: np.concatenate([o[f"{n}_{s}"] for s in (8, 16, 32)], 1)
want = np.concatenate([np.sqrt(cat("cls") * cat("obj")), cat("bbox"), cat("kps")], 2)
it = tf.lite.Interpreter(model_content=made)
it.allocate_tensors()
it.set_tensor(it.get_input_details()[0]["index"], x)
it.invoke()
got = it.get_tensor(it.get_output_details()[0]["index"])
print(len(made), "bytes", got.shape, "largest difference", float(np.abs(got - want).max()))
