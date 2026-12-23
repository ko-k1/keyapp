#!/usr/bin/env python3
"""Builds the model that chooses between Mozc's conversions (assets/ranker/ranker.lm).

It is the character language model out of Mitsume v1 nano, with 8-bit weights.
Its other parts (dictionary, lattice, pruner) replace Mozc and are not used.

    build-ranker-model.py [BUNDLE_DIR]

BUNDLE_DIR holds model.safetensors, config.json and vocab.json of the revision
below; without it they are downloaded. The layout is read by native/ranker.c.
"""
import array
import hashlib
import json
import pathlib
import struct
import sys
import tempfile
import urllib.request

REVISION = "439969321d08f1a198bb0ce77cb933d98b35bd3f"
SOURCE = "https://huggingface.co/sizumita/mitsume-v1-nano/resolve/" + REVISION + "/"
MODEL_SHA256 = "1033a6026f485999dbfff62eac9aed7956bcdbcb2ab6f8a6eace09eb7d6f9a79"
OUTPUT = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/assets/ranker"


def main():
    if len(sys.argv) > 2:
        sys.exit(__doc__)
    if len(sys.argv) == 2:
        build(pathlib.Path(sys.argv[1]))
        return
    with tempfile.TemporaryDirectory() as folder:
        for name in ("model.safetensors", "config.json", "vocab.json"):
            urllib.request.urlretrieve(SOURCE + name, pathlib.Path(folder) / name)
        build(pathlib.Path(folder))


def build(bundle):
    raw = (bundle / "model.safetensors").read_bytes()
    if hashlib.sha256(raw).hexdigest() != MODEL_SHA256:
        sys.exit("model.safetensors is not that of revision " + REVISION)
    start = 8 + struct.unpack("<Q", raw[:8])[0]
    index = json.loads(raw[8:start])
    config = json.loads((bundle / "config.json").read_text())["lm"]["shared"]
    vocabulary = json.loads((bundle / "vocab.json").read_text("utf-8"))
    used = set()

    def tensor(name, *shape):
        entry = index["lm.shared." + name]
        if entry["dtype"] != "F16" or entry["shape"] != list(shape):
            sys.exit(f"unexpected tensor {name}: {entry}")
        used.add("lm.shared." + name)
        first, last = entry["data_offsets"]
        return struct.unpack(f"<{(last - first) // 2}e", raw[start + first:start + last])

    width, layers, ffn = config["d_model"], config["layers"], config["unique_ffn_dims"]
    common, rare_width = config["emb_cutoff"], config["tail_dim"]
    rare = config["vocab_size"] - common
    head_width = width // config["heads"]
    qkv = (config["heads"] + 2 * config["kv_heads"]) * head_width
    shape = (width, layers, ffn, common, rare, rare_width, qkv, config["attn_map"])
    if shape != (512, 6, [640, 640, 576, 640, 640, 640], 3072, 4387, 64, 768, [0, 1, 0, 1, 0, 1]):
        sys.exit(f"native/ranker.c is written for another shape than {shape}")

    projection = tensor("emb_tail_proj.weight", width, rare_width)
    floats = list(tensor("norm.weight", width))
    for layer in range(layers):
        floats += tensor(f"layers.{layer}.ln1.weight", width)
        floats += tensor(f"layers.{layer}.ln2.weight", width)
    floats += [projection[i * rare_width + t] for t in range(rare_width) for i in range(width)]

    matrices = [("emb_head", common, width), ("emb_tail", rare, rare_width)]
    for i in range(2):
        matrices += [(f"attns.{i}.qkv", qkv, width), (f"attns.{i}.proj", width, width)]
    for i, inner in enumerate(ffn):
        matrices += [(f"ffns.{i}.fc_gate", inner, width), (f"ffns.{i}.fc_up", inner, width),
                     (f"ffns.{i}.fc_down", width, inner)]
    scales, weights = [], array.array("b")
    for name, rows, columns in matrices:
        values = tensor(name + ".weight", rows, columns)
        for i in range(0, rows * columns, columns):
            row = values[i:i + columns]
            scale = max(map(abs, row)) / 127
            scales.append(scale)
            weights.extend([round(v / scale) if scale else 0 for v in row])
    unused = {name for name in index if name.startswith("lm.shared.")} - used
    if unused:
        sys.exit(f"tensors nobody reads: {sorted(unused)}")

    # A few entries are pairs of code points; they are never looked up.
    characters = [ord(c) if len(c) == 1 else 0 for c in vocabulary]
    model = b"".join([b"KAMITSU1", struct.pack(f"<{len(characters)}I", *characters),
                      struct.pack(f"<{len(floats)}f", *floats),
                      struct.pack(f"<{len(scales)}f", *scales), weights.tobytes()])
    OUTPUT.mkdir(parents=True, exist_ok=True)
    (OUTPUT / "ranker.lm").write_bytes(model)
    print(f"{OUTPUT / 'ranker.lm'}: {len(model)} bytes, sha256 {hashlib.sha256(model).hexdigest()}")


if __name__ == "__main__":
    main()
