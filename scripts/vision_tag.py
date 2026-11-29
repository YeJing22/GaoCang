#!/usr/bin/env python3
"""
稿仓 GaoCang · 电脑端离线二次元语义增量打标脚本（WD14 ONNX）

默认读取 D:\\ArtVault，按主图 sha256 增量扫描并原子写入：
  <vault>/meta/vision_tags.json
写盘后 Syncthing 会自动同步到手机端，手机搜索页无需重启即可直接检索中/英文画面标签。
"""

import argparse
import csv
import json
import os
import sys
import time
from pathlib import Path

import numpy as np
import onnxruntime as ort
from PIL import Image
from tqdm import tqdm

MAX_TAGS_PER_ART = 24


def load_tags_csv(csv_path: Path) -> list[tuple[str, int]]:
    tags: list[tuple[str, int]] = []
    with csv_path.open("r", encoding="utf-8", newline="") as f:
        reader = csv.reader(f)
        for row in reader:
            if not row or row[0].strip().lower() == "tag_id":
                continue
            if len(row) >= 3:
                name = row[1].strip()
                try:
                    cat = int(row[2].strip())
                except ValueError:
                    cat = 0
                if name:
                    tags.append((name, cat))
    return tags


def collect_primary_images(vault: Path) -> list[tuple[str, Path]]:
    artworks_dir = vault / "meta" / "artworks"
    thumbs_dir = vault / "thumbs"
    blobs_dir = vault / "blobs"
    if not artworks_dir.is_dir():
        raise FileNotFoundError(f"未找到稿件目录：{artworks_dir}")

    seen: set[str] = set()
    items: list[tuple[str, Path]] = []
    for jf in sorted(artworks_dir.glob("*.json")):
        try:
            data = json.loads(jf.read_text(encoding="utf-8"))
        except Exception:
            continue
        versions = data.get("versions") or []
        if not isinstance(versions, list) or not versions:
            continue
        primary = next((v for v in versions if isinstance(v, dict) and v.get("primary")), versions[0])
        if not isinstance(primary, dict):
            continue
        sha = str(primary.get("blob") or "").strip()
        if not sha or sha in seen:
            continue
        seen.add(sha)

        # 优先缩略图（w640.webp 对 448x448 输入足够清晰且解码极快），缺失回退原图
        thumb = thumbs_dir / f"{sha}.w640.webp"
        if thumb.is_file():
            items.append((sha, thumb))
            continue
        ext = str(primary.get("ext") or "png").lstrip(".")
        blob = blobs_dir / sha[:2] / f"{sha}.{ext}"
        if blob.is_file():
            items.append((sha, blob))
    return items


def preprocess_wd14(img_path: Path, size: int, is_nchw: bool) -> np.ndarray:
    with Image.open(img_path) as im:
        im = im.convert("RGBA")
        # 透明底铺白（WD14 官方规范）
        canvas = Image.new("RGB", im.size, (255, 255, 255))
        canvas.paste(im, mask=im.split()[3])

        w, h = canvas.size
        max_dim = max(w, h)
        square = Image.new("RGB", (max_dim, max_dim), (255, 255, 255))
        square.paste(canvas, ((max_dim - w) // 2, (max_dim - h) // 2))
        if max_dim != size:
            square = square.resize((size, size), Image.Resampling.BICUBIC)

        arr = np.asarray(square, dtype=np.float32)
        # RGB -> BGR, 0..255
        arr = arr[:, :, ::-1]
        if is_nchw:
            arr = np.transpose(arr, (2, 0, 1))
        return np.expand_dims(arr, axis=0)


def write_json_atomic(path: Path, data: dict[str, list[str]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(path.suffix + ".tmp")
    tmp.write_text(json.dumps(data, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    os.replace(tmp, path)


def pick_providers(force_cpu: bool) -> list[str]:
    if force_cpu:
        return ["CPUExecutionProvider"]
    avail = ort.get_available_providers()
    preferred = ["CUDAExecutionProvider", "DmlExecutionProvider", "OpenVINOExecutionProvider", "CPUExecutionProvider"]
    chosen = [p for p in preferred if p in avail]
    return chosen or ["CPUExecutionProvider"]


def main() -> int:
    parser = argparse.ArgumentParser(description="稿仓电脑端 WD14 离线增量语义打标")
    parser.add_argument("--vault", default=r"D:\ArtVault", help="稿仓根目录（默认 D:\\ArtVault）")
    parser.add_argument(
        "--model-dir",
        default=r"D:\ArtVault\Models\wd-eva02-large-tagger-v3",
        help="WD14 模型目录（含 model.onnx 与 selected_tags.csv）",
    )
    parser.add_argument("--threshold", type=float, default=0.35, help="置信度阈值（默认 0.35）")
    parser.add_argument("--limit", type=int, default=0, help="最多处理张数（0 表示全部增量）")
    parser.add_argument("--rebuild", action="store_true", help="忽略已有索引，全量重跑")
    parser.add_argument("--cpu", action="store_true", help="强制使用 CPU 推理")
    args = parser.parse_args()

    vault = Path(args.vault)
    model_dir = Path(args.model_dir)
    onnx_path = model_dir / "model.onnx"
    csv_path = model_dir / "selected_tags.csv"
    if not onnx_path.is_file():
        onnx_candidates = list(model_dir.glob("*.onnx"))
        if onnx_candidates:
            onnx_path = onnx_candidates[0]
        else:
            print(f"[错误] 未找到 ONNX 模型：{model_dir}", file=sys.stderr)
            return 1
    if not csv_path.is_file():
        csv_candidates = list(model_dir.glob("*.csv"))
        if csv_candidates:
            csv_path = csv_candidates[0]
        else:
            print(f"[错误] 未找到标签表 CSV：{model_dir}", file=sys.stderr)
            return 1

    out_path = vault / "meta" / "vision_tags.json"
    existing: dict[str, list[str]] = {}
    if out_path.is_file() and not args.rebuild:
        try:
            raw = json.loads(out_path.read_text(encoding="utf-8"))
            if isinstance(raw, dict):
                existing = {str(k): list(v) for k, v in raw.items() if isinstance(v, list)}
        except Exception as e:
            print(f"[警告] 读取已有索引失败，将重新创建：{e}")

    all_items = collect_primary_images(vault)
    pending = [(sha, p) for sha, p in all_items if sha not in existing]
    if args.limit > 0:
        pending = pending[: args.limit]

    print(f"稿仓目录：{vault}")
    print(f"模型文件：{onnx_path.name}（总稿件主图 {len(all_items)} 张，已有索引 {len(existing)} 张，本次待处理 {len(pending)} 张）")
    if not pending:
        print("全部稿件均已打标，无需重复处理。")
        return 0

    tag_defs = load_tags_csv(csv_path)
    providers = pick_providers(args.cpu)
    print(f"推理后端：{providers}")

    sess_opts = ort.SessionOptions()
    sess_opts.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL
    session = ort.InferenceSession(str(onnx_path), sess_options=sess_opts, providers=providers)
    print(f"实际启用后端：{session.get_providers()}")

    inp = session.get_inputs()[0]
    input_name = inp.name
    shape = inp.shape
    is_nchw = len(shape) == 4 and shape[1] == 3 and shape[3] != 3
    img_size = int(shape[2] if is_nchw else shape[1]) if len(shape) == 4 and isinstance(shape[2 if is_nchw else 1], int) else 448

    t0 = time.perf_counter()
    processed = 0
    dirty = False
    try:
        for sha, img_path in tqdm(pending, desc="WD14 打标", unit="张"):
            try:
                tensor = preprocess_wd14(img_path, img_size, is_nchw)
                probs = session.run(None, {input_name: tensor})[0][0]
                limit = min(len(probs), len(tag_defs))
                hits = [
                    (tag_defs[i][0], float(probs[i]))
                    for i in range(limit)
                    if tag_defs[i][1] == 0 and float(probs[i]) >= args.threshold
                ]
                hits.sort(key=lambda x: x[1], reverse=True)
                existing[sha] = [name for name, _ in hits[:MAX_TAGS_PER_ART]]
                processed += 1
                dirty = True
                if processed % 25 == 0:
                    write_json_atomic(out_path, existing)
                    dirty = False
            except Exception as e:
                print(f"\n[跳过] {img_path.name}: {e}", file=sys.stderr)
    except KeyboardInterrupt:
        print("\n收到中断信号，正在保存已完成进度…")
    finally:
        if dirty:
            write_json_atomic(out_path, existing)

    elapsed = time.perf_counter() - t0
    speed = processed / elapsed if elapsed > 0 else 0.0
    print(f"\n完成！本次新增 {processed} 张，总索引 {len(existing)} 张，耗时 {elapsed:.1f}s（{speed:.2f} 张/秒）。")
    print(f"同步索引已写入：{out_path}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
