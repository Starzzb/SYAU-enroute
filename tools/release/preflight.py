#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""在调用 Gradle 之前做 10 秒静态预检（只读，不启动 Gradle，不改任何文件）。

检查项：
  ① Kotlin 语法初筛（轻量 lexer：括号配平、未闭合字面量/注释、常见拼接残留）
  ② R.drawable.* / R.mipmap.* 与 XML 资源引用是否存在
  ③ 顶层类/嵌套成员与 import 是否能解析；git 已删除顶层类是否仍有残留引用
  ④ app/build.gradle.kts 的 versionCode 是否等于 400 + (mNN - 32) * 10
  ⑤ 当前是否已有 Gradle 进程在运行（防撞锁）

用法：
  python tools/release/preflight.py [--root 仓库根目录] [--deleted-symbols A,B]
  ⑥ 装饰几何集中在 ui/kit：非 ui/kit 页面文件禁手写 PathMeasure / arcTo（Enr* 组件替代）
退出码：0 = 全部通过；1 = 有失败项。输出固定 UTF-8。
"""

from __future__ import annotations

import argparse
import ast
import bisect
import json
import os
import re
import subprocess
import sys
import time
from pathlib import Path

try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    sys.stderr.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

MAX_DETAILS = 40
DEFAULT_ROOT = Path(__file__).resolve().parents[2]

# Gradle 命令行特征（小写匹配）
GRADLE_MARKERS = (
    "gradledaemon",
    "org.gradle.launcher",
    "gradle-launcher",
    "org.gradle.wrapper",
    "gradlewrapper",
    "gradle-8.11.1",
    "gradle-8.",
)


# ─────────────────────────────── ① Kotlin 轻量 lexer ───────────────────────────────

def mask_kotlin(src: str):
    """把注释/字符串/字符字面量/反引号标识符替换为空格（保留换行与代码）。

    同时检查 ()[]{} 配平与未闭合的注释/字符串/字符/反引号。
    返回 (masked, errors[(line, message)])。
    对 Kotlin 字符串模板 ${...} 递归按代码处理，允许其中出现括号与嵌套字符串。
    """
    n = len(src)
    out = [" "] * n
    errors = []
    i = 0
    line = 1

    mode = "code"           # code | line_comment | block_comment | string | raw | char | backtick
    block_start = 1
    block_depth = 0
    str_start = 1
    expr_stack = []         # [saved_mode, brace_depth_inside_expr, start_line]
    brackets = []           # [(char, line)]
    opens = "([{"
    pairs = {")": "(", "]": "[", "}": "{"}

    while i < n:
        ch = src[i]

        if mode == "code":
            if ch == "\n":
                out[i] = "\n"
                line += 1
                i += 1
                continue

            if ch == "/" and i + 1 < n and src[i + 1] == "/":
                out[i] = " "
                out[i + 1] = " "
                i += 2
                mode = "line_comment"
                continue
            if ch == "/" and i + 1 < n and src[i + 1] == "*":
                out[i] = " "
                out[i + 1] = " "
                i += 2
                mode = "block_comment"
                block_depth = 1
                block_start = line
                continue
            if ch == '"':
                if src.startswith('"""', i):
                    out[i] = out[i + 1] = out[i + 2] = " "
                    i += 3
                    mode = "raw"
                    str_start = line
                    continue
                out[i] = " "
                i += 1
                mode = "string"
                str_start = line
                continue
            if ch == "'":
                out[i] = " "
                i += 1
                mode = "char"
                str_start = line
                continue
            if ch == "`":
                out[i] = " "
                i += 1
                mode = "backtick"
                str_start = line
                continue

            if ch in opens:
                if ch == "{" and expr_stack:
                    expr_stack[-1][1] += 1
                brackets.append((ch, line))
                out[i] = ch
                i += 1
                continue

            if ch in ")]}":
                # ${...} 模板表达式结束：最外层 '}' 归还给字符串，不算代码括号
                if ch == "}" and expr_stack and expr_stack[-1][1] == 0:
                    saved_mode, _depth, _tmpl_line = expr_stack.pop()
                    mode = saved_mode
                    out[i] = " "
                    i += 1
                    continue
                if ch == "}" and expr_stack:
                    expr_stack[-1][1] -= 1
                if not brackets:
                    errors.append((line, "多余的 '%s'" % ch))
                else:
                    op, op_line = brackets.pop()
                    if pairs[ch] != op:
                        errors.append(
                            (line, "括号不匹配：第 %d 行 '%s' 与第 %d 行 '%s'" % (op_line, op, line, ch))
                        )
                out[i] = ch
                i += 1
                continue

            out[i] = ch
            i += 1

        elif mode == "line_comment":
            if ch == "\n":
                out[i] = "\n"
                line += 1
                mode = "code"
            else:
                out[i] = " "
            i += 1

        elif mode == "block_comment":
            # Kotlin 支持嵌套块注释（KDoc 里的 `history/*.json` 会开一层，必须配对）。
            if ch == "\n":
                out[i] = "\n"
                line += 1
                i += 1
                continue
            if ch == "/" and i + 1 < n and src[i + 1] == "*":
                out[i] = out[i + 1] = " "
                block_depth += 1
                i += 2
                continue
            if ch == "*" and i + 1 < n and src[i + 1] == "/":
                out[i] = out[i + 1] = " "
                block_depth -= 1
                i += 2
                if block_depth == 0:
                    mode = "code"
                continue
            out[i] = " "
            i += 1

        elif mode == "char":
            if ch == "\\":
                out[i] = " "
                i += 1
                if i < n:
                    if src[i] == "\n":
                        errors.append((str_start, "字符字面量未闭合"))
                        out[i] = "\n"
                        line += 1
                        i += 1
                        mode = "code"
                    else:
                        out[i] = " "
                        i += 1
                continue
            if ch == "'":
                out[i] = " "
                i += 1
                mode = "code"
                continue
            if ch == "\n":
                errors.append((str_start, "字符字面量未闭合"))
                out[i] = "\n"
                line += 1
                i += 1
                mode = "code"
                continue
            out[i] = " "
            i += 1

        elif mode == "backtick":
            if ch == "`":
                out[i] = " "
                i += 1
                mode = "code"
                continue
            if ch == "\n":
                errors.append((str_start, "反引号标识符未闭合"))
                out[i] = "\n"
                line += 1
                i += 1
                mode = "code"
                continue
            out[i] = " "
            i += 1

        else:  # string | raw
            if mode == "raw" and ch == '"':
                # 原始字符串里可能出现 `""""`：最后三个引号才闭合，前面的是内容
                j = i
                while j < n and src[j] == '"':
                    j += 1
                for k in range(i, j):
                    out[k] = " "
                run = j - i
                i = j
                if run >= 3:
                    mode = "code"
                continue
            if mode == "string":
                if ch == "\\":
                    out[i] = " "
                    i += 1
                    if i < n:
                        if src[i] == "\n":
                            # Kotlin 普通字符串不允许反斜杠续行
                            errors.append((str_start, "字符串字面量未闭合"))
                            out[i] = "\n"
                            line += 1
                            i += 1
                            mode = "code"
                        else:
                            out[i] = " "
                            i += 1
                    continue
                if ch == '"':
                    out[i] = " "
                    i += 1
                    mode = "code"
                    continue
                if ch == "\n":
                    errors.append((str_start, "字符串字面量未闭合"))
                    out[i] = "\n"
                    line += 1
                    i += 1
                    mode = "code"
                    continue

            if ch == "$" and i + 1 < n and src[i + 1] == "{":
                out[i] = out[i + 1] = " "
                expr_stack.append([mode, 0, str_start])
                mode = "code"
                i += 2
                continue
            if ch == "\n":
                out[i] = "\n"
                line += 1
                i += 1
                continue
            out[i] = " "
            i += 1

    if mode == "block_comment":
        errors.append((block_start, "块注释未闭合"))
    elif mode in ("string", "raw", "char", "backtick"):
        errors.append((str_start, "字符串 / 字符 / 反引号字面量未闭合"))
    if expr_stack:
        errors.append((expr_stack[-1][2], "字符串模板 ${...} 未闭合"))
    for op, op_line in brackets[:20]:
        errors.append((op_line, "未闭合的 '%s'" % op))
    if len(brackets) > 20:
        errors.append((brackets[20][1], "……还有 %d 个未闭合括号" % (len(brackets) - 20)))

    errors.sort(key=lambda e: (e[0], e[1]))
    return "".join(out), errors


CONFLICT_RE = re.compile(r"^(<{7}|={7}|>{7})(\s|$)")
RESIDUE_TOKEN_RE = re.compile(
    r"\b(?:oldText|newText)\b|<<<\s*(?:REPLACE|END|START)|>>>\s*(?:REPLACE|END)"
)
CLOSERS_ONLY_RE = re.compile(r"^[\)\]\},;\s]+$")
TRAILING_MULTI_CLOSE_RE = re.compile(r"\}\s*\}\s*[\)\],;]*$")
MODIFIER_START_RE = re.compile(r"^Modifier(?![A-Za-z0-9_])")
CONTINUATION_PREV_ENDINGS = ("(", ",", "=", ".", ":", "->", "[", "{")


def scan_residue(rel: str, raw_lines, code_lines):
    """常规拼接残留：返回 [(line, message)]，行号 1-based。"""
    issues = []
    for idx, raw in enumerate(raw_lines, 1):
        if CONFLICT_RE.match(raw):
            issues.append((idx, "疑似冲突标记：%s" % raw.strip()[:60]))

    prev_code = ""
    for idx, code in enumerate(code_lines, 1):
        cs = code.strip()
        if not cs:
            continue

        m = RESIDUE_TOKEN_RE.search(cs)
        if m:
            issues.append((idx, "拼接残留标记 '%s'" % m.group(0)))

        # 仅由闭括号/分隔符组成且含 ≥2 个 '}' 的行：正常嵌套结尾不会这样单独成行
        if cs.count("}") >= 2 and CLOSERS_ONLY_RE.fullmatch(cs):
            issues.append((idx, "疑似多余的闭括号行：%s" % cs[:60]))
        elif cs.count("}") >= 2 and "{" not in cs and TRAILING_MULTI_CLOSE_RE.search(cs):
            issues.append((idx, "行尾连续闭括号且本行无开括号：%s" % cs[:60]))
        elif "}}}" in cs and "{" not in cs:
            issues.append((idx, "疑似多余的连续闭括号：%s" % cs[:60]))

        # 行首 Modifier 且上一行不是参数列表 / 赋值 / 链式 / lambda 上下文
        if MODIFIER_START_RE.match(cs) and not re.match(r"^Modifier\s*=", cs):
            prev = prev_code.rstrip()
            if prev and not prev.endswith(CONTINUATION_PREV_ENDINGS):
                # 上一行以 return / -> 等结尾放行；`@Annotation` 行也放行
                if not prev.endswith(("return", "->")) and not prev.startswith("@"):
                    issues.append((idx, "孤立的 Modifier 起始行（上一行：%s）" % prev[-40:]))

        prev_code = code
    return issues


# ─────────────────────────────── ② 资源引用 ───────────────────────────────

def collect_resources(res_root: Path):
    drawables = set()
    mipmaps = set()
    if not res_root.is_dir():
        return drawables, mipmaps
    for d in res_root.iterdir():
        if not d.is_dir():
            continue
        name = d.name
        if name == "drawable" or name.startswith("drawable-"):
            target = drawables
        elif name == "mipmap" or name.startswith("mipmap-"):
            target = mipmaps
        else:
            continue
        for f in d.iterdir():
            if not f.is_file() or f.name.startswith("."):
                continue
            fn = f.name
            low = fn.lower()
            if low.endswith(".9.png"):
                stem = fn[:-6]
            elif low.endswith(".9.webp"):
                stem = fn[:-7]
            else:
                stem = f.stem
            if stem:
                target.add(stem)
    return drawables, mipmaps


R_REF_RE = re.compile(r"(?<![A-Za-z0-9_])R\.(drawable|mipmap)\.([A-Za-z_][A-Za-z0-9_]*)")
XML_REF_RE = re.compile(r"@(drawable|mipmap)/([A-Za-z0-9_.]+)")
XML_COMMENT_RE = re.compile(r"<!--.*?-->", re.S)


def check_resources(root: Path, records):
    res_root = root / "app/src/main/res"
    drawables, mipmaps = collect_resources(res_root)
    issues = []
    kt_ref_count = 0
    xml_ref_count = 0

    def has_ref(kind, name):
        return name in (drawables if kind == "drawable" else mipmaps)

    for rec in records:
        rel = rec["rel"]
        for idx, line in enumerate(rec["masked"].splitlines(), 1):
            for m in R_REF_RE.finditer(line):
                start = m.start()
                prefix = line[max(0, start - 8):start]
                if prefix.endswith("android."):
                    continue
                kind, name = m.group(1), m.group(2)
                kt_ref_count += 1
                if not has_ref(kind, name):
                    issues.append((rel, idx, "R.%s.%s 不存在" % (kind, name)))

    if res_root.is_dir():
        for f in sorted(res_root.rglob("*.xml")):
            raw = f.read_text(encoding="utf-8-sig", errors="replace")
            cleaned = XML_COMMENT_RE.sub(lambda m: "\n" * m.group(0).count("\n"), raw)
            rel = f.relative_to(root).as_posix()
            for m in XML_REF_RE.finditer(cleaned):
                kind, name = m.group(1), m.group(2)
                # 去掉误带的扩展名（正常 XML 引用不带扩展名）
                name = re.sub(r"\.(?:png|webp|jpg|jpeg|xml)$", "", name, flags=re.I)
                start = m.start()
                prefix = cleaned[max(0, start - 10):start]
                if prefix.endswith("android:"):
                    continue
                xml_ref_count += 1
                line_no = cleaned.count("\n", 0, start) + 1
                if not has_ref(kind, name):
                    issues.append((rel, line_no, "@%s/%s 不存在" % (kind, name)))

    issues.sort(key=lambda x: (x[0], x[1], x[2]))
    stats = "drawable %d / mipmap %d，引用 Kotlin %d + XML %d" % (
        len(drawables), len(mipmaps), kt_ref_count, xml_ref_count)
    return issues, stats


# ─────────────────────────────── ③ 声明与 import 解析 ───────────────────────────────

TOKEN_RE = re.compile(r"::|@|[A-Za-z_][A-Za-z0-9_]*|[{}()\[\];,=:.<>]")
ENUM_ENTRY_FOLLOW = ("(", ",", "{", "}", ";", "<")
NON_ENTRY_PREV = {
    "@", "::", ".", ":", "=", "fun", "val", "var", "class", "interface", "object",
    "typealias", "enum", "annotation", "data", "sealed", "value", "inline", "operator",
    "infix", "const", "lateinit", "override", "open", "abstract", "private", "internal",
    "public", "protected", "companion", "suspend", "tailrec", "external", "expect",
    "actual", "inner",
}
PACKAGE_RE = re.compile(r"(?m)^\s*package\s+([A-Za-z_][A-Za-z0-9_.]*)")
IMPORT_RE = re.compile(
    r"(?m)^\s*import\s+([A-Za-z_][A-Za-z0-9_.]*(?:\.\*)?)(?:\s+as\s+([A-Za-z_][A-Za-z0-9_]*))?"
)
MODIFIER_WORDS = {
    "public", "internal", "private", "protected", "expect", "actual", "external",
    "final", "open", "abstract", "sealed", "data", "enum", "annotation", "value",
    "inline", "fun", "operator", "infix", "tailrec", "suspend", "const", "lateinit",
    "override", "inner", "companion",
}


def parse_kotlin_symbols(src: str, rel: str = ""):
    """解析 Kotlin 源文件的 package、imports、顶层/嵌套声明。"""
    masked, _errs = mask_kotlin(src)
    return parse_kotlin_masked(masked, rel)


def parse_kotlin_masked(masked: str, rel: str = ""):
    """解析已 mask 的 Kotlin 代码：package、imports、顶层/嵌套声明。

    返回 dict: package, imports[(name, line, alias)], decls[(qualified, kind, line)],
              top_types[(name, line)]
    """
    pm = PACKAGE_RE.search(masked)
    package = pm.group(1) if pm else ""
    imports = []
    for m in IMPORT_RE.finditer(masked):
        line_no = masked.count("\n", 0, m.start()) + 1
        imports.append((m.group(1), line_no, m.group(2)))

    # token 流（带行号）
    tokens = []
    line = 1
    last = 0
    for m in TOKEN_RE.finditer(masked):
        line += masked.count("\n", last, m.start())
        tokens.append((m.group(0), line))
        last = m.end()

    decls = []       # (qualified, kind, line)
    top_types = []   # (name, line)
    brace_stack = []  # [('type', qual, kind)] or [('block', None, None)]
    pending_type = None  # {'qual': str, 'paren': int, 'kind': str}
    paren_depth = 0

    def current_prefix():
        """当前可声明成员的限定前缀；返回 None 表示处于不可导入的块内。"""
        if paren_depth > 0:
            return None
        if not brace_stack:
            return package
        kind, qual, _sub = brace_stack[-1]
        if kind == "type" and qual is not None:
            return qual
        return None

    i = 0
    nt = len(tokens)
    while i < nt:
        tok, tline = tokens[i]

        # enum class 体内的枚举项（Syllabus 之类）也要登记为已存在名称
        if (
            tok
            and (tok[0].isalpha() or tok[0] == "_")
            and tok not in MODIFIER_WORDS
            and tok not in ("true", "false", "null")
            and paren_depth == 0
            and brace_stack
            and brace_stack[-1][0] == "type"
            and brace_stack[-1][2] == "enum"
        ):
            prev_tok = tokens[i - 1][0] if i > 0 else ""
            nxt_tok = tokens[i + 1][0] if i + 1 < nt else ""
            if prev_tok not in NON_ENTRY_PREV and nxt_tok in ENUM_ENTRY_FOLLOW:
                decls.append((brace_stack[-1][1] + "." + tok, "enum_entry", tline))
                i += 1
                continue

        if tok == "(":
            paren_depth += 1
            i += 1
            continue
        if tok == ")":
            if paren_depth > 0:
                paren_depth -= 1
            i += 1
            continue
        if tok == "{":
            if pending_type is not None and paren_depth == pending_type["paren"]:
                brace_stack.append(("type", pending_type["qual"], pending_type.get("kind", "class")))
                pending_type = None
            else:
                brace_stack.append(("block", None, None))
            i += 1
            continue
        if tok == "}":
            if brace_stack:
                brace_stack.pop()
            pending_type = None
            i += 1
            continue

        if tok in ("class", "interface", "object", "typealias", "fun", "val", "var"):
            prefix = current_prefix()
            if prefix is None:
                i += 1
                continue

            # `Foo::class` / `x.class` 之类不是声明
            prev_tok = tokens[i - 1][0] if i > 0 else ""
            if tok == "class" and prev_tok in ("::", "."):
                i += 1
                continue
            # `fun interface Foo` 作为接口声明处理
            if tok == "fun" and i + 1 < nt and tokens[i + 1][0] == "interface":
                if i + 2 < nt and re.match(r"^[A-Za-z_]", tokens[i + 2][0]):
                    name, nline = tokens[i + 2]
                    qual = (prefix + "." + name) if prefix else name
                    decls.append((qual, "interface", nline))
                    if not brace_stack:
                        top_types.append((name, nline))
                    pending_type = {"qual": qual, "paren": paren_depth, "kind": "interface"}
                    i += 3
                    continue
                i += 2
                continue
            # `::class` 已跳过；匿名 `fun(...)` / `object : ...` 没有名字
            if tok == "fun":
                j = i + 1
                # 找参数列表的 '('；取紧邻的前一个标识符作为函数名
                while j < nt and tokens[j][0] not in ("(", "{", "}", ";"):
                    j += 1
                name = None
                nline = tline
                if j < nt and tokens[j][0] == "(" and j - 1 > i:
                    cand, cline = tokens[j - 1]
                    if re.match(r"^[A-Za-z_][A-Za-z0-9_]*$", cand) and cand not in ("fun",):
                        name = cand
                        nline = cline
                if name:
                    qual = (prefix + "." + name) if prefix else name
                    decls.append((qual, "fun", nline))
                pending_type = None
                i += 1
                continue

            if tok == "object":
                nxt = tokens[i + 1][0] if i + 1 < nt else ""
                prev_word = tokens[i - 1][0] if i > 0 else ""
                if prev_word == "companion" and not re.match(r"^[A-Za-z_][A-Za-z0-9_]*$", nxt):
                    # 匿名 companion object：成员按外层类型路径记录（Outer.member）
                    outer = prefix
                    if brace_stack and brace_stack[-1][0] == "type":
                        outer = brace_stack[-1][1]
                    qual = outer
                    pending_type = {"qual": qual, "paren": paren_depth, "kind": "object"}
                    i += 1
                    continue
                if nxt in (":", "{", "(", ")", ",", ";"):
                    # 匿名 object 表达式；后续 { 按普通 block 处理
                    pending_type = None
                    i += 1
                    continue

            if tok in ("class", "interface", "object", "typealias"):
                if i + 1 >= nt or not re.match(r"^[A-Za-z_][A-Za-z0-9_]*$", tokens[i + 1][0]):
                    i += 1
                    continue
                name, nline = tokens[i + 1]
                if name in MODIFIER_WORDS:
                    i += 1
                    continue
                qual = (prefix + "." + name) if prefix else name
                decl_kind = tok
                pending_kind = "enum" if (tok == "class" and prev_tok == "enum") else tok
                decls.append((qual, decl_kind, nline))
                if not brace_stack:
                    top_types.append((name, nline))
                if tok == "typealias":
                    pending_type = None
                else:
                    pending_type = {"qual": qual, "paren": paren_depth, "kind": pending_kind}
                i += 2
                continue

            # val / var：只记录名字，不期待类型体
            if tok in ("val", "var"):
                pending_type = None
                if i + 1 < nt and re.match(r"^[A-Za-z_][A-Za-z0-9_]*$", tokens[i + 1][0]):
                    name, nline = tokens[i + 1]
                    if name not in MODIFIER_WORDS:
                        qual = (prefix + "." + name) if prefix else name
                        decls.append((qual, "property", nline))
                i += 1
                continue

        i += 1

    return {
        "package": package,
        "imports": imports,
        "decls": decls,
        "top_types": top_types,
    }


GENERATED_SYMBOLS = {
    "cn.dkarbon.enroute.R",
    "cn.dkarbon.enroute.BuildConfig",
}
GENERATED_PACKAGES = {"cn.dkarbon.enroute"}


def build_symbol_index(records):
    packages = set()
    declared = set()   # 所有可导入的限定名（顶层 + 嵌套成员 + 枚举项）
    declared_names = set()
    parsed = []
    for rec in records:
        rel = rec["rel"]
        info = parse_kotlin_masked(rec["masked"], rel)
        rec["info"] = info
        parsed.append((rec, info))
        if info["package"]:
            packages.add(info["package"])
        for qual, _kind, _line in info["decls"]:
            declared.add(qual)
            declared_names.add(qual.rsplit(".", 1)[-1])
    packages |= GENERATED_PACKAGES
    declared |= GENERATED_SYMBOLS
    for gen in GENERATED_SYMBOLS:
        declared_names.add(gen.rsplit(".", 1)[-1])
    return parsed, packages, declared, declared_names


def resolve_import(import_name: str, packages, declared):
    """判断 import 路径能否解析到真实声明。返回 None 或失败原因字符串。"""
    if import_name in GENERATED_SYMBOLS:
        return None
    if import_name.endswith(".*"):
        prefix = import_name[:-2]
        if prefix in packages or prefix in declared or prefix in GENERATED_SYMBOLS:
            return None
        return "包/对象 %s 不存在" % prefix

    parts = import_name.split(".")
    # 若整条就是已知声明
    if import_name in declared:
        return None
    # 从最长前缀开始，看是否有 package + 首符号，再逐级解析嵌套成员
    for split in range(len(parts) - 1, 0, -1):
        pkg = ".".join(parts[:split])
        if pkg not in packages:
            continue
        first = parts[split]
        head = pkg + "." + first
        if head not in declared:
            continue
        cur = head
        ok = True
        for seg in parts[split + 1:]:
            cur = cur + "." + seg
            if cur not in declared:
                ok = False
                break
        if ok:
            return None
        return "未找到成员 %s（%s 存在）" % (cur, head)
    return "未找到声明 %s" % import_name


def run_git(root: Path, args, timeout=8):
    try:
        p = subprocess.run(
            ["git", "-C", str(root)] + list(args),
            stdout=subprocess.PIPE, stderr=subprocess.PIPE,
            timeout=timeout,
        )
        if p.returncode != 0:
            return None, p.stderr.decode("utf-8", "replace").strip()
        return p.stdout, None
    except Exception as exc:  # noqa: BLE001
        return None, str(exc)


JAVA_TYPE_RE = re.compile(
    r"\b(?:class|interface|enum|record)\s+([A-Za-z_][A-Za-z0-9_]*)"
)


def collect_deleted_symbols(root: Path, extra_spec):
    """从 git 已删除的 .kt/.java 顶层类型提取类名 + 可选的额外符号列表。"""
    names = set()
    notes = []
    if extra_spec:
        spec = extra_spec.strip()
        if spec:
            p = Path(spec)
            if p.is_file():
                raw_items = p.read_text(encoding="utf-8-sig", errors="replace").splitlines()
            else:
                raw_items = re.split(r"[,\s]+", spec)
            for item in raw_items:
                item = item.strip()
                if item and not item.startswith("#"):
                    names.add(item.rsplit(".", 1)[-1])

    out, err = run_git(root, ["diff", "--diff-filter=D", "--name-only", "--", "app/src"])
    if out is None:
        notes.append("git 不可用，跳过历史删除类检查")
        return names, notes

    deleted_paths = [
        line.strip() for line in out.decode("utf-8", "replace").splitlines()
        if line.strip().endswith((".kt", ".java"))
    ]
    for rel in deleted_paths:
        shown, show_err = run_git(root, ["show", "HEAD:%s" % rel])
        if shown is None:
            notes.append("无法读取已删除文件历史 %s：%s" % (rel, show_err))
            continue
        text = shown.decode("utf-8-sig", "replace")
        if rel.endswith(".kt"):
            info = parse_kotlin_symbols(text, rel)
            for name, _line in info["top_types"]:
                names.add(name)
        else:
            masked = re.sub(r"/\*.*?\*/", " ", text, flags=re.S)
            masked = re.sub(r"//[^\n]*", " ", masked)
            for m in JAVA_TYPE_RE.finditer(masked):
                names.add(m.group(1))
    return names, notes


def check_symbols(root: Path, records, extra_deleted):
    parsed, packages, declared, declared_names = build_symbol_index(records)

    issues = []
    import_count = 0
    for rec, info in parsed:
        rel = rec["rel"]
        for name, line_no, _alias in info["imports"]:
            if not name.startswith("cn.dkarbon.enroute."):
                continue
            import_count += 1
            reason = resolve_import(name, packages, declared)
            if reason:
                issues.append((rel, line_no, "import %s：%s" % (name, reason)))

    # 历史已删除的顶层类：当前源码中若仍有词边界引用则报错。
    # 同名符号若已在新位置（如 enum 项）重新声明，则不再视为「已删除」。
    deleted_names, notes = collect_deleted_symbols(root, extra_deleted)
    deleted_checked = sorted(n for n in deleted_names if n not in declared_names)
    if deleted_checked:
        pat = re.compile(r"\b(?:%s)\b" % "|".join(re.escape(n) for n in deleted_checked))
        for rec in records:
            for m in pat.finditer(rec["masked"]):
                line_no = rec["masked"].count("\n", 0, m.start()) + 1
                issues.append((rec["rel"], line_no, "已删除顶层类 %s 仍有引用" % m.group(0)))

    issues.sort(key=lambda x: (x[0], x[1], x[2]))
    stats = "import 解析 %d 条，已删除顶层类残留检查 %d 个" % (import_count, len(deleted_checked))
    if deleted_checked:
        stats += "（%s）" % ", ".join(deleted_checked[:10])
    if notes:
        stats += "；" + "；".join(notes)
    return issues, stats


# ─────────────────────────────── ④ versionCode 公式 ───────────────────────────────

def safe_eval_arith(expr: str):
    """只允许数字、空白、+-*()；把 mNN 归一化成 NN 后求值。"""
    normalized = re.sub(r"\bm(\d+)\b", r"\1", expr)
    normalized = normalized.strip()
    if not normalized or not re.fullmatch(r"[0-9\s+\-*()]+", normalized):
        return None
    try:
        tree = ast.parse(normalized, mode="eval")
    except SyntaxError:
        return None

    def ev(node):
        if isinstance(node, ast.Expression):
            return ev(node.body)
        if isinstance(node, ast.Constant) and isinstance(node.value, (int, float)):
            return node.value
        if isinstance(node, ast.UnaryOp) and isinstance(node.op, (ast.UAdd, ast.USub)):
            v = ev(node.operand)
            return +v if isinstance(node.op, ast.UAdd) else -v
        if isinstance(node, ast.BinOp) and isinstance(node.op, (ast.Add, ast.Sub, ast.Mult)):
            a, b = ev(node.left), ev(node.right)
            if isinstance(node.op, ast.Add):
                return a + b
            if isinstance(node.op, ast.Sub):
                return a - b
            return a * b
        raise ValueError("unsupported")

    try:
        return ev(tree)
    except Exception:  # noqa: BLE001
        return None


def check_version(root: Path):
    gradle = root / "app/build.gradle.kts"
    issues = []
    if not gradle.is_file():
        return [("app/build.gradle.kts", 1, "文件不存在")], "未找到 build.gradle.kts"
    raw = gradle.read_text(encoding="utf-8-sig", errors="replace")
    masked, _errs = mask_kotlin(raw)
    lines = raw.splitlines()
    masked_lines = masked.splitlines()

    def find_assignment(key):
        for idx, line in enumerate(masked_lines, 1):
            m = re.match(r"^\s*%s\s*=\s*(.+?)\s*$" % re.escape(key), line)
            if m:
                # 去行尾注释用 raw 行对照截断
                expr = m.group(1).strip()
                # 字符串内容被 mask 了，回 raw 行取 versionName
                return idx, expr, lines[idx - 1].strip()
        return None, None, None

    vc_line, _vc_masked_expr, vc_raw = find_assignment("versionCode")
    vn_line, _vn_masked_expr, vn_raw = find_assignment("versionName")
    if vc_line is None:
        issues.append(("app/build.gradle.kts", 1, "未找到 versionCode 赋值"))
    if vn_line is None:
        issues.append(("app/build.gradle.kts", 1, "未找到 versionName 赋值"))
    if issues:
        return issues, "缺少版本字段"

    m_raw = re.search(r"versionCode\s*=\s*([^\n]+)", vc_raw)
    vc_expr = m_raw.group(1).strip() if m_raw else ""
    vc_expr = re.sub(r"\s*//.*$", "", vc_expr).strip().rstrip(",")

    m_vn = re.search(r'versionName\s*=\s*"([^"]*)"', vn_raw)
    version_name = m_vn.group(1) if m_vn else ""
    m_nn = re.search(r"\+m(\d+)", version_name)
    if not m_nn:
        issues.append(("app/build.gradle.kts", vn_line, "versionName %r 缺少 +mNN 迭代标识" % version_name))
        return issues, "versionName 无 +mNN"

    # 去掉行尾注释/引号后解析 versionCode 表达式
    vc_actual = safe_eval_arith(vc_expr)
    if vc_actual is None:
        # 也允许取 raw 行中 versionCode= 后的内容
        m2 = re.search(r"versionCode\s*=\s*(\d+)\s*(?://.*)?$", vc_raw)
        if m2:
            vc_actual = int(m2.group(1))
        else:
            issues.append(("app/build.gradle.kts", vc_line, "无法解析 versionCode 表达式：%s" % vc_expr))
            return issues, "versionCode 不可解析"

    nn = int(m_nn.group(1))
    expected = 400 + (nn - 32) * 10
    if int(vc_actual) != expected:
        issues.append((
            "app/build.gradle.kts",
            vc_line,
            "versionCode=%s 与 m%d 不符：期望 400 + (%d - 32) * 10 = %d，实际 %s"
            % (vc_expr, nn, nn, expected, vc_actual),
        ))
    stats = "versionName %s (m%d) → 期望 %d，versionCode = %s → %s" % (
        version_name, nn, expected, vc_expr, vc_actual)
    return issues, stats


# ─────────────────────────────── ⑤ Gradle 进程 ───────────────────────────────

def _looks_like_gradle(cmdline: str) -> bool:
    low = (cmdline or "").lower()
    return any(marker in low for marker in GRADLE_MARKERS)


def _filter_processes(procs, skip_pids):
    if isinstance(skip_pids, int):
        skip_pids = {skip_pids}
    elif not isinstance(skip_pids, (set, list, tuple)):
        skip_pids = {skip_pids}
    hits = []
    for pid, cmd in procs:
        if pid in skip_pids:
            continue
        if not cmd:
            continue
        low = cmd.lower()
        if ("java" in low or "gradle" in low) and _looks_like_gradle(cmd):
            hits.append((pid, cmd))
    return hits


def list_gradle_processes():
    """返回 (hits[(pid, cmdline)], checked_count, method/error)。"""
    self_pid = {os.getpid(), os.getppid()}
    if os.name == "nt":
        ps_script = (
            "$ErrorActionPreference='Stop';"
            "$p=Get-CimInstance Win32_Process -Filter \"Name='java.exe' OR Name='javaw.exe'\" "
            "| Select-Object ProcessId,CommandLine;"
            "if($null -eq $p){'[]'}else{@($p)|ConvertTo-Json -Compress}"
        )
        try:
            cp = subprocess.run(
                ["powershell", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-Command", ps_script],
                stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=8,
                creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
            )
            if cp.returncode == 0:
                text = cp.stdout.decode("utf-8", "replace").strip()
                data = json.loads(text) if text else []
                if isinstance(data, dict):
                    data = [data]
                procs = []
                for item in data or []:
                    pid = item.get("ProcessId")
                    cmd = item.get("CommandLine") or ""
                    if pid is not None:
                        procs.append((int(pid), cmd))
                return _filter_processes(procs, self_pid), len(procs), "PowerShell Win32_Process"
        except Exception:
            pass
        # 兜底：wmic
        try:
            cp = subprocess.run(
                ["wmic", "process", "where", "name='java.exe'", "get", "ProcessId,CommandLine", "/format:csv"],
                stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=8,
                creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
            )
            if cp.returncode == 0:
                procs = []
                for line in cp.stdout.decode("utf-8", "replace").splitlines():
                    line = line.strip()
                    if not line or line.startswith("Node,") or "CommandLine" in line:
                        continue
                    parts = line.split(",")
                    if len(parts) >= 2:
                        cmd = ",".join(parts[1:-1]) if len(parts) > 2 else parts[1]
                        try:
                            pid = int(parts[-1])
                        except ValueError:
                            continue
                        procs.append((pid, cmd))
                return _filter_processes(procs, self_pid), len(procs), "wmic"
        except Exception:
            pass
        return [], 0, "无法枚举 java.exe 进程（PowerShell/wmic 均失败）"

    # 非 Windows：优先 psutil，再 ps
    try:
        import psutil  # type: ignore
        procs = []
        for p in psutil.process_iter(["pid", "name", "cmdline"]):
            try:
                info = p.info
                name = (info.get("name") or "").lower()
                if "java" not in name and "gradle" not in name:
                    continue
                cmd = " ".join(info.get("cmdline") or [])
                procs.append((int(info["pid"]), cmd))
            except Exception:
                continue
        return _filter_processes(procs, self_pid), len(procs), "psutil"
    except Exception:
        pass
    try:
        cp = subprocess.run(["ps", "-eo", "pid=,args="], stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=8)
        if cp.returncode == 0:
            procs = []
            for line in cp.stdout.decode("utf-8", "replace").splitlines():
                parts = line.strip().split(None, 1)
                if len(parts) == 2 and parts[0].isdigit():
                    if "java" in parts[1].lower() or "gradle" in parts[1].lower():
                        procs.append((int(parts[0]), parts[1]))
            return _filter_processes(procs, self_pid), len(procs), "ps"
    except Exception:
        pass
    return [], 0, "无法枚举 java/gradle 进程（psutil/ps 均失败）"


def check_gradle_processes():
    hits, checked, method = list_gradle_processes()
    issues = []
    if method.startswith("无法枚举"):
        issues.append(("<process>", 0, method))
        return issues, method
    for pid, cmd in hits:
        short = cmd.strip()
        if len(short) > 160:
            short = short[:157] + "..."
        issues.append(("pid %d" % pid, 0, "Gradle 进程正在运行：%s" % short))
    stats = "检查 %d 个 java/相关进程，命中 %d 个 Gradle 进程（%s）" % (checked, len(hits), method)
    return issues, stats


# ─────────────────────────────── 主流程 ───────────────────────────────

def format_details(issues, with_file=True):
    lines = []
    shown = issues[:MAX_DETAILS]
    for it in shown:
        if with_file:
            path, line_no, msg = it
            loc = path if not line_no else "%s:%d" % (path, line_no)
            lines.append("    - %s: %s" % (loc, msg))
        else:
            lines.append("    - %s" % (it,))
    if len(issues) > MAX_DETAILS:
        lines.append("    … 还有 %d 条未列出" % (len(issues) - MAX_DETAILS))
    return lines



def check_ui_geometry(records):
    """第 ⑥ 项：非 ui/kit 文件禁止手写装饰 PathMeasure；arcTo 默认阻断、数据图表可首行 @ui-kit-exempt 豁免。"""
    issues = []
    checked = 0
    for rec in records:
        rel = rec["rel"]
        if "/ui/kit/" in "/" + rel or not rel.startswith("app/src/main/java/"):
            continue
        if "@ui-kit-exempt" in rec["raw"][:400]:
            continue
        checked += 1
        for ln, code in enumerate(rec["code_lines"], 1):
            if "PathMeasure" in code:
                issues.append((rel, ln, "逐笔生长几何请使用 ui/kit 的 EnrDrawOnGlyphBox，勿在页面手写 PathMeasure"))
            elif "arcTo(" in code:
                issues.append((rel, ln, "装饰弧线请封装到 ui/kit（L 角标用 EnrCornerBracketCard）；若是数据图表扇形弧请在文件头注明 // @ui-kit-exempt: 数据图表"))
    return issues, "%d 个非 kit 页面文件已检查" % checked


def check_padding_mixing(code_lines):
    """拦截 Modifier.padding(horizontal=..., bottom=...) 这类 Compose 不允许的参数混写。"""
    import re
    issues = []
    # 去字符串后简单匹配单行或多行 .padding( 参数段
    text = "\n".join(code_lines)
    for m in re.finditer(r"\.padding\s*\(", text):
        start = m.end()
        depth = 1
        i = start
        while i < len(text) and depth > 0:
            ch = text[i]
            if ch == "(":
                depth += 1
            elif ch == ")":
                depth -= 1
            i += 1
        body = text[start:i - 1]
        kw = set(re.findall(r"(\w+)\s*=", body))
        has_h = "horizontal" in kw
        has_v = "vertical" in kw
        has_edge = bool(kw & {"start", "top", "end", "bottom"})
        if (has_h or has_v) and has_edge:
            line_no = text.count("\n", 0, m.start()) + 1
            issues.append(line_no)
    return issues

def main(argv=None):
    parser = argparse.ArgumentParser(description="Gradle 构建前静态预检（只读）")
    parser.add_argument("--root", default=None, help="仓库根目录（默认由脚本位置推导）")
    parser.add_argument(
        "--deleted-symbols",
        default=os.environ.get("PREFLIGHT_DELETED_SYMBOLS", ""),
        help="额外检查已删除顶层类名（逗号/空白分隔，或一个每行一个类名的文件）",
    )
    args = parser.parse_args(argv)

    root = Path(args.root).resolve() if args.root else DEFAULT_ROOT
    t0 = time.monotonic()
    print("preflight 仓库: %s" % root)

    kt_files = []
    for base in (root / "app/src/main/java", root / "app/src/test/java"):
        if base.is_dir():
            kt_files.extend(sorted(base.rglob("*.kt")))
    kt_files = sorted(kt_files)

    # 一次性读入 + mask，后面 ①②③ 共用，避免重复扫描（目标 <10s）
    records = []
    for f in kt_files:
        rel = f.relative_to(root).as_posix()
        raw = f.read_text(encoding="utf-8-sig", errors="replace")
        masked, lex_errors = mask_kotlin(raw)
        records.append({
            "path": f,
            "rel": rel,
            "raw": raw,
            "raw_lines": raw.splitlines(),
            "masked": masked,
            "code_lines": masked.splitlines(),
            "lex_errors": lex_errors,
        })

    results = []  # (num, title, issues, stats, elapsed)

    # ① 语法 + 残留
    t = time.monotonic()
    syntax_issues = []
    for rec in records:
        for line_no, msg in rec["lex_errors"]:
            syntax_issues.append((rec["rel"], line_no, msg))
        for line_no, msg in scan_residue(rec["rel"], rec["raw_lines"], rec["code_lines"]):
            syntax_issues.append((rec["rel"], line_no, msg))
        for line_no in check_padding_mixing(rec["code_lines"]):
            syntax_issues.append((rec["rel"], line_no, "Modifier.padding 不能混用 horizontal/vertical 与 start/top/end/bottom（改用 start/end/top/bottom 全写）"))
    syntax_issues.sort(key=lambda x: (x[0], x[1], x[2]))
    results.append((1, "Kotlin 语法与拼接残留", syntax_issues,
                    "%d 个 .kt 文件" % len(kt_files), time.monotonic() - t))

    # ② 资源
    t = time.monotonic()
    res_issues, res_stats = check_resources(root, records)
    results.append((2, "R.drawable / R.mipmap 资源引用", res_issues, res_stats, time.monotonic() - t))

    # ③ 符号 / import / 已删除顶层类
    t = time.monotonic()
    sym_issues, sym_stats = check_symbols(root, records, args.deleted_symbols)
    results.append((3, "import 解析与已删除类残留", sym_issues, sym_stats, time.monotonic() - t))

    # ④ versionCode
    t = time.monotonic()
    ver_issues, ver_stats = check_version(root)
    results.append((4, "versionCode 公式", ver_issues, ver_stats, time.monotonic() - t))

    # ⑤ Gradle 进程
    t = time.monotonic()
    proc_issues, proc_stats = check_gradle_processes()
    results.append((5, "Gradle 进程 / 防撞锁", proc_issues, proc_stats, time.monotonic() - t))

    # ⑥ 装饰几何集中在 ui/kit
    t = time.monotonic()
    geo_issues, geo_stats = check_ui_geometry(records)
    results.append((6, "装饰几何走 ui/kit (Enr*)", geo_issues, geo_stats, time.monotonic() - t))

    failed = 0
    for num, title, issues, stats, elapsed in results:
        if issues:
            failed += 1
            print("[FAIL] %s %s：%s (%.2fs)" % ("①②③④⑤⑥"[num - 1], title, stats, elapsed))
            for line in format_details(issues):
                print(line)
        else:
            print("[OK]   %s %s：%s (%.2fs)" % ("①②③④⑤⑥"[num - 1], title, stats, elapsed))

    total_elapsed = time.monotonic() - t0
    if failed:
        print("PREFLIGHT FAILED: %d/6 项未通过，总耗时 %.2fs（未启动 Gradle）" % (failed, total_elapsed))
        return 1
    print("PREFLIGHT PASS: 6/6 项通过，总耗时 %.2fs（未启动 Gradle）" % total_elapsed)
    return 0


if __name__ == "__main__":
    sys.exit(main())
