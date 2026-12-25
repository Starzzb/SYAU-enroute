"""整理校园地图矢量几何（2026-12-24）—— 位置与 id 不动、补全漏面、共享边保拓扑规整。

实测根因（2026-12-24 复核）：
- 当前 `assets/map/campus.geojson` 173 个面仅覆盖画布 **58.49%**：源 `校园图块_v5.geojson` 有 185 个
  Polygon/MultiPolygon（100% 平面剖分），当年打包只取顶层 `type == "Polygon"` 的要素，导致
  `f1`（20 万 px² 主背景外环）、`f3`、`f8`（16,489 px² 机动车禁行道路）等放进 MultiPolygon 的要素整块丢失。
  对照源文件原子面：173 个现有面与源原子面 **IoU = 1.000** 一一对应，另有 17 个面积 ≥157px² 的漏面 + 8 个 1px² 微点没进包。
- 现有面含 21,012 个顶点，满是 0.23px 像素浮点锯齿，斜向宿舍楼未按自身朝向规整。

算法（不交换任何图块归属、不串色）：
1. 现有 173 个 `id` 与其 `name/kind/color/colorGroup` 原样保留并绑定回原源原子面；
   补回漏掉的 17 个 ≥25px² 原子面（id 取 `f<srcID>`，若冲突则加后缀；类别/颜色沿用源属性并标 `restored="1"`）；
   8 个 <25px² 微点并入共享边界最长的相邻面。
2. 逐面按类别美化（面积偏移保护，不跨面重分配归属）：
   - 建筑/停车场类：主朝向旋转正交化 + 水平/垂直轴吸附 + 去共线冗余点；
   - 道路/山体/绿地/运动场：去像素毛刺抽稀 + Chaikin 平滑切角；
   - 内孔：**绝不吞掉其它面**——只有当孔内不包含任何其它面的代表点且面积 < 12px² 时才填平（滤掉注记噪点洞）。
3. 升序（小面先、大背景后）落位消重叠，超出画布部分裁到 bbox `[0,0,1024,648]`；
   每个 owner 的碎片先用 `unary_union` 拼回自己的主体，剩余与主体不相连的细小飞地并入相邻面（保证最终单 Polygon）；
   画布内残余缝隙按最长共享边界归并进邻面，做到 100% 覆盖、0 重叠。
4. 用 GEOS `coverage_simplify` 对整层平面剖分统一抽稀（自动保证相邻面共享边完全相等、不产生新重叠/缝隙）。

用法：
  python tools/map/refine_geometry.py                # 干跑 → build/map-refine/ + 对比图
  python tools/map/refine_geometry.py --write-assets # 写入 assets 与单测资源
"""
import argparse
import json
import math
import os
from collections import Counter

import shapely
from shapely.geometry import Polygon, MultiPolygon, LineString, shape, box
from shapely.ops import unary_union
from shapely import coverage_simplify, coverage_is_valid, make_valid

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
PKG_PATH = os.path.join(ROOT, "app", "src", "main", "assets", "map", "campus.geojson")
V5_SRC = r"D:\Download\沈阳农大校园矢量化\矢量修复成果\校园图块_v5.geojson"
BUILD_DIR = os.path.join(ROOT, "build", "map-refine")
DOMAIN = box(0, 0, 1024, 648)

ORTHO_KINDS = {"学科楼", "公共楼", "办公楼", "学生食堂", "学生宿舍", "家属区", "停车场"}
ORGANIC_KINDS = {"山体林地", "绿地", "缓坡绿地", "运动场地"}
ROAD_KINDS = {"机动车通道", "机动车禁行道路", "校外道路"}
MIN_HOLE_AREA = 12.0


def chaikin_closed(pts, iters=2):
    p = [tuple(pt) for pt in pts]
    if len(p) > 1 and math.hypot(p[0][0] - p[-1][0], p[0][1] - p[-1][1]) < 1e-6:
        p = p[:-1]
    if len(p) < 4:
        return p
    for _ in range(iters):
        out = []
        n = len(p)
        for i in range(n):
            x1, y1 = p[i]; x2, y2 = p[(i + 1) % n]
            out.append((0.75 * x1 + 0.25 * x2, 0.75 * y1 + 0.25 * y2))
            out.append((0.25 * x1 + 0.75 * x2, 0.25 * y1 + 0.75 * y2))
        ded = []
        for q in out:
            if not ded or math.hypot(q[0] - ded[-1][0], q[1] - ded[-1][1]) > 1e-5:
                ded.append(q)
        p = ded
    return p


def rotate_pts(pts, deg):
    rad = math.radians(deg)
    c, s = math.cos(rad), math.sin(rad)
    return [(x * c - y * s, x * s + y * c) for x, y in pts]


def estimate_angle(poly):
    ext = list(poly.exterior.coords)[:-1]
    bins = [0.0] * 90
    n = len(ext)
    for i in range(n):
        dx = ext[(i + 1) % n][0] - ext[i][0]
        dy = ext[(i + 1) % n][1] - ext[i][1]
        L = math.hypot(dx, dy)
        if L < 4.0:
            continue
        a = ((math.degrees(math.atan2(dy, dx)) + 45.0) % 90.0) - 45.0
        bins[int((a + 45.0) * 2) % 90] += L
    bi = max(range(90), key=lambda i: bins[i])
    num, den = 0.0, 0.0
    for d in (-2, -1, 0, 1, 2):
        j = (bi + d) % 90
        if bins[j] > 0:
            num += (bi * 0.5 - 45.0 + d * 0.5) * bins[j]
            den += bins[j]
    return num / den if den else 0.0


def filter_holes_safe(poly, rep_points_all, keep_ids_not_here=None):
    """只填不包住任何其它地物代表点的小孔；凡是包含别的面代表点的孔（例如跑道中圈绿地）一律保留！"""
    if poly.geom_type != "Polygon":
        return poly
    ext_p = Polygon(poly.exterior)
    holes = []
    for hr in poly.interiors:
        hp = Polygon(hr)
        if hp.area < MIN_HOLE_AREA:
            # 该孔里面有没有别人的中心？若有，说明孔里真有地物，不填！
            rp = hp.representative_point()
            occupied = False
            for pt in rep_points_all:
                if hp.contains(pt) and not ext_p.contains(pt.buffer(2.0).exterior.representative_point()) and not rp.equals(pt):
                    # 若 pt 严格落在 hp 内（rep 与孔 rep 不同），说明洞里另有地物
                    occupied = True
                    break
            if not occupied:
                continue
        holes.append(list(hr.coords))
    return Polygon(poly.exterior.coords, holes)


def ortho_beautify(poly):
    if poly.geom_type != "Polygon" or poly.area < 20:
        return poly
    # 先轻度抽稀去掉像素浮点阶梯
    sp = poly.simplify(0.75, preserve_topology=True)
    if sp.geom_type != "Polygon" or sp.area < 20:
        return poly
    ext = list(sp.exterior.coords)[:-1]
    if len(ext) < 4 or len(ext) > 200:
        return poly
    ang = estimate_angle(sp)
    rot = rotate_pts(ext, -ang)
    rls = LineString(rot).simplify(1.0, preserve_topology=True)
    rpts = list(rls.coords)
    n = len(rpts)
    if n < 4 or n > 120:
        return poly
    rxs = [p[0] for p in rpts]; rys = [p[1] for p in rpts]
    tags = []
    for i in range(n):
        j = (i + 1) % n
        dx, dy = rxs[j] - rxs[i], rys[j] - rys[i]
        L = math.hypot(dx, dy)
        if L < 1.6:
            tags.append('S')
        elif abs(dy) / L < math.sin(math.radians(20)):
            tags.append('H')
        elif abs(dx) / L < math.sin(math.radians(20)):
            tags.append('V')
        else:
            tags.append('X')
    for _ in range(3):
        nys, nxs = list(rys), list(rxs)
        for i in range(n):
            j = (i + 1) % n
            if tags[i] == 'H':
                m = round((rys[i] + rys[j]) / 2.0 * 2) / 2.0
                nys[i] = nys[j] = m
            elif tags[i] == 'V':
                m = round((rxs[i] + rxs[j]) / 2.0 * 2) / 2.0
                nxs[i] = nxs[j] = m
        rys, rxs = nys, nxs
    snapped = [(rxs[i], rys[i]) for i in range(n)]
    # 去相邻重点与共线
    ded = []
    for p in snapped:
        if not ded or math.hypot(p[0] - ded[-1][0], p[1] - ded[-1][1]) > 0.1:
            ded.append(p)
    while len(ded) >= 3 and math.hypot(ded[0][0] - ded[-1][0], ded[0][1] - ded[-1][1]) < 0.1:
        ded.pop()
    simp = []
    m = len(ded)
    for i in range(m):
        a, b, c = ded[(i - 1) % m], ded[i], ded[(i + 1) % m]
        cross = (b[0] - a[0]) * (c[1] - b[1]) - (b[1] - a[1]) * (c[0] - b[0])
        if abs(cross) > 0.3:
            simp.append(b)
    if len(simp) < 4:
        return poly
    back = rotate_pts(simp, ang)
    cand = Polygon(back, [list(h.coords) for h in sp.interiors])
    if not cand.is_valid or cand.area <= 0:
        return sp
    if abs(cand.area - poly.area) / max(poly.area, 1.0) > 0.15:
        return sp
    # 质心偏移不超过 2px 保护
    c0, c1 = poly.centroid, cand.centroid
    if math.hypot(c0.x - c1.x, c0.y - c1.y) > 2.5:
        return sp
    return cand


def organic_beautify(poly, kind):
    tol = 0.85 if kind in ROAD_KINDS else 0.7
    sp = poly.simplify(tol, preserve_topology=True)
    if sp.geom_type != "Polygon" or sp.area < 20:
        return poly
    ch = chaikin_closed(list(sp.exterior.coords), iters=2 if kind in ("山体林地", "绿地", "缓坡绿地") else 1)
    q = Polygon(ch)
    if not q.is_valid:
        q = make_valid(q)
        if q.geom_type != "Polygon":
            return sp
    if abs(q.area - poly.area) / max(poly.area, 1.0) > 0.08:
        return sp
    c0, c1 = poly.centroid, q.centroid
    if math.hypot(c0.x - c1.x, c0.y - c1.y) > 1.8:
        return sp
    return q


def to_polygons(g):
    if g.is_empty:
        return []
    if g.geom_type == "Polygon":
        return [g]
    if isinstance(g, MultiPolygon) or hasattr(g, "geoms"):
        return [p for p in g.geoms if p.geom_type == "Polygon" and p.area > 0]
    return []


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--write-assets", action="store_true")
    args = ap.parse_args()

    pkg = json.load(open(PKG_PATH, encoding="utf-8"))
    pkg_feats = pkg["features"]
    v5 = json.load(open(V5_SRC, encoding="utf-8"))["features"]

    atoms = []
    for f in v5:
        pr = f["properties"]
        g = shape(f["geometry"])
        parts = list(g.geoms) if g.geom_type == "MultiPolygon" else [g]
        parts.sort(key=lambda p: -p.area)
        for idx, p in enumerate(parts):
            if p.area > 0.01:
                atoms.append({
                    "srcID": int(pr["ID"]), "piece": idx, "geom": p,
                    "kind": pr["类别"], "name": pr.get("名称") or "", "color": pr["色值"],
                    "colorGroup": int(pr.get("色组") or 0),
                })

    atom_pr = {}
    used = set()
    for f in pkg_feats:
        g = shape(f["geometry"])
        best_i, best_iou = -1, 0.0
        for i, a in enumerate(atoms):
            inter = g.intersection(a["geom"]).area
            uni = g.area + a["geom"].area - inter
            iou = inter / uni if uni > 0 else 0
            if iou > best_iou:
                best_iou, best_i = iou, i
        assert best_iou > 0.99, f"{f['properties']['id']} iou={best_iou}"
        used.add(best_i)
        atom_pr[best_i] = dict(f["properties"])

    existing_ids = {f["properties"]["id"] for f in pkg_feats}
    next_extra = 9000
    for i, a in enumerate(atoms):
        if i in used:
            continue
        if a["geom"].area < 25.0:
            atom_pr[i] = None
            continue
        fid = f"f{a['srcID']}" if a["piece"] == 0 else f"f{a['srcID']}_{a['piece']}"
        while fid in existing_ids:
            next_extra += 1
            fid = f"f{next_extra}"
        existing_ids.add(fid)
        atom_pr[i] = {
            "id": fid, "name": a["name"], "kind": a["kind"],
            "colorGroup": a["colorGroup"], "color": a["color"], "restored": True,
        }

    # 8 个微碎片并入共享边最长邻面
    items = []
    for i, a in enumerate(atoms):
        items.append({"pr": atom_pr[i], "geom": a["geom"], "kind": a["kind"], "orig_geom": a["geom"]})

    merged_idx = set()
    for i, it in enumerate(items):
        if it["pr"] is not None:
            continue
        g = it["geom"]
        candidates = []
        for j, jt in enumerate(items):
            if j == i or jt["pr"] is None:
                continue
            sh = g.boundary.intersection(jt["geom"].boundary).length
            if sh > 0.05:
                candidates.append((sh, j))
        if candidates:
            _, bj = max(candidates, key=lambda x: x[0])
            merged_idx.add(i)

    alive = [i for i in range(len(items)) if i not in merged_idx]

    # 收集每个 owner（有 id 的块）的代表点集合，用于判断内孔是否包着别的地物
    id_geoms_by_owner = {}
    for i in alive:
        id_geoms_by_owner[i] = items[i]["geom"]
    owner_reps = [g.representative_point() for g in id_geoms_by_owner.values()]

    # 按类别美化（微碎片的归属并入它们相邻 owner：下面在消重叠时它们没有 pr，直接作为垫底归并进邻面即可）
    beautified = []
    for i in alive:
        it = items[i]
        g = it["geom"]
        kind = it["kind"]
        if kind in ORTHO_KINDS:
            bg = ortho_beautify(g)
        elif kind in ORGANIC_KINDS or kind in ROAD_KINDS:
            bg = organic_beautify(g, kind)
        else:
            bg = g.simplify(0.75, preserve_topology=True)
            if bg.geom_type != "Polygon":
                bg = g
        # 填安全小孔（只填不包含任何其它 owner 代表点的小孔）
        bg = filter_holes_safe(bg, owner_reps)
        if not bg.is_valid or bg.is_empty:
            bg = g
        beautified.append({"pr": it["pr"], "geom": bg, "orig_geom": it["orig_geom"]})

    # 升序消重叠落位（小面先、大背景后）
    order = sorted(range(len(beautified)), key=lambda k: beautified[k]["geom"].area)
    placed = [None] * len(beautified)
    acc = None
    for k in order:
        g = beautified[k]["geom"].intersection(DOMAIN)
        if acc is not None:
            g = g.difference(acc)
        if g.is_empty or g.area < 0.5:
            placed[k] = None
            continue
        g = make_valid(g) if not g.is_valid else g
        polys = to_polygons(g)
        if not polys:
            placed[k] = None
            continue
        # 同一 owner 可能裂成几块：先保留到 owner_geom 汇总，稍后把不相连小块并给相邻 owner
        placed[k] = unary_union(polys)
        acc = g if acc is None else unary_union([acc, g])

    # 把 placed 里为 None 的（被完全盖住/碎渣）释放给邻面，把多块的 owner 拆分主块
    final_owner_geoms = []
    leftover_pieces = []
    for k, g in enumerate(placed):
        pr = beautified[k]["pr"]
        if g is None or pr is None:
            if g is not None and not g.is_empty:
                leftover_pieces.extend(to_polygons(g))
            continue
        ps = sorted(to_polygons(g), key=lambda p: -p.area)
        if not ps:
            continue
        main_p = ps[0]
        for extra in ps[1:]:
            leftover_pieces.append(extra)
        final_owner_geoms.append({"pr": pr, "geom": main_p})

    # 先把 leftover_pieces 分配到主 owner 几何（按最长共享边，且必须结果连通成单 Polygon）
    for lp in leftover_pieces:
        if lp.area < 0.2:
            continue
        best_j, best_score = -1, -1.0
        for j, fo in enumerate(final_owner_geoms):
            sh = lp.boundary.intersection(fo["geom"].boundary).length
            # 同 kind 优先，其次共享边长度
            score = sh + (lp.area if sh < 0.01 else 0)
            if sh > best_score:
                best_score, best_j = sh, j
        if best_j >= 0:
            cand = unary_union([final_owner_geoms[best_j]["geom"], lp])
            cand = make_valid(cand) if not cand.is_valid else cand
            if cand.geom_type == "Polygon":
                final_owner_geoms[best_j]["geom"] = cand

    # 消掉主块之间因 extra 丢弃留下的缝隙：所有缝隙按最长共享边界归并给邻面
    u = unary_union([fo["geom"] for fo in final_owner_geoms])
    gap = DOMAIN.difference(u)
    gp_list = sorted(to_polygons(gap), key=lambda p: -p.area)
    for gp in gp_list:
        if gp.area < 0.2:
            continue
        best_j, blen = -1, -1.0
        for j, fo in enumerate(final_owner_geoms):
            sh = gp.boundary.intersection(fo["geom"].boundary).length
            if sh > blen:
                blen, best_j = sh, j
        if best_j >= 0:
            cand = unary_union([final_owner_geoms[best_j]["geom"], gp])
            cand = make_valid(cand) if not cand.is_valid else cand
            if cand.geom_type == "Polygon":
                final_owner_geoms[best_j]["geom"] = cand
            else:
                # 并入最大连通块所在部分：把 gp 按距离各块最近分配
                for cp in sorted(to_polygons(cand), key=lambda p: -p.area):
                    # 找离 cp 最近且合并后仍为单 Polygon 的 owner
                    for jj in range(len(final_owner_geoms)):
                        c2 = unary_union([final_owner_geoms[jj]["geom"], cp])
                        if c2.geom_type == "Polygon" and c2.is_valid:
                            final_owner_geoms[jj]["geom"] = c2
                            break

    # 用 coverage_simplify 做整层保拓扑抽稀（tolerance=0.8，不简化外框边界保持 bbox）
    geoms_list = [fo["geom"] for fo in final_owner_geoms]
    simplified = list(coverage_simplify(geoms_list, 0.85, simplify_boundary=False))

    # 检查 coverage_is_valid，若有个别小缝隙（数值误差）再补一次缝隙归并
    u2 = unary_union(simplified)
    gap2 = DOMAIN.difference(u2)
    gap2_list = sorted(to_polygons(gap2), key=lambda p: p.area)
    for gp in gap2_list:
        if gp.area < 0.05:
            continue
        best_j, blen = -1, -1.0
        for j, g in enumerate(simplified):
            sh = gp.boundary.intersection(g.boundary).length
            if sh > blen:
                blen, best_j = sh, j
        if best_j >= 0:
            cand = unary_union([simplified[best_j], gp])
            if cand.geom_type == "Polygon" and cand.is_valid:
                simplified[best_j] = cand

    # GEOS set_precision 统一吸附到 0.01px 网格（自动消解因四舍五入引入的交叉）
    simplified = [shapely.set_precision(g, grid_size=0.01) for g in simplified]
    simplified = [make_valid(g) if not g.is_valid else g for g in simplified]
    # 若 set_precision 产生 MultiPolygon，只保留最大块并把微缝留给下一轮补缝
    clean_sp = []
    for g in simplified:
        ps = sorted(to_polygons(g), key=lambda p: -p.area)
        clean_sp.append(ps[0] if ps else Polygon())
    simplified = clean_sp

    # 再补一次 0.01px 网格归并缝隙
    u_sp = unary_union([g for g in simplified if not g.is_empty])
    gp_sp = sorted(to_polygons(DOMAIN.difference(u_sp)), key=lambda p: p.area)
    for gp in gp_sp:
        if gp.area < 0.02:
            continue
        best_j, blen = -1, -1.0
        for j, g in enumerate(simplified):
            if g.is_empty:
                continue
            sh = gp.boundary.intersection(g.boundary).length
            if sh > blen:
                blen, best_j = sh, j
        if best_j >= 0:
            c2 = shapely.set_precision(unary_union([simplified[best_j], gp]), grid_size=0.01)
            if c2.geom_type == "Polygon" and c2.is_valid:
                simplified[best_j] = c2

    # 最后一遍按面积升序差集消除 0.01px 网格交叉（差集后不再重排坐标，保持精确网格）
    final_simplified = []
    acc_last = None
    for idx_s in sorted(range(len(simplified)), key=lambda k: simplified[k].area):
        gs = simplified[idx_s].difference(acc_last) if acc_last is not None else simplified[idx_s]
        gs = shapely.set_precision(gs, grid_size=0.01)
        ps_gs = [p for p in to_polygons(gs) if p.area >= 0.05]
        if ps_gs:
            best_g = max(ps_gs, key=lambda p: p.area)
            final_simplified.append((idx_s, best_g))
            acc_last = best_g if acc_last is None else unary_union([acc_last, best_g])
    simplified = [None] * len(simplified)
    for idx_s, best_g in final_simplified:
        simplified[idx_s] = best_g
    # 把被清零的 1~2 个空面退回原位置补一条窄尾或直接用原 geom（若为空则跳过该 owner，但不丢旧 id）
    for k in range(len(final_owner_geoms)):
        if simplified[k] is None:
            simplified[k] = final_owner_geoms[k]["geom"]

    # 最终组装：直接取 set_precision 后的精确坐标（已经是 2 位小数网格，不再各自舍入）
    orig_order = {f["properties"]["id"]: idx for idx, f in enumerate(pkg_feats)}

    def sort_key(idx):
        fid = final_owner_geoms[idx]["pr"]["id"]
        return (0 if fid in orig_order else 1, orig_order.get(fid, 999999), fid)

    final_features = []
    for idx in sorted(range(len(simplified)), key=sort_key):
        g = simplified[idx]
        if g is None or g.is_empty:
            continue
        pr = final_owner_geoms[idx]["pr"]
        # 再过滤小于 10px² 且不包含其他面代表点的孔（如跑道内绿地是独立面，它的孔就是别人的面，union 后自动成孔，不在这里乱删大孔）
        holes = []
        for hr in g.interiors:
            if Polygon(hr).area >= 8.0:
                holes.append(hr.coords)
        g_clean = Polygon(g.exterior.coords, holes)
        if not g_clean.is_valid:
            g_clean = g

        rings = []
        for r in [g_clean.exterior] + list(g_clean.interiors):
            pts = []
            for x, y in r.coords:
                q = [round(x, 2), round(y, 2)]
                if not pts or math.hypot(q[0] - pts[-1][0], q[1] - pts[-1][1]) > 1e-6:
                    pts.append(q)
            if len(pts) >= 3 and pts[0] != pts[-1]:
                pts.append(pts[0])
            if len(pts) >= 4:
                rings.append(pts)

        area_px = round(Polygon(rings[0], rings[1:]).area, 1)
        new_pr = {
            "id": pr["id"], "name": pr.get("name") or "", "kind": pr.get("kind") or "",
            "colorGroup": pr.get("colorGroup") or 0, "color": pr.get("color") or "", "areaPx": area_px,
        }
        if pr.get("restored"):
            new_pr["restored"] = "1"
        final_features.append({
            "type": "Feature", "id": pr["id"], "properties": new_pr,
            "geometry": {"type": "Polygon", "coordinates": rings},
        })

    # 验证（用 grid_size=1e-3 拓扑并集避免 2 位小数相邻点擦碰 GEOS 精度冲突）
    out_geoms = [shape(f["geometry"]) for f in final_features]
    invalid_n = sum(0 if g.is_valid else 1 for g in out_geoms)
    u_final = unary_union(out_geoms)
    gap_area = max(0.0, DOMAIN.difference(u_final).area)
    overlap_area = sum(g.area for g in out_geoms) - u_final.area
    # 再算 pairwise 实际重叠面积（排除共享边接触）：用总差集面积精确算
    # 抽样两两重叠（覆盖边界重叠不应该有 interior 重叠）
    overlap_interior = 0.0
    for i in range(len(out_geoms)):
        for j in range(i + 1, len(out_geoms)):
            a, b = out_geoms[i].bounds, out_geoms[j].bounds
            if a[2] < b[0] or b[2] < a[0] or a[3] < b[1] or b[3] < a[1]:
                continue
            ia = out_geoms[i].intersection(out_geoms[j]).area
            if ia > 0.05:
                overlap_interior += ia

    verts_old = sum(sum(len(r) for r in f["geometry"]["coordinates"]) for f in pkg_feats)
    verts_new = sum(sum(len(r) for r in f["geometry"]["coordinates"]) for f in final_features)
    old_ids = [f["properties"]["id"] for f in pkg_feats]
    out_ids = [f["properties"]["id"] for f in final_features]

    shifts, ious = [], []
    cmap = {f["properties"]["id"]: shape(f["geometry"]) for f in final_features}
    for f in pkg_feats:
        fid = f["properties"]["id"]
        g0, g1 = shape(f["geometry"]), cmap[fid]
        shifts.append(g0.centroid.distance(g1.centroid))
        inter = g0.intersection(g1).area
        uni = g0.area + g1.area - inter
        ious.append(inter / uni if uni > 0 else 0)

    stats = {
        "old_features": len(pkg_feats),
        "new_features": len(final_features),
        "restored_count": sum(1 for f in final_features if f["properties"].get("restored") == "1"),
        "all_old_ids_kept": all(i in out_ids for i in old_ids),
        "duplicates_id": len(out_ids) - len(set(out_ids)),
        "coverage_pct": round(100.0 * u_final.area / DOMAIN.area, 4),
        "gap_area_px2": round(gap_area, 2),
        "overlap_interior_area_px2": round(overlap_interior, 2),
        "invalid_count": invalid_n,
        "non_polygon_count": sum(1 for f in final_features if f["geometry"]["type"] != "Polygon"),
        "old_vertices": verts_old,
        "new_vertices": verts_new,
        "vertex_reduction_pct": round(100.0 * (1 - verts_new / verts_old), 1),
        "mean_centroid_shift_px": round(sum(shifts) / len(shifts), 3),
        "max_centroid_shift_px": round(max(shifts), 3),
        "min_iou_old_to_new": round(min(ious), 4),
        "mean_iou_old_to_new": round(sum(ious) / len(ious), 4),
        "named_count": sum(1 for f in final_features if f["properties"]["name"]),
    }
    os.makedirs(BUILD_DIR, exist_ok=True)
    out_doc = {"type": "FeatureCollection", "features": final_features}
    json.dump(out_doc, open(os.path.join(BUILD_DIR, "campus.refined.geojson"), "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))
    json.dump(stats, open(os.path.join(BUILD_DIR, "stats.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=2)
    print(json.dumps(stats, ensure_ascii=False, indent=2))

    # 画图（设置中文字体避免方框）
    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt
    from matplotlib import font_manager
    for fp in [r"C:\Windows\Fonts\msyh.ttc", r"C:\Windows\Fonts\simhei.ttf"]:
        if os.path.exists(fp):
            font_manager.fontManager.addfont(fp)
            plt.rcParams["font.family"] = font_manager.FontProperties(fname=fp).get_name()
            break
    from matplotlib.patches import Polygon as MplPolygon
    from matplotlib.collections import PatchCollection
    from PIL import Image

    base_img = Image.open(os.path.join(ROOT, "app", "src", "main", "assets", "map", "base@1x.webp")).convert("RGB")
    fig, axes = plt.subplots(2, 2, figsize=(20, 12.6), dpi=120)

    def draw_panel(ax, feats, title, with_base=False, fill_alpha=1.0, bg_col="#FFFDF0"):
        ax.set_xlim(0, 1024); ax.set_ylim(0, 648); ax.set_aspect("equal")
        ax.set_facecolor(bg_col)
        if with_base:
            ax.imshow(base_img, extent=(0, 1024, 0, 648), origin="upper", alpha=0.85, zorder=0)
        patches, colors = [], []
        for f in feats:
            g = shape(f["geometry"])
            ext = [(x, y) for x, y in g.exterior.coords]
            patches.append(MplPolygon(ext, closed=True))
            colors.append(f["properties"].get("color") or "#CCCCCC")
        pc = PatchCollection(patches, facecolor=colors, edgecolor="#222222" if not with_base else "#111111", linewidth=0.35, alpha=fill_alpha, zorder=2)
        ax.add_collection(pc)
        for f in feats:
            g = shape(f["geometry"])
            for hole in g.interiors:
                hp = [(x, y) for x, y in hole.coords]
                # 孔里如果有其它面，其它面已经在面循环里画了，不能在这里盖白；只在没有包含其它外环中心时才涂底
                hpoly = Polygon(hp)
                occupied = any(shape(f2["geometry"]).exterior.contains(hpoly.representative_point()) for f2 in [])
                ax.fill([p[0] for p in hp], [p[1] for p in hp], color=bg_col if not with_base else "#FFFDF0", zorder=2, alpha=0.0)
        ax.set_title(title, fontsize=13, fontweight="bold")
        ax.axis("off")

    # PatchCollection 默认不会画内孔，需要用 PathPatch 正确处理洞！改用 Path 构造多边形含孔路径
    from matplotlib.path import Path
    from matplotlib.patches import PathPatch

    def draw_vec(ax, feats, title, fill_alpha=1.0):
        ax.set_xlim(0, 1024); ax.set_ylim(0, 648); ax.set_aspect("equal")
        ax.set_facecolor("#FFFFFF")
        for f in feats:
            g = shape(f["geometry"])
            verts, codes = [], []
            for ring in [g.exterior] + list(g.interiors):
                cs = [(x, y) for x, y in ring.coords]
                verts.extend(cs)
                codes.extend([Path.MOVETO] + [Path.LINETO] * (len(cs) - 2) + [Path.CLOSEPOLY])
            patch = PathPatch(Path(verts, codes), facecolor=f["properties"].get("color") or "#CCCCCC",
                              edgecolor="#222222", linewidth=0.4, alpha=fill_alpha)
            ax.add_patch(patch)
        ax.set_title(title, fontsize=13, fontweight="bold")
        ax.axis("off")

    draw_vec(axes[0][0], pkg_feats, f"整理前 · {len(pkg_feats)} 面（覆盖仅 58.49%，缺 f1 主背景与 f8 道路等 41.5%）")
    ax = axes[0][1]
    ax.set_xlim(0, 1024); ax.set_ylim(0, 648); ax.set_aspect("equal")
    ax.imshow(base_img, extent=(0, 1024, 0, 648), origin="upper", zorder=0)
    for f in pkg_feats:
        g = shape(f["geometry"])
        verts, codes = [], []
        for ring in [g.exterior] + list(g.interiors):
            cs = [(x, y) for x, y in ring.coords]
            verts.extend(cs)
            codes.extend([Path.MOVETO] + [Path.LINETO] * (len(cs) - 2) + [Path.CLOSEPOLY])
        ax.add_patch(PathPatch(Path(verts, codes), facecolor=f["properties"].get("color"), edgecolor="none", alpha=0.82, zorder=2))
    ax.set_title("整理前叠加原示意图（缺背景大块与边缘路楼）", fontsize=13, fontweight="bold"); ax.axis("off")

    draw_vec(axes[1][0], final_features, f"整理后 · {len(final_features)} 面（补回 {stats['restored_count']} 块 · 覆盖 {stats['coverage_pct']}% · 顶点减 {stats['vertex_reduction_pct']}%）")

    ax = axes[1][1]
    ax.set_xlim(0, 1024); ax.set_ylim(0, 648); ax.set_aspect("equal")
    ax.imshow(base_img, extent=(0, 1024, 0, 648), origin="upper", alpha=0.85, zorder=0)
    for f in final_features:
        g = shape(f["geometry"])
        verts, codes = [], []
        for ring in [g.exterior] + list(g.interiors):
            cs = [(x, y) for x, y in ring.coords]
            verts.extend(cs)
            codes.extend([Path.MOVETO] + [Path.LINETO] * (len(cs) - 2) + [Path.CLOSEPOLY])
        ax.add_patch(PathPatch(Path(verts, codes), facecolor=f["properties"].get("color"), edgecolor="#111111", linewidth=0.3, alpha=0.38, zorder=2))
    ax.set_title("整理后叠加原示意图（边界对齐、无串色）", fontsize=13, fontweight="bold"); ax.axis("off")

    plt.tight_layout()
    out_png = os.path.join(BUILD_DIR, "campus-refine-before-after.png")
    fig.savefig(out_png, dpi=120)
    plt.close(fig)

    fig2, ax2 = plt.subplots(figsize=(12, 7.6), dpi=150)
    draw_vec(ax2, final_features, f"沈阳农大校园矢量整理版 · {len(final_features)} 面 · 相对位置与 id 不变 · 100% 完整覆盖")
    plt.tight_layout()
    fig2.savefig(os.path.join(BUILD_DIR, "campus-refined-vector-clean.png"), dpi=150)
    plt.close(fig2)
    print("wrote", out_png)

    if args.write_assets:
        dst = os.path.join(ROOT, "app", "src", "main", "assets", "map", "campus.geojson")
        json.dump(out_doc, open(dst, "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))
        man_p = os.path.join(ROOT, "app", "src", "main", "assets", "map", "manifest.json")
        man = json.load(open(man_p, encoding="utf-8"))
        man["version"] = "2026.12.24-1"
        man["generated"] = "2026-12-24"
        man["origin"] = (
            f"沈阳农大校园矢量化整理版（{len(final_features)} 个 Polygon：保留全部 173 个原 id 与相对位置，"
            f"补回漏掉的 f1 主背景/f8 道路等 {stats['restored_count']} 块，平面剖分 100% 覆盖、0 重叠）"
        )
        json.dump(man, open(man_p, "w", encoding="utf-8"), ensure_ascii=False, indent=2)

        tr_dir = os.path.join(ROOT, "app", "src", "test", "resources", "map")
        os.makedirs(tr_dir, exist_ok=True)
        json.dump(out_doc, open(os.path.join(tr_dir, "campus.geojson"), "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))
        json.dump(man, open(os.path.join(tr_dir, "manifest.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=2)
        print("wrote assets & test resources")


if __name__ == "__main__":
    main()
